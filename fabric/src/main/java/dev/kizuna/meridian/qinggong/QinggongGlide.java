package dev.kizuna.meridian.qinggong;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * 高处缓落滑翔（服务端权威）。下落中按住跳跃，客户端报「想张开」；这里核学会、境界、悬空、已经下落了一段
 * （服务端的摔落距离）、负重不超档、真元和体力，都过了才开会话，把前飘速度和最大下落速度发给本人，本人客户端照此走位。
 * 滑翔中每 tick 清摔落距离，所以落地不摔伤；每秒先付下一秒；时长按臂耐力，前飘按腿爆发。松键、入水、升高、到时、
 * 付不起就收，之后照常下落、照常算摔。
 */
public final class QinggongGlide {
    private static final int TICKS_PER_SECOND = 20;
    /** 张身剪辑的长度（tick），之后接循环。 */
    private static final int OPEN_TICKS = 8;
    /** 服务端容许的上升（格）：滑翔不该往上飘，留一点误差。 */
    private static final double MAX_RISE = 0.5;

    /** 一次滑翔。 */
    private static final class Session {
        int ticksLeft;
        int ticks;
        double topY;
        double burden;
        float rate;
    }

    private static final Map<UUID, Session> SERVER = new HashMap<>();

    private static volatile boolean clientRunning;
    private static volatile double clientSpeed;
    private static volatile double clientSink;
    private static volatile int clientTicks;

    private QinggongGlide() {
        // 只有静态入口。
    }

    /** 服务端此刻是否在滑翔（供测试读）。 */
    public static boolean running(ServerPlayer player) {
        return SERVER.containsKey(player.getUUID());
    }

    /** 试着张开；成功就开会话、播张身、告诉本人客户端。失败不改任何状态。 */
    public static boolean start(ServerPlayer player) {
        QinggongArtConfig.Glide config = QinggongArtConfig.get().glide();
        if (running(player) || !airborne(player) || player.fallDistance < config.minFall()
                || !QinggongArts.usable(player, QinggongArt.GLIDE)) {
            return false;
        }
        double burden = QinggongBurden.multiplier(player);
        if (QinggongBurden.blocked(burden)) {
            return false;
        }
        if (!paySecond(player, burden)) {
            QinggongHints.tired(player);
            return false;
        }
        QinggongLegs legs = QinggongStamina.legs(player);
        Session session = new Session();
        session.ticksLeft = (int) Math.round(config.ticks() * QinggongStamina.fitness(player).hang());
        session.topY = player.getY() + MAX_RISE;
        session.burden = burden;
        session.rate = QinggongMotions.burstRate(legs);
        SERVER.put(player.getUUID(), session);
        player.resetFallDistance();
        QinggongMotions.play(player, QinggongMotions.GLIDE_OPEN, session.rate);
        send(player, true /* running */, config.speed() * legs.burst(), config.sink());
        return true;
    }

    /** 松开跳跃：收身，照常下落。没在滑时什么也不做。 */
    public static void stop(ServerPlayer player) {
        Session session = SERVER.remove(player.getUUID());
        if (session != null) {
            finish(player, session, false /* landed */);
        }
    }

    /** 每 tick 推进所有滑翔；落地的播落地卸力。 */
    public static void tick(MinecraftServer server) {
        Iterator<Map.Entry<UUID, Session>> sessions = SERVER.entrySet().iterator();
        while (sessions.hasNext()) {
            Map.Entry<UUID, Session> entry = sessions.next();
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            if (player == null) {
                sessions.remove();
            } else if (player.onGround()) {
                sessions.remove();
                finish(player, entry.getValue(), true /* landed */);
            } else if (!advance(player, entry.getValue())) {
                sessions.remove();
                finish(player, entry.getValue(), false /* landed */);
            }
        }
    }

    /** 下线清掉。 */
    public static void forget(UUID player) {
        SERVER.remove(player);
    }

    static boolean airborne(ServerPlayer player) {
        // 真正悬空：不在地上、不在水里、不贴墙、不沿墙跑、不骑乘、不在飞。
        return !player.onGround() && !player.isInWater() && !player.onClimbable() && !player.isPassenger()
                && !player.getAbilities().flying && !player.isFallFlying() && !QinggongServer.engaged(player)
                && !QinggongWallRun.running(player);
    }

    private static boolean advance(ServerPlayer player, Session session) {
        // 一项不满足就收；张身播完接循环；每秒付下一秒；清摔落。
        if (!player.isAlive() || player.isInWater() || player.getY() > session.topY || --session.ticksLeft <= 0) {
            return false;
        }
        session.ticks++;
        if (session.ticks == OPEN_TICKS) {
            QinggongMotions.play(player, QinggongMotions.GLIDE, session.rate);
        }
        if (session.ticks % TICKS_PER_SECOND == 0 && !paySecond(player, session.burden)) {
            QinggongHints.tired(player);
            return false;
        }
        player.resetFallDistance();
        return true;
    }

    private static boolean paySecond(ServerPlayer player, double burden) {
        // 先付下一秒；负重让真元和体力都贵。
        QinggongArtConfig.Glide config = QinggongArtConfig.get().glide();
        return QinggongArtCost.pay(player, config.qiPerSecond() * burden, config.staminaPerSecond() * burden)
                == QinggongStamina.Payment.PAID;
    }

    private static void finish(ServerPlayer player, Session session, boolean landed) {
        // 停张身和循环；落地的播落地卸力。会话已由调用方移出。
        QinggongMotions.stop(player, QinggongMotions.GLIDE_OPEN);
        QinggongMotions.stop(player, QinggongMotions.GLIDE);
        if (landed) {
            QinggongMotions.play(player, QinggongMotions.GLIDE_LAND, session.rate);
        }
        send(player, false /* running */, 0, 0);
    }

    private static void send(ServerPlayer player, boolean running, double speed, double sink) {
        // 只有本人客户端要走位；旁观者看位置和动作。
        if (ServerPlayNetworking.canSend(player, QinggongPackets.GLIDE)) {
            ServerPlayNetworking.send(player, new QinggongPackets.Glide(running, speed, sink));
        }
    }

    /** 客户端：服务端准了。 */
    public static void clientStart(double speed, double sink) {
        clientSpeed = speed;
        clientSink = sink;
        clientTicks = 0;
        clientRunning = true;
    }

    /** 客户端：本地收掉。 */
    public static void clientStop() {
        clientRunning = false;
    }

    /** 客户端此刻是否在滑翔。 */
    public static boolean clientRunning() {
        return clientRunning;
    }

    /** 客户端：服务端给的前飘速度（格/tick），收了也留着上一次的，供测试读。 */
    public static double clientSpeed() {
        return clientSpeed;
    }

    /** 客户端：上一次滑翔本机走了几 tick，供测试读。 */
    public static int clientTicks() {
        return clientTicks;
    }

    /** 客户端本机玩家这一 tick 的速度：沿水平视线前飘，下落不快过上限。竖直看天看地时只管下落。 */
    public static Optional<Vec3> clientMotion(LivingEntity player) {
        if (player.onGround() || player.isInWater()) {
            return Optional.empty();
        }
        Vec3 look = player.getLookAngle();
        double horizontal = Math.hypot(look.x, look.z);
        Vec3 forward = horizontal < 1.0E-4 ? Vec3.ZERO : new Vec3(look.x / horizontal, 0, look.z / horizontal);
        double vertical = Math.max(player.getDeltaMovement().y, -clientSink);
        clientTicks++;
        return Optional.of(forward.scale(clientSpeed).add(0, vertical, 0));
    }
}

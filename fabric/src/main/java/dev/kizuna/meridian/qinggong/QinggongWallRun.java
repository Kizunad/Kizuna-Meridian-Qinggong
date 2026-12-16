package dev.kizuna.meridian.qinggong;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * 飞檐走壁（服务端权威）。疾跑腾空、墙在身侧时按轻功键，客户端只报「想沿墙跑」；这里核学会、境界、腾空、
 * 刚在疾跑、身侧有墙、真元和体力（乘负重），都过了才开会话，把沿墙速度和下沉上限发给本人，本人客户端照此走位，
 * 旁观者看位置和动作。每秒先付下一秒；速度按腿爆发，最长时长按腿耐力。墙断、落地、入水、升得过高、到时、
 * 付不起、松键就结束，落下照常算摔；跑的时候按跳跃从墙上蹬开。
 */
public final class QinggongWallRun {
    /** 沿墙时竖直速度按原版重力往下减，减到下沉上限为止。 */
    public static final double GRAVITY = 0.08;
    private static final int TICKS_PER_SECOND = 20;
    /** 服务端容许的上升（另加上墙一拔的高度）：腾空的余势约 1.25 格，留些余量；超过就收掉会话（防客户端自己往上飘）。 */
    private static final double MAX_RISE = 1.6;
    /** 判落地时往脚下探多深：比一 tick 的下沉略深，贴地才算落地。 */
    private static final double GROUND_PROBE = 0.06;
    /** 蹬开时保留的沿墙速度比例。 */
    private static final double KICK_CARRY = 0.5;
    /** 「刚在疾跑」的宽限：贴墙那一下原版可能已经撤了疾跑。 */
    private static final int SPRINT_GRACE_TICKS = 10;

    /** 一次沿墙跑。 */
    private static final class Session {
        Direction wall;
        boolean right;
        double speed;
        int ticksLeft;
        int ticks;
        double topY;
        double burden;
        float rate;
    }

    private static final Map<UUID, Session> SERVER = new HashMap<>();
    private static final Map<UUID, Long> LAST_SPRINT = new HashMap<>();

    /** 最近一次会话为什么结束（供测试和排查读）；还没结束过为空串。 */
    private static volatile String lastEnd = "";
    private static volatile boolean clientRunning;
    private static volatile double clientSpeed;
    private static volatile double clientSink;
    private static double clientVertical;

    private QinggongWallRun() {
        // 只有静态入口。
    }

    /** 服务端此刻是否在沿墙跑（供踏空排除、测试读）。 */
    public static boolean running(ServerPlayer player) {
        return SERVER.containsKey(player.getUUID());
    }

    /** 最近一次沿墙跑为什么结束：落地、入水、过高、墙断、到时、付不起、松键、蹬开之一。 */
    public static String lastEnd() {
        return lastEnd;
    }

    /** 试着起跑；成功就开会话、播动作、告诉本人客户端。失败不改任何状态。 */
    public static boolean start(ServerPlayer player, long gameTime) {
        Optional<Direction> wall = QinggongWall.side(player);
        if (running(player) || !startable(player, gameTime) || wall.isEmpty()
                || !QinggongArts.usable(player, QinggongArt.WALL_RUN)) {
            return false;
        }
        double burden = QinggongBurden.multiplier(player);
        if (!paySecond(player, burden)) {
            QinggongHints.tired(player);
            return false;
        }
        QinggongLegs legs = QinggongStamina.legs(player);
        QinggongArtConfig.WallRun config = QinggongArtConfig.get().wallRun();
        Session session = new Session();
        session.wall = wall.get();
        session.right = QinggongWall.onRight(player, session.wall);
        session.speed = config.speed() * legs.burst();
        session.ticksLeft = (int) Math.round(config.ticks() * legs.endurance());
        double lift = config.lift() * legs.strength();
        session.topY = player.getY() + lift * lift / (2 * GRAVITY) + MAX_RISE;
        session.burden = burden;
        session.rate = QinggongMotions.burstRate(legs);
        SERVER.put(player.getUUID(), session);
        player.resetFallDistance();
        QinggongMotions.play(player, clip(session), session.rate);
        send(player, true /* running */, session.speed, config.sink(), lift);
        return true;
    }

    /** 松开轻功键：结束，照常下落。没在跑时什么也不做。 */
    public static void stop(ServerPlayer player) {
        Session session = SERVER.remove(player.getUUID());
        if (session != null) {
            lastEnd = "松键@" + session.ticks;
            finish(player, session);
        }
    }

    /** 跑的时候按跳跃：离墙、向上、带一半沿墙速度。体力不够就只是结束。 */
    public static boolean kick(ServerPlayer player) {
        Session session = SERVER.remove(player.getUUID());
        if (session == null) {
            return false;
        }
        lastEnd = "蹬开@" + session.ticks;
        finish(player, session);
        if (QinggongStamina.pay(player, QinggongRules.KICK_RATIO) != QinggongStamina.Payment.PAID) {
            QinggongHints.tired(player);
            return false;
        }
        Vec3 along = QinggongWall.along(player, session.wall).scale(session.speed * KICK_CARRY);
        player.setDeltaMovement(QinggongWall.kickVelocity(session.wall, QinggongStamina.fitness(player)).add(along));
        player.hurtMarked = true;
        QinggongMotions.play(player, QinggongMotions.WALL_KICK, session.rate);
        return true;
    }

    /** 每 tick：记谁刚在疾跑；推进所有会话，该结束的结束。 */
    public static void tick(MinecraftServer server) {
        long now = server.overworld().getGameTime();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.isSprinting()) {
                LAST_SPRINT.put(player.getUUID(), now);
            }
        }
        Iterator<Map.Entry<UUID, Session>> sessions = SERVER.entrySet().iterator();
        while (sessions.hasNext()) {
            Map.Entry<UUID, Session> entry = sessions.next();
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            if (player == null) {
                sessions.remove();
            } else {
                String end = advance(player, entry.getValue());
                if (end != null) {
                    sessions.remove();
                    lastEnd = end + "@" + entry.getValue().ticks;
                    finish(player, entry.getValue());
                }
            }
        }
    }

    /** 下线清掉。 */
    public static void forget(UUID player) {
        SERVER.remove(player);
        LAST_SPRINT.remove(player);
    }

    /** 测试用：当作这一刻刚在疾跑。 */
    public static void markSprinting(ServerPlayer player, long gameTime) {
        LAST_SPRINT.put(player.getUUID(), gameTime);
    }

    private static boolean startable(ServerPlayer player, long gameTime) {
        // 腾空、不在水里、不贴墙爬、不骑乘、不在飞，并且刚才还在疾跑。
        Long sprint = LAST_SPRINT.get(player.getUUID());
        boolean sprinted = player.isSprinting() || sprint != null && gameTime - sprint <= SPRINT_GRACE_TICKS;
        return sprinted && !player.onGround() && !player.isInWater() && !player.isPassenger()
                && !player.getAbilities().flying && !player.isFallFlying() && !QinggongServer.engaged(player);
    }

    private static String advance(ServerPlayer player, Session session) {
        // 推进一 tick；该结束就返回原因，还能跑返回 null。墙转了角就换墙，左右换了就换剪辑。
        String end = endReason(player, session);
        if (end != null) {
            return end;
        }
        session.wall = QinggongWall.side(player).orElseThrow();
        boolean right = QinggongWall.onRight(player, session.wall);
        if (right != session.right) {
            QinggongMotions.stop(player, clip(session));
            session.right = right;
            QinggongMotions.play(player, clip(session), session.rate);
        }
        if (++session.ticks % TICKS_PER_SECOND == 0 && !paySecond(player, session.burden)) {
            QinggongHints.tired(player);
            return "付不起";
        }
        player.resetFallDistance();
        if (QinggongFootfalls.stepDue(session.ticks, session.rate)) {
            QinggongFootfalls.wallStep(player, session.wall);
        }
        return null;
    }

    private static String endReason(ServerPlayer player, Session session) {
        // 逐项核，第一项不满足的就是结束原因；都满足返回 null（顺带扣一 tick 时长）。
        if (!player.isAlive()) {
            return "死亡";
        }
        if (grounded(player)) {
            return "落地";
        }
        if (player.isInWater()) {
            return "入水";
        }
        if (player.getY() > session.topY) {
            return "过高";
        }
        if (QinggongWall.side(player).isEmpty()) {
            return "墙断";
        }
        return --session.ticksLeft <= 0 ? "到时" : null;
    }

    private static boolean grounded(ServerPlayer player) {
        // 服务端自己探脚下，不信客户端报的着地标记；探测盒左右各收一点，免得碰到身边那面墙。
        AABB feet = player.getBoundingBox()
                .deflate(QinggongRules.WALL_REACH, 0, QinggongRules.WALL_REACH)
                .move(0, -GROUND_PROBE, 0);
        return !player.level().noCollision(player, feet);
    }

    private static boolean paySecond(ServerPlayer player, double burden) {
        // 先付下一秒；负重让真元和体力都贵。
        QinggongArtConfig.WallRun config = QinggongArtConfig.get().wallRun();
        return QinggongArtCost.pay(player, config.qiPerSecond() * burden, config.staminaPerSecond() * burden)
                == QinggongStamina.Payment.PAID;
    }

    private static void finish(ServerPlayer player, Session session) {
        // 停动作、告诉本人客户端；会话已由调用方移出。
        QinggongMotions.stop(player, clip(session));
        send(player, false /* running */, 0, 0, 0);
    }

    private static String clip(Session session) {
        return session.right ? QinggongMotions.WALL_RUN_RIGHT : QinggongMotions.WALL_RUN_LEFT;
    }

    private static void send(ServerPlayer player, boolean running, double speed, double sink, double lift) {
        // 只有本人客户端要走位；旁观者看位置和动作。
        if (ServerPlayNetworking.canSend(player, QinggongPackets.WALL_RUN)) {
            ServerPlayNetworking.send(player, new QinggongPackets.WallRun(running, speed, sink, lift));
        }
    }

    /** 客户端：服务端准了，上墙一拔（此刻竖直速度不到 lift 就补到 lift）再起跑。 */
    public static void clientStart(double speed, double sink, double vertical, double lift) {
        clientSpeed = speed;
        clientSink = sink;
        clientVertical = Math.max(vertical, lift);
        clientRunning = true;
    }

    /** 客户端：本地收掉（松键、蹬开、服务端结束、换世界）。 */
    public static void clientStop() {
        clientRunning = false;
    }

    public static boolean clientRunning() {
        return clientRunning;
    }

    /** 客户端本机玩家这一 tick 的速度：沿墙、压墙、竖直按重力减到下沉上限。身侧没墙了就没有。 */
    public static Optional<Vec3> clientMotion(LivingEntity player) {
        Optional<Direction> wall = QinggongWall.side(player);
        if (wall.isEmpty()) {
            return Optional.empty();
        }
        clientVertical = Math.max(-clientSink, clientVertical - GRAVITY);
        Vec3 along = QinggongWall.along(player, wall.get()).scale(clientSpeed);
        return Optional.of(along.add(wall.get().getStepX() * QinggongRules.WALL_PRESS_SPEED, clientVertical,
                wall.get().getStepZ() * QinggongRules.WALL_PRESS_SPEED));
    }
}

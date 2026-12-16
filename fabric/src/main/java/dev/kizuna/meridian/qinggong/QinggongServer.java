package dev.kizuna.meridian.qinggong;

import dev.kizuna.playeranimation.server.ServerPlayerAnimations;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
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
 * 服务端核对与执行：有没有轻功效果、旁边是不是墙、体力够不够。客户端只报按键，
 * 这里每个检查都自己做。玩家和别的实体共用同一套入口：{@link #climb}、{@link #hang}、{@link #kick}，
 * 体力由调用方传入的 {@link QinggongBody} 结算（玩家用 {@link QinggongStamina#of}）。
 */
public final class QinggongServer {
    /** 一次贴墙的状态。 */
    private static final class Session {
        final LivingEntity entity;
        final QinggongBody body;
        QinggongFitness fitness;
        Direction wall;
        boolean holding;
        int hangTicksLeft;
        /** 还没结算的体力比例，攒够一个间隔再付。 */
        double owedRatio;
        int ticksSincePayment;
        /** 上次结算以来按住上爬的 tick 数，快速爬墙按它扣真元。 */
        int climbTicks;

        Session(LivingEntity entity, QinggongBody body, Direction wall) {
            this.entity = entity;
            this.body = body;
            this.fitness = body.fitness();
            this.wall = wall;
        }
    }

    private static final double TICKS_PER_SECOND = 20.0;
    private static final Map<UUID, Session> SESSIONS = new HashMap<>();
    private static final Map<UUID, Long> LAST_KICK = new HashMap<>();
    private static final Map<UUID, Long> LAST_TIRED_HINT = new HashMap<>();

    private QinggongServer() {
        // 只有静态入口。
    }

    /** 实体当前是否贴着墙（供测试与别的附属读）。 */
    public static boolean engaged(LivingEntity entity) {
        return SESSIONS.containsKey(entity.getUUID());
    }

    /**
     * 开始或继续爬墙。有轻功效果、旁边有墙、体力够起手才成功；已经贴墙时只是改成「按住」。
     * 失败时不改任何状态。
     */
    public static boolean climb(LivingEntity entity, QinggongBody body) {
        // 先看效果（或快速爬墙的许可）。都没有什么也不做，也不提示。
        if (!QinggongFastClimb.permitted(entity)) {
            return false;
        }

        // 已经贴着墙：只是重新按住，挂墙计时重来。
        Session existing = SESSIONS.get(entity.getUUID());
        if (existing != null) {
            existing.holding = true;
            existing.hangTicksLeft = hangTicks(existing);
            return true;
        }

        // 新起手：要有墙，并且体力够付第一笔。
        Optional<Direction> wall = QinggongWall.find(entity);
        if (wall.isEmpty()) {
            return false;
        }
        if (body.pay(QinggongRules.START_RATIO) != QinggongStamina.Payment.PAID) {
            tiredHint(entity);
            return false;
        }
        Session session = new Session(entity, body, wall.get());
        session.holding = true;
        session.hangTicksLeft = hangTicks(session);
        sendScale(entity, session);
        SESSIONS.put(entity.getUUID(), session);
        QinggongClimb.serverEngage(entity.getUUID(), wall.get());
        return true;
    }

    /** 松开按键：停住挂在墙上，限时之内不掉。没在贴墙时什么也不做。 */
    public static void hang(LivingEntity entity) {
        Session session = SESSIONS.get(entity.getUUID());
        if (session != null) {
            session.holding = false;
            session.hangTicksLeft = hangTicks(session);
        }
    }

    /**
     * 蹬墙一跳：贴着墙、有效果、体力够才成功；沿墙法线离开并向上。成功后这次贴墙结束，
     * 落地照原版算摔伤，不额外免伤。
     */
    public static boolean kick(LivingEntity entity, QinggongBody body, long gameTime) {
        // 只有贴着墙才能蹬，效果也要还在。
        Session session = SESSIONS.get(entity.getUUID());
        if (session == null || !QinggongFastClimb.permitted(entity)) {
            return false;
        }

        // 两次蹬墙要隔开，防止客户端连发刷出无限高度。
        Long last = LAST_KICK.get(entity.getUUID());
        if (last != null && gameTime - last < QinggongRules.KICK_COOLDOWN_TICKS) {
            return false;
        }

        // 付体力；不够就做不出来，保持挂墙。
        if (body.pay(QinggongRules.KICK_RATIO) != QinggongStamina.Payment.PAID) {
            tiredHint(entity);
            return false;
        }

        // 以墙的方向为准：离开墙，向上。服务端写速度并标记同步，玩家客户端据此起跳。
        Vec3 velocity = QinggongWall.kickVelocity(session.wall, session.fitness);
        end(entity, false);
        entity.setDeltaMovement(velocity);
        entity.hurtMarked = true;
        LAST_KICK.put(entity.getUUID(), gameTime);
        if (entity instanceof ServerPlayer player) {
            ServerPlayerAnimations.play(player, "qinggong_wall_kick");
        }
        return true;
    }

    /** 结束这次贴墙；tired 为真时告诉玩家客户端体力不够。 */
    public static void end(LivingEntity entity, boolean tired) {
        Session removed = SESSIONS.remove(entity.getUUID());
        QinggongClimb.serverRelease(entity.getUUID());
        if (removed != null && entity instanceof ServerPlayer player
                && ServerPlayNetworking.canSend(player, QinggongPackets.ENDED)) {
            ServerPlayNetworking.send(player, new QinggongPackets.Ended(tired));
        }
    }

    /** 玩家下线或换了服务器时清掉。 */
    public static void forget(UUID entity) {
        SESSIONS.remove(entity);
        LAST_KICK.remove(entity);
        LAST_TIRED_HINT.remove(entity);
        QinggongClimb.serverRelease(entity);
    }

    /** 每个服务端 tick 推进所有贴墙：核对条件、付体力、挂墙计时、非玩家实体的位移。 */
    public static void tick(MinecraftServer server) {
        long gameTime = server.overworld().getGameTime();
        Iterator<Session> sessions = SESSIONS.values().iterator();
        while (sessions.hasNext()) {
            Session session = sessions.next();
            LivingEntity entity = session.entity;

            // 实体没了、死了，直接丢掉（不通知）。
            if (!entity.isAlive() || entity.isRemoved()) {
                sessions.remove();
                QinggongClimb.serverRelease(entity.getUUID());
                continue;
            }

            // 效果和快速爬墙许可都没了、墙没了，就此结束；墙没了通常是爬到了墙头。
            Optional<Direction> wall = QinggongWall.find(entity);
            if (!QinggongFastClimb.permitted(entity) || wall.isEmpty()) {
                sessions.remove();
                QinggongClimb.serverRelease(entity.getUUID());
                notifyEnded(entity, false);
                continue;
            }
            session.wall = wall.get();
            QinggongClimb.serverEngage(entity.getUUID(), wall.get());

            // 松开后挂墙，到时掉下来。
            if (!session.holding) {
                session.hangTicksLeft--;
                if (session.hangTicksLeft <= 0) {
                    sessions.remove();
                    QinggongClimb.serverRelease(entity.getUUID());
                    notifyEnded(entity, false);
                    continue;
                }
            }

            // 体力：按住与挂墙各有一档（快速爬墙打折），攒够间隔再结一笔，付不起就掉下来。
            double ratioPerSecond = QinggongRules.HANG_RATIO_PER_SECOND;
            if (session.holding) {
                ratioPerSecond = QinggongRules.CLIMB_RATIO_PER_SECOND * QinggongFastClimb.staminaFactor(entity);
                session.climbTicks++;
            }
            session.owedRatio += ratioPerSecond / 20.0;
            session.ticksSincePayment++;
            if (session.ticksSincePayment >= QinggongRules.PAY_INTERVAL_TICKS) {
                QinggongStamina.Payment payment = session.body.pay(session.owedRatio);
                chargeFastClimb(entity, session);
                session.owedRatio = 0;
                session.ticksSincePayment = 0;
                session.fitness = session.body.fitness();
                sendScale(entity, session);
                if (payment != QinggongStamina.Payment.PAID) {
                    sessions.remove();
                    QinggongClimb.serverRelease(entity.getUUID());
                    notifyEnded(entity, payment == QinggongStamina.Payment.TIRED);
                    tiredHint(entity);
                    continue;
                }
            }

            // 非玩家实体没有客户端替它走，服务端直接给攀爬位移。
            if (!(entity instanceof ServerPlayer)) {
                double climb = 0;
                if (session.holding) {
                    climb = QinggongConfig.get().climbSpeed() * session.fitness.climb()
                            * QinggongFastClimb.speedFactor(entity);
                }
                entity.setDeltaMovement(session.wall.getStepX() * QinggongRules.WALL_PRESS_SPEED, climb,
                        session.wall.getStepZ() * QinggongRules.WALL_PRESS_SPEED);
                entity.resetFallDistance();
            }
        }
        // 清理过期的蹬墙时间戳，免得表无限长。
        LAST_KICK.values().removeIf(time -> gameTime - time > 200);
    }

    private static int hangTicks(Session session) {
        // 挂墙时长按臂耐力缩放。
        return (int) Math.round(QinggongConfig.get().hangTicks() * session.fitness.hang());
    }

    private static void chargeFastClimb(LivingEntity entity, Session session) {
        // 快速爬墙：这一段按住上爬的时间扣真元；付不起收回许可，下一 tick 由效果检查决定退回基础还是掉下。
        if (entity instanceof ServerPlayer player && QinggongFastClimb.active(player) && session.climbTicks > 0) {
            QinggongFastClimb.charge(player, session.climbTicks / TICKS_PER_SECOND);
        }
        session.climbTicks = 0;
    }

    private static void sendScale(LivingEntity entity, Session session) {
        // 只有玩家有客户端；爬速倍数（素质 × 快速爬墙）随结算刷新。
        if (entity instanceof ServerPlayer player && ServerPlayNetworking.canSend(player, QinggongPackets.SCALE)) {
            double scale = session.fitness.climb() * QinggongFastClimb.speedFactor(player);
            ServerPlayNetworking.send(player, new QinggongPackets.Scale(scale));
        }
    }

    private static void notifyEnded(LivingEntity entity, boolean tired) {
        // 只有玩家有客户端要通知。
        if (entity instanceof ServerPlayer player && ServerPlayNetworking.canSend(player, QinggongPackets.ENDED)) {
            ServerPlayNetworking.send(player, new QinggongPackets.Ended(tired));
        }
    }

    private static void tiredHint(LivingEntity entity) {
        // 体力不够的提示限频，不刷屏。
        if (!(entity instanceof ServerPlayer player)) {
            return;
        }
        long now = player.level().getGameTime();
        Long last = LAST_TIRED_HINT.get(player.getUUID());
        if (last != null && now - last < QinggongRules.TIRED_HINT_TICKS) {
            return;
        }
        LAST_TIRED_HINT.put(player.getUUID(), now);
        player.sendOverlayMessage(Component.translatable("message.meridian_qinggong.tired"));
    }
}

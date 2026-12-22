package dev.kizuna.meridian.qinggong.flow;

import dev.kizuna.meridian.qinggong.QinggongBurden;
import dev.kizuna.meridian.qinggong.QinggongGlide;
import dev.kizuna.meridian.qinggong.QinggongMotions;
import dev.kizuna.meridian.qinggong.QinggongPackets;
import dev.kizuna.meridian.qinggong.QinggongServer;
import dev.kizuna.meridian.qinggong.QinggongStamina;
import dev.kizuna.meridian.qinggong.QinggongWall;
import dev.kizuna.meridian.qinggong.QinggongWallRun;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.LivingEntity;

/**
 * 凡人的连贯移动此刻在哪一段：两端各记一份，碰撞箱按它算。
 * 客户端先动、再报；服务端逐段核对位置、墙、体力、伤势和负重，不认就叫客户端退出那一段，不拉回位置。
 */
public final class Flow {
    /** 一段移动；顺序随包传，只往后加。clip 是进这一段时播的剪辑。 */
    public enum Move {
        NONE(""), SLIDE(SLIDE_ENTER), LEDGE(LEDGE_CLIMB), SLIDE_JUMP("move_slide_jump"),
        WALL_UP("move_wall_run_up"), ROLL("move_roll");

        private final String clip;

        Move(String clip) {
            this.clip = clip;
        }

        /** 这一段的速度全由状态机给，方向键不再往上加；滑铲起跳腾空时照原版转向。 */
        public boolean driven() {
            return this != NONE && this != SLIDE_JUMP;
        }

        /** 起跳的前冲由状态机给，原版疾跑起跳那一推不要。 */
        public boolean ownsPush() {
            return this == SLIDE || this == SLIDE_JUMP;
        }

        boolean low() {
            return this == SLIDE || this == ROLL;
        }
    }

    /** 滑铲起身段（停在末帧），4 刻后接循环。 */
    static final String SLIDE_ENTER = "move_slide_enter";
    static final String SLIDE_LOOP = "move_slide";
    /** 滑铲收势（停在末帧），5 刻后停。 */
    static final String SLIDE_EXIT = "move_slide_exit";
    /** 扒沿翻上（停在末帧）；离开这一段就停。 */
    static final String LEDGE_CLIMB = "move_ledge_climb";
    static final int SLIDE_ENTER_TICKS = 4;
    static final int SLIDE_EXIT_TICKS = 5;
    /** 多久重算一次身体；进一段时另外当场算。 */
    private static final int FITNESS_TICKS = 20;
    /** 客户端报结束的包可能晚到，多等这么久再由服务端收。 */
    private static final int LATE = 20;
    /** 滑铲起跳停在末帧，腾空最多播这么久。 */
    private static final int AIRBORNE_TICKS = 40;
    /** 两端位置差的余地。 */
    private static final double SLACK = 0.5;

    /** 停在末帧的剪辑到点要停；then 不空就接着播它（循环段，不用再停）。 */
    private record Cue(String clip, long stopAt, String then) { }

    /** 服务端认下的一段：到 until 还没报结束就由服务端收；forgiven 是前滚少算的摔落格数。 */
    private record Active(Move move, long until, double forgiven) { }

    private static final Map<UUID, Cue> CUES = new ConcurrentHashMap<>();
    /** 换段时旧剪辑垫在底下多留几刻：先停后播的话，新剪辑还没淡入，会露出一刻站姿。 */
    private static final int OVERLAP_TICKS = 2;
    /** 已经有新剪辑盖上、到点要停的旧剪辑。 */
    private static final Map<UUID, Map<String, Long>> RETIRED = new ConcurrentHashMap<>();
    /** 滑铲、前滚时的身形：一格高的洞钻得过。 */
    private static final EntityDimensions LOW = EntityDimensions.scalable(0.6f, 0.9f).withEyeHeight(0.6f);
    private static final Map<UUID, Active> SERVER = new ConcurrentHashMap<>();
    private static final Map<UUID, FlowFitness> SENT = new ConcurrentHashMap<>();
    private static UUID local;
    private static Move localMove = Move.NONE;

    private Flow() { }

    public static Move of(LivingEntity entity) {
        if (entity.level().isClientSide()) {
            return entity.getUUID().equals(local) ? localMove : Move.NONE;
        }
        Active active = SERVER.get(entity.getUUID());
        return active == null ? Move.NONE : active.move();
    }

    /** 本机玩家进入一段。 */
    public static void client(LivingEntity player, Move move) {
        boolean low = localMove.low();
        local = player.getUUID();
        localMove = move;
        if (low != move.low()) {
            player.refreshDimensions();
        }
    }

    /** 进服：配置原文发过去，客户端按服务端的数算。 */
    public static void joined(ServerPlayer player) {
        if (ServerPlayNetworking.canSend(player, QinggongPackets.FLOW_SETUP)) {
            ServerPlayNetworking.send(player, new QinggongPackets.FlowSetup(FlowConfig.get().text()));
        }
    }

    /** 收到客户端报「进了这一段」：核对、扣体力、换身形、放动作。返回认不认。 */
    public static boolean server(ServerPlayer player, Move move) {
        if (of(player) == move) {
            return true;
        }
        if (move == Move.NONE) {
            enter(player, move, FlowFitness.NEUTRAL);
            return true;
        }
        FlowConfig config = FlowConfig.get();
        double cost = QinggongBurden.multiplier(player);
        FlowFitness fitness = fitness(player);
        if (!fitness.allows(move) || !placed(player, move, config)
                || QinggongStamina.pay(player, config.stamina(move) * cost) != QinggongStamina.Payment.PAID) {
            // 不认：上一段也一起收，叫客户端退出来，之后照原版跑跳。
            enter(player, Move.NONE, fitness);
            if (ServerPlayNetworking.canSend(player, QinggongPackets.FLOW_REFUSED)) {
                ServerPlayNetworking.send(player, new QinggongPackets.FlowRefused(move));
            }
            sync(player, fitness(player));
            return false;
        }
        enter(player, move, fitness);
        return true;
    }

    /** 服务端自己看：人在不在能做这一段的地方。 */
    private static boolean placed(ServerPlayer player, Move move, FlowConfig config) {
        if (!player.isAlive() || player.isSpectator() || player.isInWater() || player.isPassenger()
                || player.getAbilities().flying || player.isFallFlying() || QinggongServer.engaged(player)
                || QinggongWallRun.running(player) || QinggongGlide.running(player)) {
            return false;
        }
        boolean sprinted = QinggongWallRun.sprinted(player, player.level().getGameTime());
        return switch (move) {
            case NONE -> true;
            case SLIDE -> player.onGround() && sprinted;
            // 只能从认下的滑铲里跳。
            case SLIDE_JUMP -> of(player) == Move.SLIDE && FlowLedge.canStand(player);
            case WALL_UP -> !player.onGround() && sprinted && player.fallDistance <= config.ledge().fall() + SLACK
                    && QinggongWall.find(player).isPresent();
            case LEDGE -> !player.onGround() && player.fallDistance <= config.ledge().fall() + SLACK
                    && QinggongWall.find(player)
                    .map(wall -> FlowLedge.top(player, wall, config.ledge().reach() + SLACK))
                    .filter(java.util.OptionalDouble::isPresent).isPresent();
            // 摔够高、地就在脚下：不许在半空早早报了等着落地。
            case ROLL -> !player.onGround() && player.fallDistance >= config.roll().fall() - SLACK
                    && FlowLedge.groundWithin(player, FlowRules.falling(player.fallDistance) + SLACK);
        };
    }

    /** 这一摔少算几格：在认下的前滚里才有。 */
    public static double forgiven(LivingEntity entity) {
        Active active = entity.level().isClientSide() ? null : SERVER.get(entity.getUUID());
        return active == null ? 0 : active.forgiven();
    }

    /** 这一段正常最多几 tick。 */
    private static int ticks(FlowConfig config, FlowFitness fitness, Move move) {
        return switch (move) {
            case NONE -> 0;
            case SLIDE -> FlowRules.slideTicks(config, fitness);
            case LEDGE -> FlowRules.ledgeTicks(config, fitness);
            case SLIDE_JUMP -> AIRBORNE_TICKS;
            case WALL_UP -> config.wallUp().ticks();
            case ROLL -> config.roll().ticks();
        };
    }

    /** 面前的沿比脚高多少；找不到按够得着的最高算，剪辑从头播。 */
    private static double above(ServerPlayer player, FlowConfig config) {
        double reach = config.ledge().reach();
        var wall = QinggongWall.find(player);
        if (wall.isEmpty()) {
            return reach;
        }
        var top = FlowLedge.top(player, wall.get(), reach + SLACK);
        return top.isPresent() ? top.getAsDouble() - player.getY() : reach;
    }

    private static FlowFitness fitness(ServerPlayer player) {
        return QinggongStamina.flow(player, FlowConfig.get(), QinggongBurden.multiplier(player));
    }

    private static void enter(ServerPlayer player, Move move, FlowFitness fitness) {
        Move before = of(player);
        if (before == move) {
            return;
        }
        long now = player.level().getGameTime();
        FlowConfig config = FlowConfig.get();
        if (move == Move.NONE) {
            SERVER.remove(player.getUUID());
        } else {
            SERVER.put(player.getUUID(), new Active(move, now + ticks(config, fitness, move) + LATE,
                    move == Move.ROLL ? FlowRules.forgiven(config, fitness) : 0));
        }
        if (before.low() != move.low()) {
            player.refreshDimensions();
        }
        if (move == Move.LEDGE) {
            // 抓住了沿，前面掉的不算。
            player.resetFallDistance();
        }
        boolean covered = before == Move.SLIDE || !move.clip.isEmpty();
        Cue pending = CUES.remove(player.getUUID());
        if (pending != null) {
            retire(player, pending.clip(), covered);
        }
        if (before == Move.SLIDE) {
            retire(player, SLIDE_LOOP, covered);
        }
        if (!before.clip.isEmpty()) {
            retire(player, before.clip, covered);
        }
        if (before == Move.SLIDE && move == Move.NONE) {
            play(player, SLIDE_EXIT, 1, 0);
            CUES.put(player.getUUID(), new Cue(SLIDE_EXIT, now + SLIDE_EXIT_TICKS, null));
        }
        if (!move.clip.isEmpty()) {
            // 翻上的快慢由臂力定，剪辑跟着，并从手和沿对得上的那一刻播起；滑铲的起身段是反应，不分快慢。
            if (move == Move.LEDGE) {
                play(player, move.clip, (float) FlowRules.climbRate(config, fitness),
                        FlowRules.climbSkip(config, fitness, above(player, config)));
            } else {
                play(player, move.clip, 1, 0);
            }
        }
        if (move == Move.SLIDE) {
            CUES.put(player.getUUID(), new Cue(SLIDE_ENTER, now + SLIDE_ENTER_TICKS, SLIDE_LOOP));
        }
    }

    /** 播一段；它要是还排着待停，就不停了。 */
    private static void play(ServerPlayer player, String clip, float rate, double from) {
        Map<String, Long> retired = RETIRED.get(player.getUUID());
        if (retired != null) {
            retired.remove(clip);
        }
        QinggongMotions.play(player, clip, rate, from);
    }

    /** 停一段：有新剪辑盖上就晚两刻停，没有就当场停。 */
    private static void retire(ServerPlayer player, String clip, boolean covered) {
        if (covered) {
            RETIRED.computeIfAbsent(player.getUUID(), id -> new ConcurrentHashMap<>())
                    .put(clip, player.level().getGameTime() + OVERLAP_TICKS);
        } else {
            QinggongMotions.stop(player, clip);
        }
    }

    private static void stopRetired(MinecraftServer server) {
        for (var entry : RETIRED.entrySet()) {
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            if (player == null) {
                RETIRED.remove(entry.getKey());
                continue;
            }
            long now = player.level().getGameTime();
            entry.getValue().forEach((clip, at) -> {
                if (now >= at && entry.getValue().remove(clip, at)) {
                    QinggongMotions.stop(player, clip);
                }
            });
        }
    }

    /** 每个服务端刻：收掉过期的段、接剪辑、隔一阵把身体倍数告诉本人。 */
    public static void tick(MinecraftServer server) {
        stopRetired(server);
        for (var entry : SERVER.entrySet()) {
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            if (player == null) {
                SERVER.remove(entry.getKey(), entry.getValue());
            } else {
                expire(player);
            }
        }
        for (var entry : CUES.entrySet()) {
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            Cue cue = entry.getValue();
            if (player == null) {
                CUES.remove(entry.getKey(), cue);
                continue;
            }
            if (player.level().getGameTime() < cue.stopAt() || !CUES.remove(entry.getKey(), cue)) {
                continue;
            }
            if (cue.then() != null) {
                play(player, cue.then(), 1, 0);
            }
            retire(player, cue.clip(), cue.then() != null);
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            // 按编号错开，不在同一刻读所有人的身体。
            if ((player.tickCount + player.getId()) % FITNESS_TICKS == 0
                    && ServerPlayNetworking.canSend(player, QinggongPackets.FLOW_FITNESS)) {
                sync(player, fitness(player));
            }
        }
    }

    /** 客户端一直不报结束就由服务端收；头顶压着东西站不直的接着等。 */
    static void expire(ServerPlayer player) {
        Active active = SERVER.get(player.getUUID());
        if (active != null && (!player.isAlive() || player.level().getGameTime() > active.until()
                && (!active.move().low() || FlowLedge.canStand(player)))) {
            enter(player, Move.NONE, FlowFitness.NEUTRAL);
        }
    }

    private static void sync(ServerPlayer player, FlowFitness fitness) {
        if (ServerPlayNetworking.canSend(player, QinggongPackets.FLOW_FITNESS)
                && !fitness.equals(SENT.put(player.getUUID(), fitness))) {
            ServerPlayNetworking.send(player, new QinggongPackets.FlowBody(fitness));
        }
    }

    public static void forget(UUID player) {
        SERVER.remove(player);
        CUES.remove(player);
        RETIRED.remove(player);
        SENT.remove(player);
    }

    /** 低姿态的身形；不在低姿态返回 null，照原版。 */
    public static EntityDimensions dimensions(LivingEntity entity) {
        return of(entity).low() ? LOW : null;
    }
}

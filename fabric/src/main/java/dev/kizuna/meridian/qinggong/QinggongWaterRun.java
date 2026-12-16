package dev.kizuna.meridian.qinggong;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 水上漂。服务端每秒核一次「许可」（学会、真炁境、负重不超、真元够一秒），发给本人客户端；
 * 有许可且按住轻功键时，水面（上面不是水的水方块）对这个人有一层碰撞，两端同一条规则，所以不回弹。
 * 疾跑不算数（用户 12-16 定：要按住轻功键）。离墙不到半格时水面不托，让给爬墙（同一个键，orch 12-17 定贴墙优先）。站在水面上每秒扣真元和体力，付不起就收回许可，人随即沉下去；
 * 松开轻功键也就沉了。
 */
public final class QinggongWaterRun {
    /** 水面碰撞层的高度：比水源的水面（8/9 格）略高，脚不进水，原版不当成在水里。 */
    public static final VoxelShape SURFACE = Block.box(0, 0, 0, 16, 15, 16);
    private static final Identifier SPEED_ID = Identifier.fromNamespaceAndPath(QinggongEffects.NAMESPACE, "water_run");
    private static final int TICKS_PER_SECOND = 20;
    /** 原版下落：每 tick 先加这么多向下速度，再乘空气阻力；用来把落差折成着水速度。 */
    private static final double GRAVITY = 0.08;
    private static final double AIR_DRAG = 0.98;
    /** 推到这么多 tick 早已是终速（约 3.9 格/tick），再长的落差也不必再推。 */
    private static final int TERMINAL_TICKS = 400;

    /** 服务端每人一份。 */
    private static final class State {
        boolean allowed;
        boolean onWater;
        boolean keyHeld;
        /** 这一 tick 开头离墙是否不到半格：是就让给爬墙，水面不托。 */
        boolean nearWall;
        int ticks;
        double owedSeconds;
        /** 这次上水以来的 tick 数和步频（按腿爆发），定落脚的节拍。 */
        int surfaceTicks;
        float rate = 1;
    }

    private static final Map<UUID, State> SERVER = new HashMap<>();
    private static volatile UUID clientPlayer;
    private static volatile boolean clientAllowed;
    private static volatile boolean clientKeyHeld;
    private static volatile boolean clientNearWall;

    private QinggongWaterRun() {
        // 只有静态入口。
    }

    /** 液体碰撞混入读它：这个实体此刻是否踩得住水面。 */
    public static boolean standsOnWater(Entity entity, BlockGetter level, BlockPos pos) {
        // 要按住轻功键、有许可、离墙半格以外（贴墙让给爬墙），而且这格是水面（上面一格没有水）。
        // 离墙与否是每 tick 开头算好的，这里只读，不在碰撞计算里再查碰撞。
        if (!holdsKey(entity) || !allowed(entity) || nearWall(entity)) {
            return false;
        }
        return level.getFluidState(pos).is(FluidTags.WATER) && !level.getFluidState(pos.above()).is(FluidTags.WATER);
    }

    static boolean allowed(Entity entity) {
        if (entity.level().isClientSide()) {
            return clientAllowed && entity.getUUID().equals(clientPlayer);
        }
        State state = SERVER.get(entity.getUUID());
        return state != null && state.allowed;
    }

    static boolean nearWall(Entity entity) {
        if (entity.level().isClientSide()) {
            return clientNearWall && entity.getUUID().equals(clientPlayer);
        }
        State state = SERVER.get(entity.getUUID());
        return state != null && state.nearWall;
    }

    /** 这个人此刻按没按住轻功键：客户端读本机按键，服务端读客户端报上来的。 */
    static boolean holdsKey(Entity entity) {
        if (entity.level().isClientSide()) {
            return clientKeyHeld && entity.getUUID().equals(clientPlayer);
        }
        State state = SERVER.get(entity.getUUID());
        return state != null && state.keyHeld;
    }

    /** 服务端：客户端报来轻功键按下或松开。 */
    public static void holdKey(ServerPlayer player, boolean held) {
        SERVER.computeIfAbsent(player.getUUID(), id -> new State()).keyHeld = held;
    }

    /** 客户端：每 tick 记下本机轻功键按没按住。 */
    public static void clientKey(boolean held) {
        clientKeyHeld = held;
    }

    /** 客户端：每 tick 开头记下本机玩家离墙是否不到半格，和服务端同一条规则。 */
    public static void clientNearWall(boolean near) {
        clientNearWall = near;
    }

    /** 服务端此刻是否在水面上跑（供测试读）。 */
    public static boolean running(ServerPlayer player) {
        State state = SERVER.get(player.getUUID());
        return state != null && state.onWater;
    }

    /** 客户端收到许可。 */
    public static void clientAllow(UUID player, boolean allowed) {
        clientPlayer = player;
        clientAllowed = allowed;
    }

    /** 每 tick：每秒核一次许可；在水面上的记账、加速、播动作、按步频落脚起涟漪。 */
    public static void tick(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            State state = SERVER.computeIfAbsent(player.getUUID(), id -> new State());
            state.ticks++;
            state.nearWall = QinggongWall.near(player, QinggongRules.WATER_WALL_CLEARANCE);
            if (state.ticks % TICKS_PER_SECOND == 0) {
                evaluate(player, state);
            }
            boolean onWater = state.allowed && state.keyHeld && player.onGround() && onSurface(player);
            if (onWater != state.onWater) {
                switchSurface(player, state, onWater);
            }
            if (onWater) {
                state.owedSeconds += 1.0 / TICKS_PER_SECOND;
                if (QinggongFootfalls.stepDue(state.surfaceTicks++, state.rate)) {
                    QinggongFootfalls.waterStep(player);
                }
            }
        }
    }

    /**
     * 服务端结算摔落时先问这里：脚下是托着人的水面、落差折成的着水速度没超过门槛，就照原版落水，不摔。
     * 超过门槛照落地算（摔落距离不动）。
     */
    public static void landing(ServerPlayer player, BlockPos pos) {
        if (player.fallDistance > 0 && standsOnWater(player, player.level(), pos)
                && impactSpeed(player.fallDistance) <= QinggongArtConfig.get().waterRunHardLandingSpeed()) {
            player.resetFallDistance();
        }
    }

    /** 从静止落下这么多格时的向下速度（格/tick），和原版下落同一算法；服务端拿不到玩家真实速度，只能从落差折。 */
    public static double impactSpeed(double fallDistance) {
        // 逐 tick 推，落够了就停；落差再大也只推到终速为止。
        double speed = 0;
        double fallen = 0;
        for (int tick = 0; tick < TERMINAL_TICKS && fallen < fallDistance; tick++) {
            speed = (speed + GRAVITY) * AIR_DRAG;
            fallen += speed;
        }
        return speed;
    }

    /** 下线清掉。 */
    public static void forget(UUID player) {
        SERVER.remove(player);
    }

    /** 测试用：立刻核一次许可、重看一次离墙远近，不等整秒。 */
    public static void evaluateNow(ServerPlayer player) {
        State state = SERVER.computeIfAbsent(player.getUUID(), id -> new State());
        state.nearWall = QinggongWall.near(player, QinggongRules.WATER_WALL_CLEARANCE);
        evaluate(player, state);
    }

    private static void evaluate(ServerPlayer player, State state) {
        // 先结上一秒在水面上的账，付不起就收回许可；再看这一秒还给不给。
        boolean allowed = QinggongArts.usable(player, QinggongArt.WATER_RUN);
        double burden = allowed ? QinggongBurden.multiplier(player) : 1;
        allowed = allowed && !QinggongBurden.blocked(burden);
        if (allowed && state.owedSeconds > 0) {
            allowed = charge(player, state.owedSeconds, burden);
        }
        state.owedSeconds = 0;
        if (allowed) {
            double second = QinggongArtConfig.get().waterRunQiPerSecond() * burden;
            allowed = QinggongQi.balance(player).orElse(0.0) >= second;
        }
        if (allowed != state.allowed) {
            state.allowed = allowed;
            send(player, allowed);
        }
    }

    private static boolean charge(ServerPlayer player, double seconds, double burden) {
        // 体力按腿耐力折算：耐力好的人每秒耗得少。
        QinggongArtConfig config = QinggongArtConfig.get();
        double endurance = QinggongStamina.legs(player).endurance();
        double stamina = config.waterRunStaminaPerSecond() * seconds * burden / endurance;
        boolean paid = QinggongArtCost.pay(player, config.waterRunQiPerSecond() * seconds * burden, stamina)
                == QinggongStamina.Payment.PAID;
        if (!paid) {
            QinggongHints.tired(player);
        }
        return paid;
    }

    private static boolean onSurface(ServerPlayer player) {
        // 脚下那格（站在水面碰撞层上时脚在水方块里，略低于方块顶）是水面。
        BlockPos feet = BlockPos.containing(player.getX(), player.getY() - 0.1, player.getZ());
        return player.level().getFluidState(feet).is(FluidTags.WATER)
                && !player.level().getFluidState(feet.above()).is(FluidTags.WATER);
    }

    private static void switchSurface(ServerPlayer player, State state, boolean onWater) {
        // 上水：按腿爆发加速、播跑水动作；下水：撤加速、停动作，失速沉下去时播下沉。
        state.onWater = onWater;
        AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        QinggongLegs legs = QinggongStamina.legs(player);
        if (onWater) {
            double bonus = QinggongArtConfig.get().waterRunSpeedBonus() * legs.burst();
            if (speed != null) {
                speed.addOrUpdateTransientModifier(new AttributeModifier(SPEED_ID, bonus,
                        AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            }
            state.rate = QinggongMotions.burstRate(legs);
            state.surfaceTicks = 0;
            QinggongMotions.play(player, QinggongMotions.WATER_RUN, state.rate);
            return;
        }
        if (speed != null) {
            speed.removeModifier(SPEED_ID);
        }
        QinggongMotions.stop(player, QinggongMotions.WATER_RUN);
        if (player.isInWater()) {
            QinggongMotions.play(player, QinggongMotions.WATER_SINK, QinggongMotions.enduranceRate(legs));
        }
    }

    private static void send(ServerPlayer player, boolean allowed) {
        // 只有本人客户端需要知道；旁观者看到的是位置和动作。
        if (ServerPlayNetworking.canSend(player, QinggongPackets.WATER_RUN)) {
            ServerPlayNetworking.send(player, new QinggongPackets.WaterRun(allowed));
        }
    }
}

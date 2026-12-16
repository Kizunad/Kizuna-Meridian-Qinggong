package dev.kizuna.meridian.qinggong;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 快速爬墙：基础轻功贴墙攀爬的升级，同一个会话、同一个键。学会、真炁境、真元够一秒，就有「许可」（服务端每秒核一次，
 * 发给本人客户端）；有许可时不需要轻身散也能贴墙，爬速乘倍数、体力费打折，爬的时候（不含挂墙）按秒扣真元。
 * 真元付不起就收回许可：身上有轻身散退回基础爬墙，没有就掉下来。
 */
public final class QinggongFastClimb {
    private static final int TICKS_PER_SECOND = 20;

    private static final Map<UUID, Boolean> SERVER = new HashMap<>();
    private static final Map<UUID, Integer> TICKS = new HashMap<>();
    private static volatile UUID clientPlayer;
    private static volatile boolean clientPermitted;

    private QinggongFastClimb() {
        // 只有静态入口。
    }

    /** 能贴墙攀爬：有轻功效果，或者有快速爬墙的许可。两端同一条规则。 */
    public static boolean permitted(LivingEntity entity) {
        return entity.hasEffect(QinggongEffects.qinggong()) || active(entity);
    }

    /** 此刻按快速爬墙算（只有玩家会有）。 */
    public static boolean active(LivingEntity entity) {
        if (entity.level().isClientSide()) {
            return clientPermitted && entity.getUUID().equals(clientPlayer);
        }
        return Boolean.TRUE.equals(SERVER.get(entity.getUUID()));
    }

    /** 爬速倍数：快速爬墙按配置，基础爬墙 1。 */
    public static double speedFactor(LivingEntity entity) {
        return active(entity) ? QinggongArtConfig.get().fastClimb().speed() : 1;
    }

    /** 体力费倍数：快速爬墙按配置打折，基础爬墙 1。 */
    public static double staminaFactor(LivingEntity entity) {
        return active(entity) ? QinggongArtConfig.get().fastClimb().staminaFactor() : 1;
    }

    /** 贴墙会话结算时调用：爬了 seconds 秒，按负重扣真元；付不起就收回许可，返回假。 */
    public static boolean charge(ServerPlayer player, double seconds) {
        double qi = QinggongArtConfig.get().fastClimb().qiPerSecond() * seconds * QinggongBurden.multiplier(player);
        if (QinggongQi.pay(player, qi) == QinggongStamina.Payment.PAID) {
            return true;
        }
        update(player, false /* permitted */);
        QinggongHints.tired(player);
        return false;
    }

    /** 每 tick：每人每秒核一次许可。 */
    public static void tick(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            int ticks = TICKS.merge(player.getUUID(), 1, Integer::sum);
            if (ticks % TICKS_PER_SECOND == 0) {
                evaluateNow(player);
            }
        }
    }

    /** 立刻核一次许可（测试也用）：学会、真炁境、真元够一秒（乘负重）。 */
    public static void evaluateNow(ServerPlayer player) {
        boolean permitted = QinggongArts.usable(player, QinggongArt.FAST_CLIMB);
        if (permitted) {
            double second = QinggongArtConfig.get().fastClimb().qiPerSecond() * QinggongBurden.multiplier(player);
            permitted = QinggongQi.balance(player).orElse(0.0) >= second;
        }
        update(player, permitted);
    }

    /** 下线清掉。 */
    public static void forget(UUID player) {
        SERVER.remove(player);
        TICKS.remove(player);
    }

    /** 客户端收到许可。 */
    public static void clientPermit(UUID player, boolean permitted) {
        clientPlayer = player;
        clientPermitted = permitted;
    }

    private static void update(ServerPlayer player, boolean permitted) {
        // 变了才发包。
        Boolean previous = SERVER.put(player.getUUID(), permitted);
        if (!Boolean.valueOf(permitted).equals(previous)
                && ServerPlayNetworking.canSend(player, QinggongPackets.FAST_CLIMB)) {
            ServerPlayNetworking.send(player, new QinggongPackets.FastClimb(permitted));
        }
    }
}

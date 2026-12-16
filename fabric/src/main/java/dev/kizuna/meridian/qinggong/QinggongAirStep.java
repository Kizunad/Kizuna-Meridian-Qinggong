package dev.kizuna.meridian.qinggong;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 踏空二段跳（服务端权威）：离地后客户端报「在空中按了跳跃」，这里核学会、腾空、次数、间隔、负重、
 * 真元和体力，都过了才给速度。一次腾空只能踏一次，不随境界加（用户 12-16 定）。落地、入水、贴墙就把次数还回来。
 * 二段跳那一刻清摔落距离，之后照常算摔。
 */
public final class QinggongAirStep {
    /** 这次腾空已经踏了几次。 */
    private static final Map<UUID, Integer> USED = new HashMap<>();
    private static final Map<UUID, Long> LAST = new HashMap<>();
    /** 一次腾空能踏几次：一直一次。 */
    static final int STEPS_PER_LEAP = 1;
    /** 脚下气浪：一圈几团、离脚多远、向外推多快（云雾粒子自己几刻就淡掉）。 */
    private static final int BURST_PUFFS = 14;
    private static final double BURST_RADIUS = 0.35;
    private static final double BURST_SPEED = 0.18;
    /** 起跳时原有水平速度保留的比例。 */
    private static final double HALF = 0.5;

    private QinggongAirStep() {
        // 只有静态入口。
    }

    /** 这次腾空已用的次数（供测试读）。 */
    public static int used(ServerPlayer player) {
        return USED.getOrDefault(player.getUUID(), 0);
    }

    /** 试一次空中踏步；成功就写速度并返回真。 */
    public static boolean step(ServerPlayer player, long gameTime) {
        // 先做不读身体的便宜检查。
        if (!airborne(player) || cooling(player, gameTime)) {
            return false;
        }
        var body = QinggongStamina.read(player);
        if (body.isEmpty() || !QinggongArts.usable(body.get(), QinggongArt.AIR_STEP)) {
            return false;
        }
        if (used(player) >= STEPS_PER_LEAP) {
            return false;
        }
        double burden = QinggongBurden.multiplier(player);
        if (QinggongBurden.blocked(burden)) {
            return false;
        }
        QinggongArtConfig config = QinggongArtConfig.get();
        if (QinggongArtCost.pay(player, config.airStepQi() * burden, config.airStepStaminaRatio() * burden)
                != QinggongStamina.Payment.PAID) {
            QinggongHints.tired(player);
            return false;
        }
        QinggongLegs legs = QinggongStamina.legs(player);
        launch(player, legs, config);
        USED.merge(player.getUUID(), 1, Integer::sum);
        LAST.put(player.getUUID(), gameTime);
        QinggongMotions.play(player, QinggongMotions.AIR_STEP, QinggongMotions.burstRate(legs));
        return true;
    }

    /** 每 tick：落地、入水、贴墙、骑乘的把次数还回来。 */
    public static void tick(MinecraftServer server) {
        USED.keySet().removeIf(id -> {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            return player == null || !airborne(player);
        });
        long now = server.overworld().getGameTime();
        LAST.values().removeIf(time -> now - time > QinggongArtConfig.get().airStepCooldownTicks());
    }

    /** 下线清掉。 */
    public static void forget(UUID player) {
        USED.remove(player);
        LAST.remove(player);
    }

    static boolean airborne(ServerPlayer player) {
        // 真正悬空：不在地上、不在水里、不贴墙、不骑乘、不在飞（创造飞行或鞘翅）。
        return !player.onGround() && !player.isInWater() && !player.onClimbable() && !player.isPassenger()
                && !player.getAbilities().flying && !player.isFallFlying() && !QinggongServer.engaged(player)
                && !QinggongWallRun.running(player);
    }

    private static boolean cooling(ServerPlayer player, long gameTime) {
        Long last = LAST.get(player.getUUID());
        return last != null && gameTime - last < QinggongArtConfig.get().airStepCooldownTicks();
    }

    private static void launch(ServerPlayer player, QinggongLegs legs, QinggongArtConfig config) {
        // 竖直速度按腿力量，前向带速按腿爆发，沿水平视线方向；原有水平速度保留一半，免得空中急转。
        Vec3 look = player.getLookAngle();
        double horizontal = Math.hypot(look.x, look.z);
        Vec3 forward = horizontal < 1.0E-4 ? Vec3.ZERO : new Vec3(look.x / horizontal, 0, look.z / horizontal);
        Vec3 carried = player.getDeltaMovement().multiply(HALF, 0, HALF);
        Vec3 push = forward.scale(config.airStepForward() * legs.burst());
        player.setDeltaMovement(carried.add(push).add(0, config.airStepVertical() * legs.strength(), 0));
        player.hurtMarked = true;
        player.resetFallDistance();
        burst(player);
    }

    private static void burst(ServerPlayer player) {
        // 踩的那一刻脚下散开一圈短促的气浪（云雾粒子向外推开，几刻就散），旁人也看得见踩在了哪里。
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        for (int i = 0; i < BURST_PUFFS; i++) {
            double angle = Math.PI * 2 * i / BURST_PUFFS;
            double dx = Math.cos(angle);
            double dz = Math.sin(angle);
            level.sendParticles(ParticleTypes.CLOUD, player.getX() + dx * BURST_RADIUS, player.getY(),
                    player.getZ() + dz * BURST_RADIUS, 0, dx, 0, dz, BURST_SPEED);
        }
    }

}

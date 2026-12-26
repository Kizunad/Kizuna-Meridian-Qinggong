package dev.kizuna.meridian.qinggong;

import dev.kizuna.meridian.sounds.MeridianSounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 飞檐走壁、水上漂每一步落脚的痕迹：墙上踏点扬起墙面的碎屑并响起这面墙自己的脚步声；
 * 水面上一圈涟漪加几点水花和轻拍水声。步频跟着腿爆发走（同动作的播放快慢），旁观者也看得见听得见。
 */
public final class QinggongFootfalls {
    /** 常速（播放快慢 1）时两步之间的 tick 数。 */
    private static final int BASE_STEP_TICKS = 6;
    /** 再快也至少隔这么多 tick 一步，免得粒子糊成一片。 */
    private static final int MIN_STEP_TICKS = 3;
    /** 墙上踏点离脚底的高度（格）：脚掌蹬在墙上的位置。 */
    private static final double WALL_FOOT_HEIGHT = 0.3;
    /** 踏点贴着墙面往外让一点（格），粒子不埋进墙里。 */
    private static final double WALL_SURFACE_GAP = 0.05;
    /** 墙屑的数量和散开幅度（格）、初速。 */
    private static final int WALL_CHIPS = 8;
    private static final double WALL_CHIP_SPREAD = 0.12;
    private static final double WALL_CHIP_SPEED = 0.08;
    /** 墙上脚步声比走路略轻、略急。 */
    private static final float WALL_STEP_VOLUME = 0.5f;
    private static final float WALL_STEP_PITCH = 1.2f;
    /** 涟漪一圈几个点、半径（格）、向外扩的速度。 */
    private static final int RIPPLE_POINTS = 10;
    private static final double RIPPLE_RADIUS = 0.35;
    private static final double RIPPLE_SPEED = 0.06;
    /** 脚下溅起的水花数量和散开幅度（格）。 */
    private static final int SPLASH_DROPS = 6;
    private static final double SPLASH_SPREAD = 0.2;
    /** 水面比站立高度低一点（站在碰撞层上，水面在脚下约 1/16 格处）。 */
    private static final double WATER_BELOW_FEET = 0.06;
    /** 拍水声：轻、偏高，像脚掌点水而不是落水。 */
    private static final float WATER_STEP_VOLUME = 0.35f;
    private static final float WATER_STEP_PITCH = 1.4f;
    /** 音高每步上下浮动的幅度，听着不机械。 */
    private static final float PITCH_JITTER = 0.15f;

    private QinggongFootfalls() {
        // 只有静态入口。
    }

    /** 跑了第 ticks 刻、播放快慢为 rate 时，这一刻是不是落脚的一刻。 */
    public static boolean stepDue(int ticks, float rate) {
        // 快的人步子密；第 0 刻（刚上墙、刚上水）先落一步。
        int interval = Math.max(MIN_STEP_TICKS, Math.round(BASE_STEP_TICKS / rate));
        return ticks % interval == 0;
    }

    /** 沿墙跑落一步：墙上踏点扬墙屑，响这面墙的脚步声。踏点那格是空的就什么也不做。 */
    public static void wallStep(ServerPlayer player, Direction wall) {
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        double reach = player.getBbWidth() / 2 + WALL_SURFACE_GAP;
        double x = player.getX() + wall.getStepX() * reach;
        double y = player.getY() + WALL_FOOT_HEIGHT;
        double z = player.getZ() + wall.getStepZ() * reach;
        BlockState block = level.getBlockState(BlockPos.containing(x + wall.getStepX() * WALL_SURFACE_GAP * 2, y,
                z + wall.getStepZ() * WALL_SURFACE_GAP * 2));
        if (block.isAir()) {
            return;
        }
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, block), x, y, z, WALL_CHIPS,
                WALL_CHIP_SPREAD, WALL_CHIP_SPREAD, WALL_CHIP_SPREAD, WALL_CHIP_SPEED);
        level.playSound(null, x, y, z, block.getSoundType().getStepSound(), SoundSource.PLAYERS,
                WALL_STEP_VOLUME, jitter(player, WALL_STEP_PITCH));
    }

    /** 水上漂落一步：脚下一圈向外扩的涟漪、几点水花、一声轻拍水。 */
    public static void waterStep(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        double y = player.getY() - WATER_BELOW_FEET;
        for (int i = 0; i < RIPPLE_POINTS; i++) {
            double angle = Math.PI * 2 * i / RIPPLE_POINTS;
            double dx = Math.cos(angle);
            double dz = Math.sin(angle);
            level.sendParticles(ParticleTypes.FISHING, player.getX() + dx * RIPPLE_RADIUS, y,
                    player.getZ() + dz * RIPPLE_RADIUS, 0, dx, 0, dz, RIPPLE_SPEED);
        }
        level.sendParticles(ParticleTypes.SPLASH, player.getX(), y, player.getZ(), SPLASH_DROPS,
                SPLASH_SPREAD, 0, SPLASH_SPREAD, 0);
        level.playSound(null, player.getX(), y, player.getZ(),
                MeridianSounds.get("move.water.splash"), SoundSource.PLAYERS,
                WATER_STEP_VOLUME, jitter(player, WATER_STEP_PITCH));
    }

    private static float jitter(ServerPlayer player, float pitch) {
        // 在基准音高上下随机浮动一点。
        return pitch + (player.getRandom().nextFloat() * 2 - 1) * PITCH_JITTER;
    }
}

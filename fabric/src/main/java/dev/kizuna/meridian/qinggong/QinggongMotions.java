package dev.kizuna.meridian.qinggong;

import dev.kizuna.playeranimation.animation.PlayerAnimationAction;
import dev.kizuna.playeranimation.server.ServerPlayerAnimations;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 真炁轻功的动作播放。剪辑由动画仓提供，还没交的剪辑就不播（不借别的剪辑顶替），只记一次日志；
 * 播放出错也只记日志，不让轻功本身失败。
 */
public final class QinggongMotions {
    /** 踏空二段跳。 */
    public static final String AIR_STEP = "qinggong_air_step";
    /** 水上漂，循环。 */
    public static final String WATER_RUN = "qinggong_water_run";
    /** 水上漂失速下沉。 */
    public static final String WATER_SINK = "qinggong_water_sink";

    /** 动作快慢的下限：腿再弱也不慢过半速，免得一式拖成慢镜头。 */
    public static final float MIN_RATE = 0.6f;
    /** 动作快慢的上限：腿再强也不快过这个倍数，免得剪辑糊成一下。 */
    public static final float MAX_RATE = 1.5f;

    /** 飞檐走壁，墙在右手边，循环。 */
    public static final String WALL_RUN_RIGHT = "qinggong_wall_run_right";
    /** 飞檐走壁，墙在左手边，循环（另做的一条，不是镜像）。 */
    public static final String WALL_RUN_LEFT = "qinggong_wall_run_left";
    /** 快速爬墙，循环（贴墙攀爬时经 PA 攀爬覆盖播，不走 play）。 */
    public static final String WALL_CLIMB_FAST = "qinggong_wall_climb_fast";
    /** 滑翔张身（停在末帧），之后接循环。 */
    public static final String GLIDE_OPEN = "qinggong_glide_open";
    /** 滑翔，循环。 */
    public static final String GLIDE = "qinggong_glide";
    /** 滑翔落地屈膝卸力。 */
    public static final String GLIDE_LAND = "qinggong_glide_land";
    /** 从墙上蹬开（基础轻功挂墙蹬墙同一个动作）。 */
    public static final String WALL_KICK = "qinggong_wall_kick";

    private static final Logger LOG = LoggerFactory.getLogger(QinggongMotions.class);
    private static final Set<String> REPORTED = ConcurrentHashMap.newKeySet();

    private QinggongMotions() {
        // 只有静态入口。
    }

    /** 发力的式（踏空、跑水）按腿爆发定快慢；含训练、疲劳、伤势。 */
    public static float burstRate(QinggongLegs legs) {
        return clamp(legs.burst());
    }

    /** 失力的式（下沉）按腿耐力定快慢：耐力差的人挣扎得慢。 */
    public static float enduranceRate(QinggongLegs legs) {
        return clamp(legs.endurance());
    }

    /** 腿的比值折成播放快慢。 */
    static float clamp(double ratio) {
        // 比值夹进上下限；NaN 按常速。
        if (Double.isNaN(ratio)) {
            return 1;
        }
        return (float) Math.max(MIN_RATE, Math.min(MAX_RATE, ratio));
    }

    /** 按给定快慢从此刻起播一段；动画仓里没有这段就跳过。 */
    public static void play(ServerPlayer player, String clip, float rate) {
        play(player, clip, rate, 0);
    }

    /** 同上，但剪辑从第 skip 刻（剪辑自己的刻）接着播，前面的不要。 */
    public static void play(ServerPlayer player, String clip, float rate, double skip) {
        try {
            if (!ServerPlayerAnimations.animationIds().contains(clip)) {
                missing(clip);
                return;
            }
            // 动画仓只许放慢，给它大于 1 的快慢会整段不播；身体强的人位移照快，剪辑按常速。
            float shown = Math.min(1, rate);
            long now = player.level().getGameTime();
            ServerPlayerAnimations.playFrom(player, clip, Math.max(0, now - Math.round(skip / shown)), shown);
        } catch (RuntimeException failure) {
            // 动作出错不影响轻功结算。
            LOG.warn("轻功动作 {} 播放失败", clip, failure);
        }
    }

    /** 动画仓里有没有这段；没有就记一次日志。出错按没有算。 */
    public static boolean available(String clip) {
        try {
            if (ServerPlayerAnimations.animationIds().contains(clip)) {
                return true;
            }
        } catch (RuntimeException failure) {
            LOG.warn("查轻功动作 {} 失败", clip, failure);
            return false;
        }
        missing(clip);
        return false;
    }

    /** 攀爬覆盖能不能交这段：PA 的攀爬调度只认它动作表里登记过、标了已交付的剪辑，别的交过去会让它崩。 */
    public static boolean climbable(String clip) {
        if (!available(clip)) {
            return false;
        }
        try {
            PlayerAnimationAction action = PlayerAnimationAction.find(clip);
            if (action != null && action.delivered()) {
                return true;
            }
        } catch (RuntimeException failure) {
            LOG.warn("查 PA 动作表里的 {} 失败", clip, failure);
            return false;
        }
        if (REPORTED.add(clip + "@climb")) {
            LOG.info("轻功动作 {} 有剪辑，但 PA 动作表还没登记，攀爬时先播默认攀爬", clip);
        }
        return false;
    }

    /** 停一段循环；没有就什么也不做。 */
    public static void stop(ServerPlayer player, String clip) {
        try {
            if (ServerPlayerAnimations.animationIds().contains(clip)) {
                ServerPlayerAnimations.stop(player, clip);
            }
        } catch (RuntimeException failure) {
            LOG.warn("轻功动作 {} 停止失败", clip, failure);
        }
    }

    private static void missing(String clip) {
        // 每段只报一次，免得刷日志。
        if (REPORTED.add(clip)) {
            LOG.info("轻功动作 {} 还没有剪辑，先不播", clip);
        }
    }
}

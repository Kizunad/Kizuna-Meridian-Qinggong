package dev.kizuna.meridian.qinggong;

import dev.kizuna.meridian.burden.fabric.BurdenLoad;
import net.minecraft.server.level.ServerPlayer;

/** 真炁轻功读负重：负重附属给的走跑做功倍率（不小于 1）。到了配置的门槛就做不出，不到时费用乘它。 */
public final class QinggongBurden {
    private QinggongBurden() {
        // 只有静态入口。
    }

    /** 此刻的负重倍率。只能在服务端主线程调用。 */
    public static double multiplier(ServerPlayer player) {
        return BurdenLoad.currentMultiplier(player);
    }

    /** 太重，做不出这几套。 */
    public static boolean blocked(double multiplier) {
        return multiplier >= QinggongArtConfig.get().burdenBlockMultiplier();
    }
}

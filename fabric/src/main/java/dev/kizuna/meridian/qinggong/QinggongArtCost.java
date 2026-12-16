package dev.kizuna.meridian.qinggong;

import net.minecraft.server.level.ServerPlayer;

import java.util.Optional;

/**
 * 真炁轻功一笔费用：真元为主、体力为辅，两样都乘负重倍率。先看两样都够，再依次扣，
 * 免得扣了一样另一样不够白扣（同一服务端线程里中间没人改身体）。
 */
public final class QinggongArtCost {
    private QinggongArtCost() {
        // 只有静态入口。
    }

    /** 付一笔；不够就一分不扣，返回 TIRED。 */
    public static QinggongStamina.Payment pay(ServerPlayer player, double qi, double staminaRatio) {
        // 两样余额都读一次，任一读不到算没身体。
        Optional<Double> balance = QinggongQi.balance(player);
        Optional<Double> stamina = QinggongStamina.remainingRatio(player);
        if (balance.isEmpty() || stamina.isEmpty()) {
            return QinggongStamina.Payment.NO_BODY;
        }
        if (balance.get() < qi || stamina.get() < staminaRatio) {
            return QinggongStamina.Payment.TIRED;
        }
        QinggongStamina.Payment paidStamina = QinggongStamina.pay(player, staminaRatio);
        if (paidStamina != QinggongStamina.Payment.PAID) {
            return paidStamina;
        }
        return QinggongQi.pay(player, qi);
    }
}

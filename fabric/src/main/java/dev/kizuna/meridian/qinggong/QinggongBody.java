package dev.kizuna.meridian.qinggong;

/**
 * 做轻功的身体：付体力、报素质。玩家由 {@link QinggongStamina#of} 给出；
 * 非玩家的实体（如开脉生物）自己实现，经 {@link QinggongServer#climb} 等入口触发同一套规则。
 */
public interface QinggongBody {
    /** 按体力总量的比例付一笔；不够就一分不扣。 */
    QinggongStamina.Payment pay(double capacityRatio);

    /** 此刻的素质倍数（读当前的疲劳与伤势，每次结算时刷新）。 */
    QinggongFitness fitness();
}

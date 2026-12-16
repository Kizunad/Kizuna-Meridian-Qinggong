package dev.kizuna.meridian.qinggong;

/** 腿肌此刻的爆发、力量、耐力，相对身体定义基准的倍数（含训练、疲劳、伤势，已夹进配置上下限）。 */
public record QinggongLegs(double burst, double strength, double endurance) {
    /** 读不到身体时按基准身体算。 */
    public static final QinggongLegs NEUTRAL = new QinggongLegs(1, 1, 1);
}

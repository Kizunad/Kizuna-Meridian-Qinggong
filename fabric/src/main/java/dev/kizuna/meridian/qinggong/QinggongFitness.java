package dev.kizuna.meridian.qinggong;

/**
 * 身体素质对轻功的加成，各项都是倍数，1 为身体定义的基准：
 * 爬墙速度、挂墙时长、蹬墙的水平与竖直速度。由腿臂肌肉此刻的力量、爆发、耐力算出，
 * 带训练成长、疲劳和伤势，并夹在配置的上下限之内。
 */
public record QinggongFitness(double climb, double hang, double kickHorizontal, double kickVertical) {
    /** 没有身体数据的实体（或基准身体）按 1 倍算。 */
    public static final QinggongFitness NEUTRAL = new QinggongFitness(1, 1, 1, 1);
}

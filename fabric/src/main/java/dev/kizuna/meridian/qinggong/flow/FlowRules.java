package dev.kizuna.meridian.qinggong.flow;

/** 连贯移动的算式：每种移动此刻该多快、做多久。全是纯函数，数值在 {@link FlowConfig}，单位格和 tick。 */
public final class FlowRules {
    /** 「刚在疾跑」「刚离地」「提前按下」各宽限几 tick。 */
    public static final int SPRINT_GRACE = 8;
    public static final int COYOTE = 4;
    public static final int BUFFER = 5;
    /** 过了沿往下贴墙顶的速度；过沿后最多再管几 tick。 */
    public static final double LEDGE_SETTLE = 0.1;
    public static final int LEDGE_OVER_TICKS = 8;
    /** 原版自己迈得上去的高度：比这还矮的沿不用攀。 */
    public static final double STEP = 0.6;
    /** move_ledge_climb 的几何：第 0 刻沿比脚高 1.44 格，每刻升 0.3 格，第 4.8 刻到沿。 */
    static final double CLIP_ABOVE = 1.44;
    static final double CLIP_LIFT = 0.3;
    static final double CLIP_TOP = CLIP_ABOVE / CLIP_LIFT;
    /** 原版的常数：疾跑起跳自带的前冲、地面摩擦剩几成、疾跑一步加多少。 */
    static final double VANILLA_JUMP_PUSH = 0.2;
    static final double GROUND_KEEP = 0.546;
    static final double VANILLA_SPRINT_STEP = 0.13;

    private FlowRules() { }

    /** 踩实交回跑步时留多少速度：动作里给的速度没过地面摩擦，要先折一遍，不然原版那一步和起跳前冲会叠在满速上。 */
    public static double handoff(FlowConfig config, double speed) {
        return Math.min(speed * GROUND_KEEP, config.handoffPeak() - VANILLA_JUMP_PUSH - VANILLA_SPRINT_STEP);
    }

    /** 滑铲第 tick 刻的速度。爆发差的人起步加得少，但不比跑慢；耐力差的人衰减得快。 */
    public static double slide(FlowConfig config, FlowFitness fitness, double entry, int tick, boolean covered) {
        FlowConfig.Slide slide = config.slide();
        double start = entry * (1 + (slide.boost() - 1) * fitness.legBurst());
        double keep = 1 - (1 - slide.keep()) / fitness.legEndurance();
        double now = start * Math.pow(keep, tick);
        return covered ? Math.max(slide.covered(), now) : now;
    }

    /** 最多滑几 tick。 */
    public static int slideTicks(FlowConfig config, FlowFitness fitness) {
        return Math.max(1, (int) Math.round(config.slide().ticks() * fitness.legEndurance()));
    }

    /** 这一刻滑铲该不该收：压着头就不收，站不起来。 */
    public static boolean slideOver(FlowConfig config, FlowFitness fitness, double speed, int tick, boolean covered) {
        return !covered && (tick >= slideTicks(config, fitness) || speed < config.slide().stop());
    }

    /** 翻上每 tick 升多少。 */
    public static double lift(FlowConfig config, FlowFitness fitness) {
        return config.ledge().lift() * fitness.armStrength();
    }

    /** 从抓住到翻过去最多几 tick。 */
    public static int ledgeTicks(FlowConfig config, FlowFitness fitness) {
        return (int) Math.ceil(config.ledge().reach() / lift(config, fitness)) + LEDGE_OVER_TICKS;
    }

    /** 翻上剪辑播多快：剪辑按每刻升 0.3 格做的，臂弱升得慢就跟着放慢；动画仓不许加快。 */
    public static double climbRate(FlowConfig config, FlowFitness fitness) {
        return Math.min(1, lift(config, fitness) / CLIP_LIFT);
    }

    /** 翻上剪辑从第几刻播起：抓住时沿已经不高，就跳过前面几刻，让脚踩上沿的那一刻正好升到沿。 */
    public static double climbSkip(FlowConfig config, FlowFitness fitness, double above) {
        double left = above / lift(config, fitness) * climbRate(config, fitness);
        return Math.max(0, Math.min(CLIP_TOP, CLIP_TOP - left));
    }

    /**
     * 这个沿该不该抓：够得着，而且原版自己上不去——高出起跳处超过一跳，或者正在往下掉、沿还在膝盖以上。
     *
     * @param above 沿比脚高多少
     * @param overTakeoff 沿比起跳处高多少
     */
    public static boolean grabs(FlowConfig config, double above, double overTakeoff, boolean falling, double fallen) {
        FlowConfig.Ledge ledge = config.ledge();
        return above > 0 && above <= ledge.reach() && fallen <= ledge.fall()
                && (overTakeoff >= ledge.height() || falling && above > STEP);
    }
}

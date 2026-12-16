package dev.kizuna.meridian.qinggong;

/** 轻功的数值：速度单位为格/tick，费用按体力总量的比例算，换成焦耳由身体当时的体力总量决定。 */
public final class QinggongRules {
    /** 贴墙时朝墙里压的水平速度，让身体始终贴着墙面，原版反作弊才不会把挂墙当悬空。 */
    public static final double WALL_PRESS_SPEED = 0.03;
    /** 判墙的探测距离（格）；要小于原版悬空检查的 0.0625 外扩加上贴墙压力，贴墙状态下总能探到。 */
    public static final double WALL_REACH = 0.1;
    /** 水面上离墙多近（格）就让给爬墙：贴墙优先爬墙，离墙这么远以外才水上漂（orch 12-17）。 */
    public static final double WATER_WALL_CLEARANCE = 0.5;
    /** 探墙时从脚往上让开的高度（格），脚下的水面和同高的岸不算墙。 */
    public static final double WATER_WALL_PROBE_LIFT = 0.5;
    /** 视线与墙面法线反向的夹角余弦下限，约 60°，要大致面朝墙。 */
    public static final double FACING_MINIMUM = 0.5;
    /** 付体力的间隔（tick）；每 4 tick 结一次，免得每 tick 读写身体。 */
    public static final int PAY_INTERVAL_TICKS = 4;
    /** 爬墙每秒耗体力总量的比例。满体力约能爬 33 秒。 */
    public static final double CLIMB_RATIO_PER_SECOND = 0.03;
    /** 挂墙每秒耗体力总量的比例。 */
    public static final double HANG_RATIO_PER_SECOND = 0.005;
    /** 一次蹬墙一跳耗体力总量的比例。 */
    public static final double KICK_RATIO = 0.05;
    /** 起手至少要有的体力比例，低于它爬不上去。 */
    public static final double START_RATIO = 0.01;
    /** 两次蹬墙之间的最短间隔（tick）。 */
    public static final int KICK_COOLDOWN_TICKS = 10;
    /** 体力不足提示的最短间隔（tick），免得刷屏。 */
    public static final int TIRED_HINT_TICKS = 40;

    private QinggongRules() {
        // 只有常量。
    }
}

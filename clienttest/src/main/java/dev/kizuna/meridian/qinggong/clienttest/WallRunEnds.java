package dev.kizuna.meridian.qinggong.clienttest;

/** 实拍测试读的最近一次沿墙跑结束原因；由测试源集里的混入写，正式代码不知道它。 */
public final class WallRunEnds {
    private static volatile String last = "";

    private WallRunEnds() {
        // 只有静态入口。
    }

    /** 混入在服务端线程记一次结束原因。 */
    public static void record(String reason) {
        last = reason;
    }

    /** 最近一次结束原因；还没结束过为空串。 */
    public static String last() {
        return last;
    }
}

package dev.kizuna.meridian.qinggong.flow;

/**
 * 此刻的身体能把连贯移动做成什么样：三个倍数已夹进配置上下限；slide、ledge 是做不做得出（伤势、负重、体力）。
 * 服务端算，变了才发给本人客户端。
 */
public record FlowFitness(double legBurst, double legEndurance, double armStrength, boolean slide, boolean ledge) {
    /** 基准身体，什么都做得出。 */
    public static final FlowFitness NEUTRAL = new FlowFitness(1, 1, 1, true, true);

    /**
     * 由没夹过的比值算：原来的倍数夹到下限以后看不出伤得多重，所以门槛拿原值比。
     *
     * @param blocked 重到负重附属的禁用门槛
     * @param stamina 剩余体力占总量的比例
     * @param cost 负重折出来的体力费倍数
     */
    public static FlowFitness of(FlowConfig config, double legBurst, double legEndurance, double armStrength,
                                 boolean blocked, double stamina, double cost) {
        FlowConfig.Body body = config.body();
        boolean legs = Math.min(legBurst, legEndurance) >= body.weakest();
        boolean arms = armStrength >= body.weakest();
        return new FlowFitness(body.clamp(legBurst), body.clamp(legEndurance), body.clamp(armStrength),
                legs && stamina >= config.slide().stamina() * cost,
                arms && !blocked && stamina >= config.ledge().stamina() * cost);
    }

    public boolean allows(Flow.Move move) {
        return switch (move) {
            case NONE -> true;
            case SLIDE -> slide;
            case LEDGE -> ledge;
        };
    }
}

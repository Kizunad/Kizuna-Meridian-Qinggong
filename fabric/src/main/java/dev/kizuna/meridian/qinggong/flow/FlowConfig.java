package dev.kizuna.meridian.qinggong.flow;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;
import org.tomlj.Toml;
import org.tomlj.TomlParseResult;

/**
 * config/meridian-qinggong-flow.toml：凡人的连贯移动（滑铲、攀沿翻上）。速度单位格/tick，长度格，时间 tick。
 * 服务端读文件，进服时原文发给客户端，两端按同一份算；客户端自己的文件不管用。
 */
public record FlowConfig(String text, Body body, Slide slide, Ledge ledge, double handoffPeak) {
    /** 身体素质：倍数上下限；此刻不到基准这么多就做不出。 */
    public record Body(double minimum, double maximum, double weakest) {
        public double clamp(double ratio) {
            return Double.isNaN(ratio) ? 1 : Math.max(minimum, Math.min(maximum, ratio));
        }
    }

    /** 滑铲：起速比跑速多几倍、每 tick 剩几成、滑几 tick、慢到多少就收、压着头时的最低速、体力占总量多少。 */
    public record Slide(double boost, double keep, int ticks, double stop, double covered, double stamina) { }

    /** 攀沿：够得着多高、每 tick 升多少、过沿往里走多快、沿至少高出起跳处多少才算、最多掉了多远还抓得住、体力。 */
    public record Ledge(double reach, double lift, double forward, double height, double fall, double stamina) { }

    private static final String FILE = "meridian-qinggong-flow.toml";
    static final String DEFAULT_TEXT = """
            # 凡人的连贯移动。速度单位为格/tick，长度为格，时间为 tick，体力为占总量的比例。
            # 动作交回原版跑步时，跑速加原版起跳那一推最快到多少。
            handoff_peak = 0.485

            # 身体素质倍数（参与肌肉此刻相对基准的比值）的下限与上限；低于 weakest 就做不出这个动作。
            [body]
            min_scale = 0.5
            max_scale = 1.5
            weakest = 0.3

            # 滑铲：疾跑中按潜行。腿的爆发管起速，腿的耐力管滑多远。
            [slide]
            boost = 1.45
            keep = 0.975
            ticks = 18
            stop = 0.2
            covered = 0.22
            stamina = 0.015

            # 攀沿翻上：跳起来够得着墙沿、朝墙走。臂的力量管翻得多快。
            [ledge]
            reach = 1.6
            lift = 0.3
            forward = 0.26
            height = 1.3
            fall = 3.0
            stamina = 0.03
            """;

    private static FlowConfig current;

    /** 服务端读配置；缺文件就写默认，写错了直接报错。 */
    public static void load() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve(FILE);
        try {
            if (!Files.exists(file)) {
                Files.writeString(file, DEFAULT_TEXT);
            }
            current = parse(Files.readString(file));
        } catch (IOException failure) {
            throw new IllegalStateException("读不了连贯移动配置：" + file, failure);
        }
    }

    public static FlowConfig get() {
        if (current == null) {
            throw new IllegalStateException("连贯移动配置尚未加载");
        }
        return current;
    }

    public static FlowConfig parse(String text) {
        TomlParseResult toml = Toml.parse(text);
        if (toml.hasErrors()) {
            throw new IllegalStateException("连贯移动配置有语法错误：" + toml.errors());
        }
        var body = new Body(positive(toml, "body.min_scale"), positive(toml, "body.max_scale"),
                positive(toml, "body.weakest"));
        var slide = new Slide(positive(toml, "slide.boost"), positive(toml, "slide.keep"),
                (int) Math.round(positive(toml, "slide.ticks")), positive(toml, "slide.stop"),
                positive(toml, "slide.covered"), positive(toml, "slide.stamina"));
        var ledge = new Ledge(positive(toml, "ledge.reach"), positive(toml, "ledge.lift"),
                positive(toml, "ledge.forward"), positive(toml, "ledge.height"), positive(toml, "ledge.fall"),
                positive(toml, "ledge.stamina"));
        if (body.minimum > body.maximum || slide.boost < 1 || slide.keep >= 1 || slide.ticks < 1) {
            throw new IllegalStateException("连贯移动配置：上下限倒置，或滑铲越滑越快");
        }
        return new FlowConfig(text, body, slide, ledge, positive(toml, "handoff_peak"));
    }

    private static double positive(TomlParseResult toml, String key) {
        // 整数小数都认；缺了、不是正数就报是哪个键。
        if (!(toml.get(key) instanceof Number value) || !Double.isFinite(value.doubleValue()) || value.doubleValue() <= 0) {
            throw new IllegalStateException("连贯移动配置缺少正数：" + key);
        }
        return value.doubleValue();
    }
}

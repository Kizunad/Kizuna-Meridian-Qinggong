package dev.kizuna.meridian.qinggong.flow;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;
import org.tomlj.Toml;
import org.tomlj.TomlParseResult;

/**
 * config/meridian-qinggong-flow.toml：凡人的连贯移动（滑铲、滑铲起跳、上墙跑、攀沿翻上、落地前滚）。速度单位格/tick，长度格，时间 tick。
 * 服务端读文件，进服时原文发给客户端，两端按同一份算；客户端自己的文件不管用。
 */
public record FlowConfig(String text, Body body, Slide slide, SlideJump slideJump, WallUp wallUp, Ledge ledge,
                         Roll roll, double handoffPeak) {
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

    /** 滑铲起跳：离地那一刻往上多快、至少带着进滑铲前跑速的几倍、腾空每 tick 剩几成、体力。 */
    public record SlideJump(double lift, double carry, double keep, double stamina) { }

    /** 上墙跑：贴墙前至少多快、起初每 tick 升多少、逐 tick 少多少、最多几 tick、体力。 */
    public record WallUp(double entry, double lift, double loss, int ticks, double stamina) { }

    /** 落地前滚：至少掉了多高、滚几 tick、至少滚多快、少算几格摔落、体力。 */
    public record Roll(double fall, int ticks, double speed, double forgives, double stamina) { }

    /** 做这一段要多少体力（占总量的比例）。 */
    public double stamina(Flow.Move move) {
        return switch (move) {
            case NONE -> 0;
            case SLIDE -> slide.stamina();
            case LEDGE -> ledge.stamina();
            case SLIDE_JUMP -> slideJump.stamina();
            case WALL_UP -> wallUp.stamina();
            case ROLL -> roll.stamina();
        };
    }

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

            # 滑铲起跳：滑铲中按跳。腿的力量管多高，腿的爆发管多快；再弱也不低于原版的跳。
            [slide_jump]
            lift = 0.5
            carry = 1.2
            keep = 0.99
            stamina = 0.02

            # 上墙跑：疾跑着起跳、按住跳撞上高墙。腿的力量管跑多高；ticks 对着剪辑的长度。
            [wall_up]
            entry = 0.2
            lift = 0.36
            loss = 0.022
            ticks = 12
            stamina = 0.03

            # 攀沿翻上：跳起来够得着墙沿、朝墙走。臂的力量管翻得多快。
            [ledge]
            reach = 1.6
            lift = 0.3
            forward = 0.26
            height = 1.3
            fall = 3.0
            stamina = 0.03

            # 落地前滚：从 fall 格以上掉下来，着地前一瞬按潜行。腿的力量和耐力管少算几格摔落；ticks 对着剪辑的长度。
            [roll]
            fall = 3.0
            ticks = 8
            speed = 0.3
            forgives = 4.0
            stamina = 0.02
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
        var slideJump = new SlideJump(positive(toml, "slide_jump.lift"), positive(toml, "slide_jump.carry"),
                positive(toml, "slide_jump.keep"), positive(toml, "slide_jump.stamina"));
        var wallUp = new WallUp(positive(toml, "wall_up.entry"), positive(toml, "wall_up.lift"),
                positive(toml, "wall_up.loss"), (int) Math.round(positive(toml, "wall_up.ticks")),
                positive(toml, "wall_up.stamina"));
        var roll = new Roll(positive(toml, "roll.fall"), (int) Math.round(positive(toml, "roll.ticks")),
                positive(toml, "roll.speed"), positive(toml, "roll.forgives"), positive(toml, "roll.stamina"));
        if (body.minimum > body.maximum || slide.boost < 1 || slide.keep >= 1 || slide.ticks < 1
                || slideJump.carry < 1 || slideJump.keep > 1 || wallUp.ticks < 1 || roll.ticks < 1) {
            throw new IllegalStateException("连贯移动配置：上下限倒置，或滑铲、起跳越走越快，或刻数不到 1");
        }
        return new FlowConfig(text, body, slide, slideJump, wallUp, ledge, roll, positive(toml, "handoff_peak"));
    }

    private static double positive(TomlParseResult toml, String key) {
        // 整数小数都认；缺了、不是正数就报是哪个键。
        if (!(toml.get(key) instanceof Number value) || !Double.isFinite(value.doubleValue()) || value.doubleValue() <= 0) {
            throw new IllegalStateException("连贯移动配置缺少正数：" + key);
        }
        return value.doubleValue();
    }
}

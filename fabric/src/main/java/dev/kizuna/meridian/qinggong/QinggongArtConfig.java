package dev.kizuna.meridian.qinggong;

import net.fabricmc.loader.api.FabricLoader;
import org.tomlj.Toml;
import org.tomlj.TomlParseResult;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * config/meridian-qinggong-arts.toml：五套真炁轻功的费用与力道。和 0.1.1 的 meridian-qinggong.toml 分开，
 * 旧配置不用改；这份缺哪个键就用默认值（以后加键也不会让旧文件读不进来），写错了直接报错。
 */
public record QinggongArtConfig(double airStepQi, double airStepStaminaRatio, double airStepVertical,
                                double airStepForward, int airStepCooldownTicks,
                                double waterRunQiPerSecond, double waterRunStaminaPerSecond,
                                double waterRunSpeedBonus, double waterRunHardLandingSpeed,
                                double burdenBlockMultiplier, WallRun wallRun, FastClimb fastClimb, Glide glide) {
    static final String FILE = "meridian-qinggong-arts.toml";
    private static final String DEFAULT_TEXT = """
            # 真炁轻功。真元以「真元」计（基础功法一式约 8–15）；体力以体力总量的比例计；速度单位为格/tick。
            # 踏空二段跳（一次腾空只能踏一次，不随境界加）：一次的真元、体力、竖直与前向速度基准，两次之间最短间隔。
            air_step_qi = 5.0
            air_step_stamina_ratio = 0.02
            air_step_vertical = 0.55
            air_step_forward = 0.25
            air_step_cooldown_ticks = 6
            # 水上漂（按住轻功键才踩得住水面）：踩在水面上每秒的真元、体力比例，水面上的额外速度倍数基准（0.3 即快三成）。
            water_run_qi_per_second = 2.0
            water_run_stamina_per_second = 0.01
            water_run_speed_bonus = 0.3
            # 水上漂时从高处落到水面：照原版落水不摔，只有着水那一刻向下速度超过这个数（格/tick）才照落地算摔伤。
            # 1.2 约等于从 13 格高处直落；滑翔着水本来就不摔。（用户 12-18 定稿，rev 579。）
            water_run_hard_landing_speed = 1.2
            # 负重：走跑做功倍率到这个数（负重附属的「重载」从 2 倍起）就做不出二段跳和水上漂；不到时费用乘这个倍率。
            burden_block_multiplier = 2.0
            # 飞檐走壁：沿墙跑每秒的真元、体力比例，沿墙速度基准（疾跑约 0.28），最大下沉速度，
            # 上墙那一拔的向上速度（乘腿力量；0.5 约脚离地 2.8 格），
            # 一次最长几 tick（乘腿耐力；40 tick 乘沿墙速度约 12 格）。用户 12-18 定稿，rev 579。负重不禁，只让费用变贵。
            wall_run_qi_per_second = 3.0
            wall_run_stamina_per_second = 0.02
            wall_run_speed = 0.32
            wall_run_sink = 0.05
            wall_run_lift = 0.5
            wall_run_ticks = 40
            # 快速爬墙（学会后贴墙攀爬自动用上，不需要轻身散）：爬时每秒的真元，爬速倍数，体力费倍数。
            fast_climb_qi_per_second = 1.5
            fast_climb_speed = 1.8
            fast_climb_stamina_factor = 0.5
            # 高处缓落滑翔：每秒的真元、体力比例，前飘速度基准，最大下落速度，一次最长几 tick（乘臂耐力），
            # 至少已经下落多少格才张得开（服务端按摔落距离核）。
            glide_qi_per_second = 1.0
            glide_stamina_per_second = 0.01
            glide_speed = 0.22
            glide_sink = 0.1
            glide_ticks = 100
            glide_min_fall = 1.0
            """;
    private static final QinggongArtConfig DEFAULTS = parse(DEFAULT_TEXT);

    private static QinggongArtConfig current;

    /** 读配置；缺文件就写默认。 */
    public static QinggongArtConfig load() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve(FILE);
        try {
            if (!Files.exists(file)) {
                Files.writeString(file, DEFAULT_TEXT);
            }
            current = parse(Files.readString(file));
        } catch (IOException failure) {
            throw new IllegalStateException("读不了轻功配置：" + file, failure);
        }
        return current;
    }

    public static QinggongArtConfig get() {
        if (current == null) {
            throw new IllegalStateException("真炁轻功配置尚未加载");
        }
        return current;
    }

    /** 测试用：换一份配置。 */
    public static void use(QinggongArtConfig config) {
        current = config;
    }

    /** 默认值（测试拿它改一两项）。 */
    public static QinggongArtConfig defaults() {
        return DEFAULTS;
    }

    public static QinggongArtConfig parse(String text) {
        // 缺的键取默认（解析默认文本本身时 DEFAULTS 还是空，那时每个键都在）；有的键必须合法。
        TomlParseResult toml = Toml.parse(text);
        if (toml.hasErrors()) {
            throw new IllegalStateException("真炁轻功配置有语法错误：" + toml.errors());
        }
        QinggongArtConfig base = DEFAULTS;
        return new QinggongArtConfig(
                number(toml, "air_step_qi", base == null ? null : base.airStepQi),
                number(toml, "air_step_stamina_ratio", base == null ? null : base.airStepStaminaRatio),
                positive(toml, "air_step_vertical", base == null ? null : base.airStepVertical),
                number(toml, "air_step_forward", base == null ? null : base.airStepForward),
                (int) number(toml, "air_step_cooldown_ticks", base == null ? null : (double) base.airStepCooldownTicks),
                number(toml, "water_run_qi_per_second", base == null ? null : base.waterRunQiPerSecond),
                number(toml, "water_run_stamina_per_second", base == null ? null : base.waterRunStaminaPerSecond),
                number(toml, "water_run_speed_bonus", base == null ? null : base.waterRunSpeedBonus),
                positive(toml, "water_run_hard_landing_speed", base == null ? null : base.waterRunHardLandingSpeed),
                positive(toml, "burden_block_multiplier", base == null ? null : base.burdenBlockMultiplier),
                wallRun(toml, base == null ? null : base.wallRun),
                fastClimb(toml, base == null ? null : base.fastClimb),
                glide(toml, base == null ? null : base.glide));
    }

    /** 飞檐走壁的一组数。 */
    public record WallRun(double qiPerSecond, double staminaPerSecond, double speed, double sink, double lift,
                          int ticks) {
    }

    /** 快速爬墙的一组数。 */
    public record FastClimb(double qiPerSecond, double speed, double staminaFactor) {
    }

    /** 高处缓落滑翔的一组数。 */
    public record Glide(double qiPerSecond, double staminaPerSecond, double speed, double sink, int ticks,
                        double minFall) {
    }

    private static WallRun wallRun(TomlParseResult toml, WallRun base) {
        // 缺键取 base（解析默认文本时 base 为空，那时每个键都在）。
        return new WallRun(
                number(toml, "wall_run_qi_per_second", base == null ? null : base.qiPerSecond),
                number(toml, "wall_run_stamina_per_second", base == null ? null : base.staminaPerSecond),
                positive(toml, "wall_run_speed", base == null ? null : base.speed),
                number(toml, "wall_run_sink", base == null ? null : base.sink),
                number(toml, "wall_run_lift", base == null ? null : base.lift),
                (int) positive(toml, "wall_run_ticks", base == null ? null : (double) base.ticks));
    }

    private static FastClimb fastClimb(TomlParseResult toml, FastClimb base) {
        // 同上。
        return new FastClimb(
                number(toml, "fast_climb_qi_per_second", base == null ? null : base.qiPerSecond),
                positive(toml, "fast_climb_speed", base == null ? null : base.speed),
                number(toml, "fast_climb_stamina_factor", base == null ? null : base.staminaFactor));
    }

    private static Glide glide(TomlParseResult toml, Glide base) {
        // 同上。
        return new Glide(
                number(toml, "glide_qi_per_second", base == null ? null : base.qiPerSecond),
                number(toml, "glide_stamina_per_second", base == null ? null : base.staminaPerSecond),
                number(toml, "glide_speed", base == null ? null : base.speed),
                positive(toml, "glide_sink", base == null ? null : base.sink),
                (int) positive(toml, "glide_ticks", base == null ? null : (double) base.ticks),
                number(toml, "glide_min_fall", base == null ? null : base.minFall));
    }

    private static double number(TomlParseResult toml, String key, Double fallback) {
        // 非负有限数；缺了用默认。整数写法（如 6）tomlj 读成长整型，一并接受。
        Object raw = toml.get(key);
        if (raw == null) {
            if (fallback == null) {
                throw new IllegalStateException("真炁轻功配置缺少：" + key);
            }
            return fallback;
        }
        if (!(raw instanceof Number value) || !Double.isFinite(value.doubleValue()) || value.doubleValue() < 0) {
            throw new IllegalStateException("真炁轻功配置要非负数：" + key);
        }
        return value.doubleValue();
    }

    private static double positive(TomlParseResult toml, String key, Double fallback) {
        double value = number(toml, key, fallback);
        if (value <= 0) {
            throw new IllegalStateException("真炁轻功配置要正数：" + key);
        }
        return value;
    }
}

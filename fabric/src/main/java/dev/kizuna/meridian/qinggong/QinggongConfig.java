package dev.kizuna.meridian.qinggong;

import net.fabricmc.loader.api.FabricLoader;
import org.tomlj.Toml;
import org.tomlj.TomlParseResult;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** config/meridian-qinggong.toml：基准速度、挂墙时长和身体素质倍数的上下限。缺文件时写出默认值。 */
public record QinggongConfig(double climbSpeed, double hangSeconds, double kickHorizontal, double kickVertical,
                             double minimumScale, double maximumScale, String legTag, String armTag) {
    private static final String DEFAULT_TEXT = """
            # 轻功。速度单位为格/tick。
            # 基准：爬墙上升速度、松键后挂墙秒数、蹬墙的水平与竖直速度。
            climb_speed = 0.08
            hang_seconds = 5.0
            kick_horizontal = 0.38
            kick_vertical = 0.5
            # 身体素质倍数（腿臂肌肉此刻的力量、爆发、耐力相对身体定义基准的比值）的下限与上限。
            min_scale = 0.5
            max_scale = 1.5
            # 取哪些肌肉：腿管爬速与蹬墙，臂管挂墙时长。
            leg_tissue_tag = "human:leg_muscle"
            arm_tissue_tag = "human:arm_muscle"
            """;

    private static QinggongConfig current;

    /** 读配置；缺文件就写默认。写错了直接报错，不悄悄退回默认。 */
    public static QinggongConfig load() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("meridian-qinggong.toml");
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

    public static QinggongConfig get() {
        if (current == null) {
            throw new IllegalStateException("轻功配置尚未加载");
        }
        return current;
    }

    /** 测试用：换一份配置。 */
    public static void use(QinggongConfig config) {
        current = config;
    }

    public static QinggongConfig parse(String text) {
        // 每个键都必须有，数值必须为正，上下限不能倒置。
        TomlParseResult toml = Toml.parse(text);
        if (toml.hasErrors()) {
            throw new IllegalStateException("轻功配置有语法错误：" + toml.errors());
        }
        var config = new QinggongConfig(positive(toml.getDouble("climb_speed"), "climb_speed"),
                positive(toml.getDouble("hang_seconds"), "hang_seconds"),
                positive(toml.getDouble("kick_horizontal"), "kick_horizontal"),
                positive(toml.getDouble("kick_vertical"), "kick_vertical"),
                positive(toml.getDouble("min_scale"), "min_scale"),
                positive(toml.getDouble("max_scale"), "max_scale"),
                toml.getString("leg_tissue_tag"), toml.getString("arm_tissue_tag"));
        if (config.minimumScale > config.maximumScale || config.legTag == null || config.armTag == null) {
            throw new IllegalStateException("轻功配置：上下限倒置或缺少肌肉标签");
        }
        return config;
    }

    private static double positive(Double value, String key) {
        if (value == null || !Double.isFinite(value) || value <= 0) {
            throw new IllegalStateException("轻功配置缺少正数：" + key);
        }
        return value;
    }

    /** 把素质比值夹进上下限。 */
    public double clamp(double ratio) {
        return Math.max(minimumScale, Math.min(maximumScale, ratio));
    }

    public int hangTicks() {
        return (int) Math.round(hangSeconds * 20);
    }
}

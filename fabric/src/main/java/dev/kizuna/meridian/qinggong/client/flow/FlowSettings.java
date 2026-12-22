package dev.kizuna.meridian.qinggong.client.flow;

import com.mojang.blaze3d.platform.InputConstants;
import dev.kizuna.meridian.qinggong.client.QinggongClient;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.tomlj.Toml;

/** 自动攀沿的开关：默认开；按键设置里有一个键能切（默认不绑），选择存在 config/meridian-qinggong-client.toml。 */
public final class FlowSettings {
    private static final Logger LOG = LoggerFactory.getLogger(FlowSettings.class);
    private static final String KEY = "auto_ledge";
    private static KeyMapping toggle;
    private static boolean autoLedge = true;

    private FlowSettings() { }

    static void register() {
        toggle = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.meridian_qinggong.auto_ledge",
                InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), QinggongClient.category()));
        try {
            if (Files.exists(file())) {
                autoLedge = !Boolean.FALSE.equals(Toml.parse(file()).getBoolean(KEY));
            }
        } catch (IOException failure) {
            LOG.warn("读不了 {}，自动攀沿按默认开", file(), failure);
        }
    }

    static void tick(LocalPlayer player) {
        while (toggle.consumeClick()) {
            autoLedge(!autoLedge);
            player.sendOverlayMessage(Component.translatable("message.meridian_qinggong.auto_ledge_"
                    + (autoLedge ? "on" : "off")));
        }
    }

    public static boolean autoLedge() {
        return autoLedge;
    }

    public static void autoLedge(boolean on) {
        autoLedge = on;
        try {
            Files.writeString(file(), "# 跳起来够得着墙沿、又朝墙走时，自动攀住翻上去。\n" + KEY + " = " + on + "\n");
        } catch (IOException failure) {
            LOG.warn("存不了 {}", file(), failure);
        }
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("meridian-qinggong-client.toml");
    }
}

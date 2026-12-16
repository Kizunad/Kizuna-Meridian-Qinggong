package dev.kizuna.meridian.qinggong.clienttest;

import dev.kizuna.inventoryui.client.InventoryUiClient;
import dev.kizuna.inventoryui.workspace.UiVersion;
import dev.kizuna.meridian.qinggong.QinggongArt;
import dev.kizuna.meridian.qinggong.QinggongArts;
import dev.kizuna.meridian.qinggong.client.QinggongCodex;
import dev.kizuna.meridian.technique.fabric.TechniqueCodex;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

/**
 * 功法谱里的「真炁轻功」：真炁境学会踏空和滑翔（学会那一刻弹小卡），翻开功法谱直接翻到这本书，
 * 旧版、新版界面各截一张；另三套是未得的剪影加来源。截图写到运行目录 {@code screenshots/}。
 */
public final class QinggongCodexClientTest implements FabricClientGameTest {
    private static final int SETTLE_TICKS = 20;
    /** 小卡滑进来要一会儿，截在它停稳的时候。 */
    private static final int TOAST_TICKS = 30;
    /** 书页布局、图标都画好再截。 */
    private static final int PAGE_TICKS = 20;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!ClientScenes.selected(ClientScenes.CODEX)) {
            return;
        }
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            UUID id = context.computeOnClient(client -> client.player.getUUID());
            world.getServer().runCommand("gamemode survival @a");
            world.getServer().runCommand("time set noon");
            learn(world, id, QinggongArt.AIR_STEP);
            context.waitTicks(SETTLE_TICKS);
            learn(world, id, QinggongArt.GLIDE);
            context.waitTicks(TOAST_TICKS);
            check(context.computeOnClient(client -> QinggongCodex.known(QinggongArt.AIR_STEP)
                    && QinggongCodex.known(QinggongArt.GLIDE) && !QinggongCodex.known(QinggongArt.WATER_RUN)),
                    "客户端收到的已学集合不对");
            shot(context, "codex_00_toast");
            // 小卡已经截过；收掉，免得盖住功法谱右页顶上那两条已学。
            context.runOnClient(client -> client.gui.toastManager().clear());
            UiVersion shown = context.computeOnClient(client -> InventoryUiClient.runtime().uiVersion());
            page(context, UiVersion.CLASSIC, "codex_01_classic");
            page(context, UiVersion.MODERN, "codex_02_modern");
            context.runOnClient(client -> InventoryUiClient.runtime().uiVersion(shown));
        }
    }

    private static void learn(TestSingleplayerContext world, UUID id, QinggongArt art) {
        // 进真炁境再学：走正式指令和学会入口，学会会把带着这套的已学集合发给本机。
        world.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            var source = server.createCommandSourceStack().withEntity(player);
            server.getCommands().performPrefixedCommand(source, "meridian body realm true_qi");
            check(QinggongArts.learn(player, art), "学不进" + art);
        });
    }

    private static void page(ClientGameTestContext context, UiVersion version, String name) {
        // 切到这一版界面，翻开功法谱（刚学会的书在最前），截一张再合上。
        context.runOnClient(client -> {
            InventoryUiClient.runtime().uiVersion(version);
            client.gui.setScreen(null);
            TechniqueCodex.OPEN.invoker().open();
        });
        context.waitTicks(PAGE_TICKS);
        check(context.computeOnClient(client -> client.gui.screen() != null), "功法谱没翻开");
        shot(context, name);
        context.runOnClient(client -> client.gui.setScreen(null));
        context.waitTicks(SETTLE_TICKS);
    }

    private static void shot(ClientGameTestContext context, String name) {
        // 文件名不带计数前缀，按名字排序。
        context.takeScreenshot(TestScreenshotOptions.of(name).disableCounterPrefix());
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}

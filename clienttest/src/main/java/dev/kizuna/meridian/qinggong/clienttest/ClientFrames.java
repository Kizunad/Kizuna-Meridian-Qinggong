package dev.kizuna.meridian.qinggong.clienttest;

import com.mojang.blaze3d.systems.RenderSystem;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

/** 录像截帧：在客户端线程按指定尺寸把当前画面重画一遍再存图，世界不多走一刻，相邻两帧就是相邻两刻。 */
final class ClientFrames {
    private ClientFrames() { }

    /** 按给定尺寸重画当前画面并存成一帧，世界不走。 */
    static void capture(Minecraft client, Path path, int width, int height) {
        var renderer = client.gameRenderer;
        var window = client.getWindow();
        int shownWidth = window.getWidth();
        int shownHeight = window.getHeight();
        var target = renderer.mainRenderTarget();
        // 镜头按整刻取，第一人称身体却读客户端自己的计时器；两边不同刻，身体会和镜头错开几像素。截帧时一起拨到整刻。
        float residual = residual(client, 1);
        try {
            window.setWidth(width);
            window.setHeight(height);
            target.resize(width, height);
            renderer.update(DeltaTracker.ONE);
            renderer.extract(DeltaTracker.ONE, true /* renderLevel */);
            renderer.render(DeltaTracker.ONE, true /* renderLevel */);
            RenderSystem.getDevice().createCommandEncoder().submit();
            Screenshot.takeScreenshot(target, image -> {
                try (image) {
                    image.writeToFile(path);
                } catch (IOException error) {
                    throw new UncheckedIOException(error);
                }
            });
        } finally {
            residual(client, residual);
            window.setWidth(shownWidth);
            window.setHeight(shownHeight);
            target.resize(shownWidth, shownHeight);
        }
    }

    /** 改客户端计时器的半刻余量，返回原值。 */
    private static float residual(Minecraft client, float value) {
        try {
            var field = DeltaTracker.Timer.class.getDeclaredField("deltaTickResidual");
            field.setAccessible(true);
            var timer = (DeltaTracker.Timer) client.getDeltaTracker();
            float old = field.getFloat(timer);
            field.setFloat(timer, value);
            return old;
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }
}

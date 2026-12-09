package dev.kizuna.meridian.qinggong.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.kizuna.meridian.qinggong.QinggongClimb;
import dev.kizuna.meridian.qinggong.QinggongEffects;
import dev.kizuna.meridian.qinggong.QinggongPackets;
import dev.kizuna.meridian.qinggong.QinggongWall;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

import java.util.Optional;

/**
 * 客户端：读轻功键位，有轻功效果才发按键给服务端，并在本机立刻贴墙攀爬（手感不等往返）。
 * 没有效果时按键什么也不做，也不提示。
 * 默认键 Z：已登记的各模组键位里没有人用，原版也不占（见 README「键位」）。
 */
public final class QinggongClient implements ClientModInitializer {
    private static KeyMapping climbKey;
    private boolean wasDown;
    private boolean wasJumping;

    @Override
    public void onInitializeClient() {
        // 键位在「控制」里归入「轻功」一类，可自行改键。
        KeyMapping.Category category = KeyMapping.Category.register(
                Identifier.fromNamespaceAndPath(QinggongEffects.NAMESPACE, "general"));
        climbKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.meridian_qinggong.climb",
                InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_Z, category));

        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        ClientPlayNetworking.registerGlobalReceiver(QinggongPackets.ENDED,
                (payload, context) -> QinggongClimb.clientRelease());
        ClientPlayNetworking.registerGlobalReceiver(QinggongPackets.SCALE,
                (payload, context) -> QinggongClimb.clientScale(payload.climb()));
    }

    /** 轻功键（供客户端测试按它）。 */
    public static KeyMapping climbKey() {
        return climbKey;
    }

    private void tick(Minecraft client) {
        LocalPlayer player = client.player;
        if (player == null) {
            QinggongClimb.clientRelease();
            wasDown = false;
            return;
        }

        // 没有轻功效果：按键无事发生，已有的本地贴墙也收掉。
        boolean allowed = player.hasEffect(QinggongEffects.qinggong()) && client.gui.screen() == null;
        boolean down = allowed && climbKey.isDown();
        boolean jumping = client.options.keyJump.isDown();
        boolean engaged = QinggongClimb.engaged(player);
        if (!allowed && engaged) {
            QinggongClimb.clientRelease();
            engaged = false;
        }

        // 按下沿：贴墙就在本机开爬，同时通知服务端核对。
        if (down && !wasDown && ClientPlayNetworking.canSend(QinggongPackets.INPUT)) {
            Optional<Direction> wall = QinggongWall.find(player);
            if (wall.isPresent()) {
                QinggongClimb.clientEngage(player.getUUID(), wall.get(), true);
                engaged = true;
                ClientPlayNetworking.send(new QinggongPackets.Input(QinggongPackets.Action.HOLD));
            }
        }

        // 松开沿：停住挂墙。
        if (!down && wasDown && engaged) {
            Optional<Direction> wall = QinggongWall.find(player);
            wall.ifPresent(direction -> QinggongClimb.clientEngage(player.getUUID(), direction, false));
            ClientPlayNetworking.send(new QinggongPackets.Input(QinggongPackets.Action.RELEASE));
        }

        // 贴墙中：墙随位置更新；再按跳跃就蹬墙，由服务端给速度。
        if (engaged) {
            Optional<Direction> wall = QinggongWall.find(player);
            if (wall.isPresent()) {
                QinggongClimb.clientEngage(player.getUUID(), wall.get(), down);
            }
            if (jumping && !wasJumping) {
                ClientPlayNetworking.send(new QinggongPackets.Input(QinggongPackets.Action.KICK));
            }
        }
        wasDown = down;
        wasJumping = jumping;
    }
}

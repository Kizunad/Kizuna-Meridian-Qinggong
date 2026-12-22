package dev.kizuna.meridian.qinggong.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.kizuna.meridian.qinggong.QinggongClimb;
import dev.kizuna.meridian.qinggong.QinggongEffects;
import dev.kizuna.meridian.qinggong.QinggongFastClimb;
import dev.kizuna.meridian.qinggong.QinggongGlide;
import dev.kizuna.meridian.qinggong.QinggongPackets;
import dev.kizuna.meridian.qinggong.QinggongRules;
import dev.kizuna.meridian.qinggong.QinggongWall;
import dev.kizuna.meridian.qinggong.QinggongWallRun;
import dev.kizuna.meridian.qinggong.QinggongWaterRun;
import dev.kizuna.meridian.qinggong.client.flow.FlowClient;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.util.Optional;

/**
 * 客户端：读轻功键位，有轻功效果才发按键给服务端，并在本机立刻贴墙攀爬（手感不等往返）。
 * 没有效果时按键什么也不做，也不提示。
 * 默认键 Z：已登记的各模组键位里没有人用，原版也不占（见 README「键位」）。
 */
public final class QinggongClient implements ClientModInitializer {
    /** 「刚在疾跑」的宽限，和服务端一致：贴墙那一下原版可能已经撤了疾跑。 */
    private static final int SPRINT_GRACE_TICKS = 10;
    /** 下落多快（格/tick）才试着张身；服务端另按摔落距离核。 */
    private static final double GLIDE_FALL_SPEED = 0.3;
    /** 张身被拒后隔多久（tick）再试，免得每 tick 发包。 */
    private static final int GLIDE_RETRY_TICKS = 5;
    private static KeyMapping climbKey;
    private static KeyMapping.Category category;
    private int glideRetry;
    private boolean wasDown;
    private boolean wasKeyDown;
    private int ticksSinceSprint = SPRINT_GRACE_TICKS + 1;
    private boolean wasJumping;
    /** 上一 tick 末是否已悬空：起跳那一 tick 人已离地，只凭这一 tick 会把起跳本身当成踏空。 */
    private boolean wasAirborne;

    @Override
    public void onInitializeClient() {
        // 键位在「控制」里归入「轻功」一类，可自行改键。
        category = KeyMapping.Category.register(
                Identifier.fromNamespaceAndPath(QinggongEffects.NAMESPACE, "general"));
        climbKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.meridian_qinggong.climb",
                InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_Z, category));

        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        FlowClient.register();
        ClientTickEvents.END_CLIENT_TICK.register(FlowClient::tick);
        QinggongCodex.register();
        ClientPlayNetworking.registerGlobalReceiver(QinggongPackets.ENDED,
                (payload, context) -> QinggongClimb.clientRelease());
        ClientPlayNetworking.registerGlobalReceiver(QinggongPackets.SCALE,
                (payload, context) -> QinggongClimb.clientScale(payload.climb()));
        ClientPlayNetworking.registerGlobalReceiver(QinggongPackets.WATER_RUN,
                (payload, context) -> QinggongWaterRun.clientAllow(context.player().getUUID(), payload.allowed()));
        ClientPlayNetworking.registerGlobalReceiver(QinggongPackets.FAST_CLIMB,
                (payload, context) -> QinggongFastClimb.clientPermit(context.player().getUUID(), payload.permitted()));
        ClientPlayNetworking.registerGlobalReceiver(QinggongPackets.GLIDE, (payload, context) -> {
            // 服务端准了就照它给的速度滑；结束就收掉本地状态。
            if (payload.running()) {
                QinggongGlide.clientStart(payload.speed(), payload.sink());
            } else {
                QinggongGlide.clientStop();
            }
        });
        ClientPlayNetworking.registerGlobalReceiver(QinggongPackets.WALL_RUN, (payload, context) -> {
            // 服务端准了就从此刻的竖直速度起跑（带上墙一拔）；结束就收掉本地状态。
            if (payload.running()) {
                QinggongWallRun.clientStart(payload.speed(), payload.sink(), context.player().getDeltaMovement().y,
                        payload.lift());
            } else {
                QinggongWallRun.clientStop();
            }
        });
    }

    /** 轻功键（供客户端测试按它）。 */
    public static KeyMapping climbKey() {
        return climbKey;
    }

    /** 「控制」里轻功这一类。 */
    public static KeyMapping.Category category() {
        return category;
    }

    private void airStep(Minecraft client, LocalPlayer player) {
        // 踏空：悬空时跳跃键的按下沿报给服务端；能不能踏、踏多高都由服务端定，速度经同步回来。
        // 贴墙时跳跃是蹬墙，不在这里报；没有学会的人服务端直接忽略，所以这里不看学没学。
        // 本 tick 在玩家自身 tick 之后跑：起跳那一下人已离地，所以要上一 tick 也悬空才算空中再按。
        boolean jumping = client.options.keyJump.isDown();
        boolean airborne = !player.onGround() && !player.isInWater() && !player.onClimbable()
                && !player.getAbilities().flying && !player.isFallFlying() && !player.isPassenger()
                && !QinggongClimb.engaged(player) && !QinggongWallRun.clientRunning();
        if (jumping && !wasJumping && airborne && wasAirborne && client.gui.screen() == null
                && ClientPlayNetworking.canSend(QinggongPackets.INPUT)) {
            ClientPlayNetworking.send(new QinggongPackets.Input(QinggongPackets.Action.AIR_STEP));
        }
        wasAirborne = airborne;
    }

    private void wallRun(LocalPlayer player, boolean keyDown, boolean jumpPressed) {
        // 飞檐走壁：跑着时松键收、按跳跃蹬开（服务端给速度），否则每 tick 照服务端给的速度沿墙走；
        // 没在跑时，腾空、刚在疾跑、墙在身侧（不是面朝墙）按下轻功键，报服务端，准了才起跑。
        ticksSinceSprint = player.isSprinting() ? 0 : ticksSinceSprint + 1;
        if (QinggongWallRun.clientRunning()) {
            if (!keyDown || jumpPressed) {
                QinggongWallRun.clientStop();
                send(keyDown ? QinggongPackets.Action.KICK : QinggongPackets.Action.WALL_RUN_END);
                return;
            }
            Optional<Vec3> motion = QinggongWallRun.clientMotion(player);
            if (motion.isEmpty()) {
                // 墙断了：本地先收，服务端这一 tick 也会结束。
                QinggongWallRun.clientStop();
                return;
            }
            player.setDeltaMovement(motion.get());
            return;
        }
        boolean ready = !player.onGround() && !player.isInWater() && ticksSinceSprint <= SPRINT_GRACE_TICKS
                && !QinggongClimb.engaged(player) && QinggongWall.find(player).isEmpty()
                && QinggongWall.side(player).isPresent();
        if (keyDown && !wasKeyDown && ready) {
            send(QinggongPackets.Action.WALL_RUN);
        }
    }

    private void glide(LocalPlayer player, boolean jumping) {
        // 滑翔：滑着时松跳跃就收，否则每 tick 照服务端给的速度前飘、限下落；
        // 没在滑时，下落够快、按着跳跃（踏空之后接着按住也算），隔几 tick 报一次服务端，准了才张身。
        if (QinggongGlide.clientRunning()) {
            Optional<Vec3> motion = QinggongGlide.clientMotion(player);
            if (!jumping || motion.isEmpty()) {
                QinggongGlide.clientStop();
                send(QinggongPackets.Action.GLIDE_END);
                return;
            }
            player.setDeltaMovement(motion.get());
            return;
        }
        glideRetry = Math.max(0, glideRetry - 1);
        boolean falling = !player.onGround() && !player.isInWater() && !player.onClimbable()
                && player.getDeltaMovement().y < -GLIDE_FALL_SPEED && !QinggongClimb.engaged(player)
                && !QinggongWallRun.clientRunning() && !player.getAbilities().flying && !player.isFallFlying();
        if (jumping && falling && glideRetry == 0) {
            glideRetry = GLIDE_RETRY_TICKS;
            send(QinggongPackets.Action.GLIDE);
        }
    }

    private void waterKey(LocalPlayer player, boolean keyDown) {
        // 水上漂要按住轻功键：本机每 tick 记下，按下、松开的沿报给服务端，两端按同一个键判水面。
        QinggongWaterRun.clientKey(keyDown);
        QinggongWaterRun.clientNearWall(QinggongWall.near(player, QinggongRules.WATER_WALL_CLEARANCE));
        if (keyDown != wasKeyDown) {
            send(keyDown ? QinggongPackets.Action.KEY_DOWN : QinggongPackets.Action.KEY_UP);
        }
    }

    private static void send(QinggongPackets.Action action) {
        // 连不上（服务端没装）就不发。
        if (ClientPlayNetworking.canSend(QinggongPackets.INPUT)) {
            ClientPlayNetworking.send(new QinggongPackets.Input(action));
        }
    }

    private void tick(Minecraft client) {
        LocalPlayer player = client.player;
        if (player == null) {
            QinggongClimb.clientRelease();
            QinggongWaterRun.clientAllow(null, false /* allowed */);
            QinggongWaterRun.clientKey(false /* held */);
            QinggongWaterRun.clientNearWall(false /* near */);
            QinggongWallRun.clientStop();
            QinggongFastClimb.clientPermit(null, false /* permitted */);
            QinggongGlide.clientStop();
            wasDown = false;
            wasKeyDown = false;
            wasAirborne = false;
            return;
        }
        // 踏空、沿墙跑、贴墙攀爬依次看；按下沿都对上一 tick 比。
        airStep(client, player);
        boolean jumping = client.options.keyJump.isDown();
        boolean keyDown = client.gui.screen() == null && climbKey.isDown();
        waterKey(player, keyDown);
        wallRun(player, keyDown, jumping && !wasJumping);
        glide(player, jumping);
        wasKeyDown = keyDown;
        wasDown = climb(client, player, jumping);
        wasJumping = jumping;
    }

    private boolean climb(Minecraft client, LocalPlayer player, boolean jumping) {
        // 贴墙攀爬：有轻功效果或快速爬墙许可才行；返回这一 tick 轻功键算不算按着。
        // 都没有：按键无事发生，已有的本地贴墙也收掉。
        boolean allowed = QinggongFastClimb.permitted(player) && client.gui.screen() == null;
        boolean down = allowed && climbKey.isDown();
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
        return down;
    }
}

package dev.kizuna.meridian.qinggong;

import dev.kizuna.playeranimation.server.ClimbAnimationOverrides;
import java.util.Optional;
import dev.kizuna.meridian.qinggong.flow.Flow;
import dev.kizuna.meridian.qinggong.flow.FlowConfig;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;

/** 服务端入口：登记效果与包，接收按键，每 tick 推进贴墙。 */
public final class QinggongFabric implements ModInitializer {
    private static final String WALL_CLIMB_CLIP = "qinggong_wall_climb";

    @Override
    public void onInitialize() {
        // 效果和包在两端都要登记。
        QinggongConfig.load();
        QinggongArtConfig.load();
        FlowConfig.load();
        QinggongEffects.register();
        QinggongPackets.register();
        QinggongScrolls.register();

        // 收按键，交给 receive。
        ServerPlayNetworking.registerGlobalReceiver(QinggongPackets.INPUT,
                (payload, context) -> receive(context.player(), payload.action()));
        ServerPlayNetworking.registerGlobalReceiver(QinggongPackets.FLOW,
                (payload, context) -> Flow.server(context.player(), payload.move()));

        ServerTickEvents.END_SERVER_TICK.register(QinggongServer::tick);
        ServerTickEvents.END_SERVER_TICK.register(QinggongAirStep::tick);
        ServerTickEvents.END_SERVER_TICK.register(QinggongWaterRun::tick);
        ServerTickEvents.END_SERVER_TICK.register(QinggongWallRun::tick);
        ServerTickEvents.END_SERVER_TICK.register(QinggongFastClimb::tick);
        ServerTickEvents.END_SERVER_TICK.register(QinggongGlide::tick);
        ServerTickEvents.END_SERVER_TICK.register(QinggongArtSync::tick);
        ServerTickEvents.END_SERVER_TICK.register(Flow::tick);
        // 贴墙时 PA 播自己的攀墙剪辑，而不是梯子的 climb；旁观者都经 PA 的服务端调度看到。
        ClimbAnimationOverrides.register(player -> climbClip(player));
        // 进服时把已学的几套告诉客户端，功法谱才画得出来。
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                QinggongArtSync.joined(handler.getPlayer()));
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> Flow.joined(handler.getPlayer()));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> forget(handler.getPlayer().getUUID()));
    }

    private static Optional<String> climbClip(LivingEntity player) {
        // 快速爬墙另有一条；那条还没进动画仓时交回 PA 默认攀爬（日常动作池），不拿基础爬墙的剪辑顶。
        if (!QinggongServer.engaged(player)) {
            return Optional.empty();
        }
        if (!QinggongFastClimb.active(player)) {
            return Optional.of(WALL_CLIMB_CLIP);
        }
        return QinggongMotions.climbable(QinggongMotions.WALL_CLIMB_FAST)
                ? Optional.of(QinggongMotions.WALL_CLIMB_FAST) : Optional.empty();
    }

    private static void receive(ServerPlayer player, QinggongPackets.Action action) {
        // 收按键：每一种都交给统一入口核对，服务端不信客户端说的任何结果。
        var payer = QinggongStamina.of(player);
        switch (action) {
            case HOLD -> {
                // 没通过时通知客户端收手，免得它在本地空爬。
                if (!QinggongServer.climb(player, payer)) {
                    ServerPlayNetworking.send(player, new QinggongPackets.Ended(false));
                }
            }
            case RELEASE -> QinggongServer.hang(player);
            // 蹬不出去（体力不够、间隔太短）时保持挂墙，不通知结束。
            case KICK -> kick(player, payer);
            // 踏空：能不能踏由服务端全权核对，客户端只说「我在空中按了跳跃」。
            case AIR_STEP -> QinggongAirStep.step(player, player.level().getGameTime());
            // 飞檐走壁：起跑、松键；能不能跑由服务端核。
            case WALL_RUN -> QinggongWallRun.start(player, player.level().getGameTime());
            case WALL_RUN_END -> QinggongWallRun.stop(player);
            // 滑翔：张开、松键；能不能滑由服务端核。
            case GLIDE -> QinggongGlide.start(player);
            case GLIDE_END -> QinggongGlide.stop(player);
            // 轻功键按住与否：水上漂按住才生效。
            case KEY_DOWN -> QinggongWaterRun.holdKey(player, true /* held */);
            case KEY_UP -> QinggongWaterRun.holdKey(player, false /* held */);
        }
    }

    private static void kick(ServerPlayer player, QinggongBody payer) {
        // 沿墙跑时跳跃是从墙上蹬开；否则是基础轻功的挂墙蹬墙。
        if (QinggongWallRun.running(player)) {
            QinggongWallRun.kick(player);
            return;
        }
        QinggongServer.kick(player, payer, player.level().getGameTime());
    }

    private static void forget(java.util.UUID player) {
        // 下线时各套轻功的会话一起清。
        QinggongServer.forget(player);
        QinggongAirStep.forget(player);
        QinggongWaterRun.forget(player);
        QinggongWallRun.forget(player);
        QinggongFastClimb.forget(player);
        QinggongGlide.forget(player);
        QinggongHints.forget(player);
        QinggongArtSync.forget(player);
        Flow.forget(player);
    }
}

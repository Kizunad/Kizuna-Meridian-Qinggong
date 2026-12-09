package dev.kizuna.meridian.qinggong;

import dev.kizuna.playeranimation.server.ClimbAnimationOverrides;
import java.util.Optional;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

/** 服务端入口：登记效果与包，接收按键，每 tick 推进贴墙。 */
public final class QinggongFabric implements ModInitializer {
    private static final String WALL_CLIMB_CLIP = "qinggong_wall_climb";

    @Override
    public void onInitialize() {
        // 效果和包在两端都要登记。
        QinggongConfig.load();
        QinggongEffects.register();
        QinggongPackets.register();

        // 收按键：每一种都交给统一入口核对，服务端不信客户端说的任何结果。
        ServerPlayNetworking.registerGlobalReceiver(QinggongPackets.INPUT, (payload, context) -> {
            var player = context.player();
            var payer = QinggongStamina.of(player);
            switch (payload.action()) {
                case HOLD -> {
                    // 没通过时通知客户端收手，免得它在本地空爬。
                    if (!QinggongServer.climb(player, payer)) {
                        ServerPlayNetworking.send(player, new QinggongPackets.Ended(false));
                    }
                }
                case RELEASE -> QinggongServer.hang(player);
                // 蹬不出去（体力不够、间隔太短）时保持挂墙，不通知结束。
                case KICK -> QinggongServer.kick(player, payer, player.level().getGameTime());
            }
        });

        ServerTickEvents.END_SERVER_TICK.register(QinggongServer::tick);
        // 贴墙时 PA 播自己的攀墙剪辑，而不是梯子的 climb；所有旁观者都经 PA 的服务端调度看到。
        ClimbAnimationOverrides.register(player -> {
            if (QinggongServer.engaged(player)) {
                return Optional.of(WALL_CLIMB_CLIP);
            }
            return Optional.empty();
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> QinggongServer.forget(handler.getPlayer().getUUID()));
    }
}

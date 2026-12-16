package dev.kizuna.meridian.qinggong;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** 真炁轻功「真元或体力不够」的提示，限频，不刷屏。 */
final class QinggongHints {
    private static final Map<UUID, Long> LAST = new HashMap<>();

    private QinggongHints() {
        // 只有静态入口。
    }

    static void tired(ServerPlayer player) {
        long now = player.level().getGameTime();
        Long last = LAST.get(player.getUUID());
        if (last != null && now - last < QinggongRules.TIRED_HINT_TICKS) {
            return;
        }
        LAST.put(player.getUUID(), now);
        player.sendOverlayMessage(Component.translatable("message.meridian_qinggong.art_tired"));
    }

    static void forget(UUID player) {
        LAST.remove(player);
    }
}

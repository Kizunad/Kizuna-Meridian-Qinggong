package dev.kizuna.meridian.qinggong;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 把已学的几套发给本人客户端，功法谱靠它画。进服那一刻身体可能还没接上，就等身体读得到了再发，等太久就发空集合。
 */
final class QinggongArtSync {
    /** 进服后最多等多久（tick）身体接上。 */
    private static final int BODY_WAIT_TICKS = 200;
    private static final Map<UUID, Integer> PENDING = new HashMap<>();

    private QinggongArtSync() {
        // 只有静态入口。
    }

    /** 进服：排进待发，下一 tick 起读到身体就发。 */
    static void joined(ServerPlayer player) {
        PENDING.put(player.getUUID(), 0);
    }

    /** 每 tick：待发的人身体读得到了就发；等超时的发空集合，免得客户端一直空着不知道。 */
    static void tick(MinecraftServer server) {
        Iterator<Map.Entry<UUID, Integer>> pending = PENDING.entrySet().iterator();
        while (pending.hasNext()) {
            Map.Entry<UUID, Integer> entry = pending.next();
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            if (player == null) {
                pending.remove();
            } else if (QinggongStamina.read(player).isPresent() || entry.getValue() >= BODY_WAIT_TICKS) {
                pending.remove();
                send(player, QinggongArts.learned(player), "");
            } else {
                entry.setValue(entry.getValue() + 1);
            }
        }
    }

    /** 发一份已学集合；fresh 是这一次刚学会的那套的短 ID，只是同步时为空串。 */
    static void send(ServerPlayer player, Set<QinggongArt> arts, String fresh) {
        // 客户端没装本模组（或测试假人没有连接）时不发。
        if (!ServerPlayNetworking.canSend(player, QinggongPackets.KNOWN)) {
            return;
        }
        List<String> ids = arts.stream().map(QinggongArt::id).toList();
        ServerPlayNetworking.send(player, new QinggongPackets.Known(ids, fresh));
    }

    /** 下线清掉。 */
    static void forget(UUID player) {
        PENDING.remove(player);
    }
}

package dev.kizuna.meridian.qinggong;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;

/**
 * 一套真炁轻功的卷轴：右键读，读的人学会这一套。卷轴不消耗，可以转给别人读。
 * 境界不够也能先学，到真炁境才使得出来（功法谱里会标出来）。
 */
public final class QinggongScrollItem extends Item {
    private final QinggongArt art;

    QinggongScrollItem(QinggongArt art, ResourceKey<Item> key) {
        // 一张一叠，和功法卷一样。
        super(new Item.Properties().setId(key).stacksTo(1));
        this.art = art;
    }

    /** 这张卷轴教哪一套。 */
    public QinggongArt art() {
        return art;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        // 学不学由服务端定；客户端只播手上的动作。
        if (!level.isClientSide() && player instanceof ServerPlayer reader) {
            reader.sendOverlayMessage(read(reader, art));
        }
        return InteractionResult.SUCCESS;
    }

    /** 服务端读一次卷轴：已会、学会、身体没就绪、身体同时被改四种结果，返回给读者看的那句话。 */
    public static Component read(ServerPlayer reader, QinggongArt art) {
        // 先看会没会，免得重复写身体。
        Component name = Component.translatable(nameKey(art));
        if (QinggongArts.learned(reader).contains(art)) {
            return Component.translatable("message.meridian_qinggong.scroll_known", name);
        }
        return switch (QinggongArts.learnOutcome(reader, art)) {
            case LEARNED -> Component.translatable("message.meridian_qinggong.scroll_learned", name);
            case BODY_NOT_READY -> Component.translatable("message.meridian_qinggong.scroll_failed_not_ready", name);
            case BODY_CHANGED -> Component.translatable("message.meridian_qinggong.scroll_failed_changed", name);
        };
    }

    /** 这一套的名字的语言键，卷轴、图鉴和提示共用。 */
    public static String nameKey(QinggongArt art) {
        return "art.meridian_qinggong." + art.id();
    }
}

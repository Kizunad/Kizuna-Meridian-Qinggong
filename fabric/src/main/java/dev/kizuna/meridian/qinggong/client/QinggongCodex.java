package dev.kizuna.meridian.qinggong.client;

import dev.kizuna.meridian.protocol.pb.BodyMessages;
import dev.kizuna.meridian.qinggong.QinggongArt;
import dev.kizuna.meridian.qinggong.QinggongEffects;
import dev.kizuna.meridian.qinggong.QinggongPackets;
import dev.kizuna.meridian.qinggong.QinggongScrollItem;
import dev.kizuna.meridian.qinggong.QinggongScrolls;
import dev.kizuna.meridian.ui.client.CodexEntries;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** 功法谱里的「真炁轻功」一书五卷：已学的几套由服务端发来，学会那一刻弹小卡。 */
public final class QinggongCodex {
    /** 书的身份；条目身份是「命名空间:套的短 ID」。 */
    public static final String BOOK_ID = QinggongEffects.NAMESPACE + ":arts";
    private static final Set<QinggongArt> KNOWN = EnumSet.noneOf(QinggongArt.class);

    private QinggongCodex() {
        // 只有静态入口。
    }

    /** 客户端初始化时登记书、收已学集合、下线清空。 */
    static void register() {
        // 书要赶在第一次翻开功法谱之前登记，客户端初始化正合适。
        List<CodexEntries.Entry> entries = new ArrayList<>();
        for (QinggongArt art : QinggongArt.values()) {
            entries.add(entry(art));
        }
        CodexEntries.register(new CodexEntries.Book(BOOK_ID,
                Component.translatable("codex.book.meridian_qinggong.arts"), entries));
        ClientPlayNetworking.registerGlobalReceiver(QinggongPackets.KNOWN,
                (payload, context) -> received(payload));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            // 换世界、换服务器前清掉，免得带着上一处的已学。
            KNOWN.clear();
            CodexEntries.changed();
        });
    }

    /** 本机玩家是否已学这一套（服务端最近一次发来的）。 */
    public static boolean known(QinggongArt art) {
        return KNOWN.contains(art);
    }

    /** 某套在功法谱里的条目身份。 */
    public static String entryId(QinggongArt art) {
        return QinggongEffects.NAMESPACE + ":" + art.id();
    }

    private static CodexEntries.Entry entry(QinggongArt art) {
        // 名字和卷轴同一个键；说明、来源各一句，在语言文件里。
        String prefix = "codex.meridian_qinggong." + art.id();
        return new CodexEntries.Entry(entryId(art), Component.translatable(QinggongScrollItem.nameKey(art)),
                QinggongScrolls.id(art), BodyMessages.Realm.TRUE_QI.getNumber(), () -> KNOWN.contains(art),
                Component.translatable(prefix + ".description"), Component.translatable(prefix + ".source"));
    }

    private static void received(QinggongPackets.Known payload) {
        // 整份替换；带着刚学会的那套就弹小卡，否则只让开着的功法谱重画。
        KNOWN.clear();
        for (String id : payload.arts()) {
            QinggongArt.byId(id).ifPresent(KNOWN::add);
        }
        if (payload.fresh().isEmpty()) {
            CodexEntries.changed();
        } else {
            QinggongArt.byId(payload.fresh()).ifPresent(art -> CodexEntries.learned(entryId(art)));
        }
    }
}

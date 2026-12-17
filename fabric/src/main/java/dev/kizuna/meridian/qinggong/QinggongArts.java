package dev.kizuna.meridian.qinggong;

import com.google.protobuf.Any;
import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.ListValue;
import com.google.protobuf.Value;
import dev.kizuna.meridian.core.Realm;
import dev.kizuna.meridian.protocol.BodyProtobuf;
import dev.kizuna.meridian.protocol.pb.ActivityMessages.BodyActivity;
import dev.kizuna.meridian.protocol.pb.BodyMessages;
import net.minecraft.server.level.ServerPlayer;

import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

/**
 * 谁学会了哪几套真炁轻功：记在身体的附属进度里（随身体存档），和境界一起决定能不能用。
 * 只在服务端读写；客户端靠服务端发来的许可。
 */
public final class QinggongArts {
    /** 身体附属进度里的键。 */
    public static final String PROGRESS_ID = QinggongEffects.NAMESPACE + ":arts";

    private QinggongArts() {
        // 只有静态入口，状态都在身体里。
    }

    /** 已学的几套；读不到身体或进度坏了就当一套没学。 */
    public static Set<QinggongArt> learned(ServerPlayer player) {
        return QinggongStamina.read(player).map(QinggongArts::learned)
                .orElseGet(() -> EnumSet.noneOf(QinggongArt.class));
    }

    static Set<QinggongArt> learned(BodyMessages.BodySnapshot body) {
        // 进度是一串短 ID；不认识的（以后删掉的套）跳过。
        Set<QinggongArt> arts = EnumSet.noneOf(QinggongArt.class);
        Any payload = body.getAddonProgressMap().get(PROGRESS_ID);
        if (payload == null || !payload.is(ListValue.class)) {
            return arts;
        }
        try {
            for (Value value : payload.unpack(ListValue.class).getValuesList()) {
                QinggongArt.byId(value.getStringValue()).ifPresent(arts::add);
            }
        } catch (InvalidProtocolBufferException broken) {
            return EnumSet.noneOf(QinggongArt.class);
        }
        return arts;
    }

    /** 这一刻能不能用这一套：学会了，且境界到了真炁。 */
    public static boolean usable(ServerPlayer player, QinggongArt art) {
        // 读一次身体，两件事一起看。
        return QinggongStamina.read(player).map(body -> usable(body, art)).orElse(false);
    }

    static boolean usable(BodyMessages.BodySnapshot body, QinggongArt art) {
        Realm realm = BodyProtobuf.fromMessage(body).realm();
        return realm.ordinal() >= Realm.TRUE_QI.ordinal() && learned(body).contains(art);
    }

    /** 学一套的结果：学会（含本来就会）、身体还没就绪、身体同时被别处改了。 */
    public enum LearnOutcome {
        LEARNED,
        BODY_NOT_READY,
        BODY_CHANGED
    }

    /** 学会一套，写进身体，并告诉本人客户端；已经会了算成功。没学成返回假，原因见 {@link #learnOutcome}。 */
    public static boolean learn(ServerPlayer player, QinggongArt art) {
        // 只关心成没成的调用方走这里。
        return learnOutcome(player, art) == LearnOutcome.LEARNED;
    }

    /** 学会一套并说明结果：读不到身体、提交时修订号对不上，各自分开报，好给读者不同的提示。 */
    public static LearnOutcome learnOutcome(ServerPlayer player, QinggongArt art) {
        // 在原有已学集合上加一项，整份替换这一条进度。
        Optional<BodyMessages.BodySnapshot> body = QinggongStamina.read(player);
        if (body.isEmpty()) {
            return LearnOutcome.BODY_NOT_READY;
        }
        Set<QinggongArt> arts = learned(body.get());
        if (!arts.add(art)) {
            return LearnOutcome.LEARNED;
        }
        ListValue.Builder list = ListValue.newBuilder();
        for (QinggongArt known : arts) {
            list.addValues(Value.newBuilder().setStringValue(known.id()));
        }
        BodyActivity activity = BodyActivity.newBuilder().putProgress(PROGRESS_ID, Any.pack(list.build())).build();
        if (!QinggongStamina.commit(player, body.get(), activity)) {
            return LearnOutcome.BODY_CHANGED;
        }
        QinggongArtSync.send(player, arts, art.id());
        return LearnOutcome.LEARNED;
    }
}

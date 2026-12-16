package dev.kizuna.meridian.qinggong;

import dev.kizuna.meridian.core.MeridianOpening;
import dev.kizuna.meridian.core.Qi;
import dev.kizuna.meridian.core.QiAccounting;
import dev.kizuna.meridian.core.QiInventory;
import dev.kizuna.meridian.protocol.BodyProtobuf;
import dev.kizuna.meridian.protocol.pb.ActivityMessages.BodyActivity;
import dev.kizuna.meridian.protocol.pb.ActivityMessages.QiAccountChange;
import dev.kizuna.meridian.protocol.pb.BodyMessages;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 真炁轻功耗的真元：只从已开经脉的内腔里扣，按各脉余额比例分摊，每条脉里再按各属性比例分摊；
 * 扣下的作为活动释放回环境。不够就一分不扣（做不出来），不伤身。
 */
public final class QinggongQi {
    /** 浮点尾差；比这小的缺口按付清算。 */
    private static final double TOLERANCE = 1e-9;

    private QinggongQi() {
        // 只做结算，账在身体里。
    }

    /** 自身已开经脉里的真元总量；读不到身体为空。 */
    public static Optional<Double> balance(ServerPlayer player) {
        return QinggongStamina.read(player).map(body -> total(openedLumens(body)));
    }

    /** 付一笔真元：余额够才扣，整笔原子提交。 */
    public static QinggongStamina.Payment pay(ServerPlayer player, double amount) {
        // 零费用直接算付清，配置里可以把某套设成不耗元。
        if (amount <= TOLERANCE) {
            return QinggongStamina.Payment.PAID;
        }
        Optional<BodyMessages.BodySnapshot> body = QinggongStamina.read(player);
        if (body.isEmpty()) {
            return QinggongStamina.Payment.NO_BODY;
        }
        Map<String, QiInventory> lumens = openedLumens(body.get());
        if (total(lumens) + TOLERANCE < amount) {
            return QinggongStamina.Payment.TIRED;
        }
        BodyActivity activity = activity(lumens, debits(lumens, amount));
        if (!QinggongStamina.commit(player, body.get(), activity)) {
            return QinggongStamina.Payment.NO_BODY;
        }
        return QinggongStamina.Payment.PAID;
    }

    private static Map<String, QiInventory> openedLumens(BodyMessages.BodySnapshot body) {
        // 按经脉 ID 排序，同一份身体每次算出的分摊顺序相同。
        var lumens = new LinkedHashMap<String, QiInventory>();
        BodyProtobuf.fromMessage(body).meridianStates().stream()
                .filter(state -> state.opening().stage() == MeridianOpening.Stage.OPENED)
                .sorted(Comparator.comparing(state -> state.id().value()))
                .forEach(state -> lumens.put(state.id().value(), state.lumenQi()));
        return lumens;
    }

    private static double total(Map<String, QiInventory> lumens) {
        return lumens.values().stream().mapToDouble(QiInventory::totalQi).sum();
    }

    private static Map<String, QiInventory> debits(Map<String, QiInventory> lumens, double amount) {
        // 每条脉扣它在总余额里所占的比例，太小扣不动的零头留在脉里。
        double total = total(lumens);
        var debits = new LinkedHashMap<String, QiInventory>();
        for (Map.Entry<String, QiInventory> lumen : lumens.entrySet()) {
            QiInventory debit = proportional(lumen.getValue(), amount * lumen.getValue().totalQi() / total);
            if (!debit.entries().isEmpty()) {
                debits.put(lumen.getKey(), debit);
            }
        }
        return debits;
    }

    private static QiInventory proportional(QiInventory stock, double wanted) {
        // 按各属性所占比例取，不先把某一种取空；低于最小可流转量的那份不取。
        double stockQi = stock.totalQi();
        if (wanted <= 0 || stockQi <= 0) {
            return QiInventory.empty();
        }
        double fraction = Math.min(1, wanted / stockQi);
        var shares = new ArrayList<Qi>();
        for (Qi entry : stock.entries()) {
            double share = entry.amount() * fraction;
            if (share < QiAccounting.MIN_TRANSFER_QI || entry.amount() - share == entry.amount()) {
                continue;
            }
            shares.add(entry.withAmount(share));
        }
        return new QiInventory(shares);
    }

    private static BodyActivity activity(Map<String, QiInventory> lumens, Map<String, QiInventory> debits) {
        // 每条脉按原值做预期、扣后做替换，扣下的合起来作为释放，身体减少的量和释放的量对得上。
        var changes = new ArrayList<QiAccountChange>();
        for (Map.Entry<String, QiInventory> debit : debits.entrySet()) {
            QiInventory previous = lumens.get(debit.getKey());
            changes.add(QiAccountChange.newBuilder()
                    .setLumenId(debit.getKey())
                    .setExpected(BodyProtobuf.toInventory(previous))
                    .setReplacement(BodyProtobuf.toInventory(QiAccounting.debit(previous, debit.getValue())))
                    .build());
        }
        return BodyActivity.newBuilder()
                .addAllAccounts(changes)
                .setReleasedQi(BodyProtobuf.toInventory(QiInventory.combine(List.copyOf(debits.values()))))
                .build();
    }
}

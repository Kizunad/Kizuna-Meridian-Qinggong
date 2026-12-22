package dev.kizuna.meridian.qinggong;

import dev.kizuna.meridian.core.Anatomy;
import dev.kizuna.meridian.core.BodySnapshot;
import dev.kizuna.meridian.core.TissueCapabilities;
import dev.kizuna.meridian.human.server.HumanStamina;
import dev.kizuna.meridian.protocol.ActivityHostProtobuf;
import dev.kizuna.meridian.protocol.BodyProtobuf;
import dev.kizuna.meridian.protocol.HealthHostProtobuf;
import dev.kizuna.meridian.protocol.MeridianProtocol;
import dev.kizuna.meridian.protocol.pb.ActivityHostMessages.ActivityHostRequest;
import dev.kizuna.meridian.protocol.pb.ActivityMessages.BodyActivity;
import dev.kizuna.meridian.protocol.pb.BodyMessages;
import dev.kizuna.meridian.protocol.pb.HealthHostMessages.HealthHostResponse;
import dev.kizuna.meridian.protocol.pb.MeridianMessages.BodyCommand;
import dev.kizuna.meridian.protocol.pb.MeridianMessages.RequestEnvelope;
import dev.kizuna.meridian.qinggong.flow.FlowConfig;
import dev.kizuna.meridian.qinggong.flow.FlowFitness;
import dev.kizuna.meridian.server.BodyActivityHost;
import dev.kizuna.meridian.server.BodyHealthHost;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 轻功只耗体力，体力来自玩家身体的运动肌耐力：经 Framework 的健康宿主读身体，
 * 再经活动宿主提交肌肉疲劳，和守式持守费同一条可信路径，不另记账。
 */
public final class QinggongStamina {
    /** 活动宿主登记的调用方身份，写进身体的活动回执。 */
    private static final String CALLER = "meridian_qinggong:work";

    /** 一次付费的结果。 */
    public enum Payment {
        /** 付清。 */
        PAID,
        /** 体力不够，没有扣。 */
        TIRED,
        /** 身体还没建好或宿主暂不可用，这一刻做不了。 */
        NO_BODY
    }

    private QinggongStamina() {
        // 只有静态入口。
    }

    /** 玩家的轻功身体：体力与素质都读玩家权威身体。 */
    public static QinggongBody of(ServerPlayer player) {
        return new QinggongBody() {
            @Override
            public Payment pay(double capacityRatio) {
                return QinggongStamina.pay(player, capacityRatio);
            }

            @Override
            public QinggongFitness fitness() {
                return QinggongStamina.fitness(player);
            }
        };
    }

    /**
     * 腿臂肌肉此刻相对基准的比值，夹进配置的上下限。腿的爆发管爬速和蹬墙水平、腿的力量管蹬墙竖直，
     * 臂的耐力管挂墙时长；读 TissueCapabilities.available，所以训练成长、疲劳、伤势都已计入。
     * 读不到身体或没有对应肌肉时按 1 倍。
     */
    public static QinggongFitness fitness(ServerPlayer player) {
        // 读身体；读不到就不加不减。
        Optional<BodyMessages.BodySnapshot> message = read(player);
        if (message.isEmpty()) {
            return QinggongFitness.NEUTRAL;
        }
        BodySnapshot body = BodyProtobuf.fromMessage(message.get());
        QinggongConfig config = QinggongConfig.get();

        // 按标签挑出腿肌和臂肌，各累加基准与当前的力量、爆发、耐力。
        double legBurstBase = 0;
        double legBurst = 0;
        double legStrengthBase = 0;
        double legStrength = 0;
        double armEnduranceBase = 0;
        double armEndurance = 0;
        for (Anatomy.TissueDefinition tissue : body.structure().tissues()) {
            boolean leg = tissue.tags().stream().anyMatch(tag -> tag.value().equals(config.legTag()));
            boolean arm = tissue.tags().stream().anyMatch(tag -> tag.value().equals(config.armTag()));
            if (!leg && !arm) {
                continue;
            }
            Anatomy.TissueCapacity available = TissueCapabilities.available(body, tissue.id());
            if (leg) {
                legBurstBase += tissue.capacity().burstWatts();
                legBurst += available.burstWatts();
                legStrengthBase += tissue.capacity().strengthNewtons();
                legStrength += available.strengthNewtons();
            }
            if (arm) {
                armEnduranceBase += tissue.capacity().enduranceJoules();
                armEndurance += available.enduranceJoules();
            }
        }
        double burst = ratio(legBurst, legBurstBase, config);
        return new QinggongFitness(burst, ratio(armEndurance, armEnduranceBase, config), burst,
                ratio(legStrength, legStrengthBase, config));
    }

    /**
     * 腿肌此刻相对基准的爆发、力量、耐力比值（夹进配置上下限），给真炁轻功用；读不到身体按 1 倍。
     * 和 {@link #fitness} 同一套读法，只是三项都给。
     */
    public static QinggongLegs legs(ServerPlayer player) {
        Optional<BodyMessages.BodySnapshot> message = read(player);
        if (message.isEmpty()) {
            return QinggongLegs.NEUTRAL;
        }
        BodySnapshot body = BodyProtobuf.fromMessage(message.get());
        QinggongConfig config = QinggongConfig.get();
        double[] base = new double[3];
        double[] now = new double[3];
        for (Anatomy.TissueDefinition tissue : body.structure().tissues()) {
            // 只取腿肌：爆发、力量、耐力三项各自累加基准与当前。
            if (tissue.tags().stream().noneMatch(tag -> tag.value().equals(config.legTag()))) {
                continue;
            }
            Anatomy.TissueCapacity available = TissueCapabilities.available(body, tissue.id());
            base[0] += tissue.capacity().burstWatts();
            now[0] += available.burstWatts();
            base[1] += tissue.capacity().strengthNewtons();
            now[1] += available.strengthNewtons();
            base[2] += tissue.capacity().enduranceJoules();
            now[2] += available.enduranceJoules();
        }
        return new QinggongLegs(ratio(now[0], base[0], config), ratio(now[1], base[1], config),
                ratio(now[2], base[2], config));
    }

    /**
     * 凡人的连贯移动要的身体：腿的力量、爆发和耐力，臂的力量，加上伤势、负重、体力够不够。读不到身体就什么也做不出。
     */
    public static FlowFitness flow(ServerPlayer player, FlowConfig flow, double burden) {
        Optional<BodyMessages.BodySnapshot> message = read(player);
        if (message.isEmpty()) {
            return FlowFitness.NONE;
        }
        BodySnapshot body = BodyProtobuf.fromMessage(message.get());
        QinggongConfig config = QinggongConfig.get();
        double[] base = new double[4];
        double[] now = new double[4];
        for (Anatomy.TissueDefinition tissue : body.structure().tissues()) {
            boolean leg = tissue.tags().stream().anyMatch(tag -> tag.value().equals(config.legTag()));
            boolean arm = tissue.tags().stream().anyMatch(tag -> tag.value().equals(config.armTag()));
            if (!leg && !arm) {
                continue;
            }
            Anatomy.TissueCapacity available = TissueCapabilities.available(body, tissue.id());
            if (leg) {
                base[0] += tissue.capacity().burstWatts();
                now[0] += available.burstWatts();
                base[1] += tissue.capacity().enduranceJoules();
                now[1] += available.enduranceJoules();
                base[3] += tissue.capacity().strengthNewtons();
                now[3] += available.strengthNewtons();
            }
            if (arm) {
                base[2] += tissue.capacity().strengthNewtons();
                now[2] += available.strengthNewtons();
            }
        }
        return FlowFitness.of(flow, raw(now[3], base[3]), raw(now[0], base[0]), raw(now[1], base[1]),
                raw(now[2], base[2]), QinggongBurden.blocked(burden), HumanStamina.from(body).remainingRatio(), burden);
    }

    private static double raw(double available, double base) {
        return base <= 0 ? 1 : available / base;
    }

    private static double ratio(double available, double base, QinggongConfig config) {
        // 没有这类肌肉（基准为零）按 1 倍；有就取比值并夹进上下限。
        if (base <= 0) {
            return 1;
        }
        return config.clamp(available / base);
    }

    /** 当前可用体力占总量的比例；身体读不到时为空。 */
    public static Optional<Double> remainingRatio(ServerPlayer player) {
        // 读不到身体就当没有体力可用，由调用方决定怎么处理。
        return read(player).map(body -> HumanStamina.from(BodyProtobuf.fromMessage(body)).remainingRatio());
    }

    /** 当前可用体力（焦耳）；供测试和调用方核对。 */
    public static Optional<Double> availableJoules(ServerPlayer player) {
        return read(player).map(body -> HumanStamina.from(BodyProtobuf.fromMessage(body)).availableJoules());
    }

    /** 按体力总量的比例付一笔；不够就一分不扣。 */
    public static Payment pay(ServerPlayer player, double capacityRatio) {
        // 读身体并换算：费用 = 体力总量 × 比例。
        Optional<BodyMessages.BodySnapshot> message = read(player);
        if (message.isEmpty()) {
            return Payment.NO_BODY;
        }
        BodySnapshot body = BodyProtobuf.fromMessage(message.get());
        HumanStamina stamina = HumanStamina.from(body);
        double joules = stamina.capacityJoules() * capacityRatio;

        // 体力不够就做不出来：不扣、不伤身。
        if (stamina.availableJoules() < joules) {
            return Payment.TIRED;
        }

        // 同一笔活动里提交各块肌肉的疲劳增量，带读到的修订号，身体中途被改就失败。
        BodyActivity activity = BodyActivity.newBuilder().addAllTissueFatigue(stamina.cost(joules)).build();
        if (!commit(player, message.get(), activity)) {
            return Payment.NO_BODY;
        }
        return Payment.PAID;
    }

    static Optional<BodyMessages.BodySnapshot> read(ServerPlayer player) {
        // 身体宿主是必装的；读不到只会是身体尚未建好或已暂停。
        // 走宿主的进程内查询：同样结清到当前世界时钟、同一份身体，不再自己编字节、整份校验、再解回来。
        String subject = player.getStringUUID();
        for (BodyHealthHost host : healthHosts()) {
            try {
                Optional<BodyMessages.BodySnapshot> body = host.inspect(subject);
                if (body.isPresent()) {
                    return body;
                }
            } catch (BodyHealthHost.Rejected refused) {
                // 和原来收到 failure 回复一样：这个宿主这一刻不给，问下一个。
            }
        }
        return Optional.empty();
    }

    static boolean commit(ServerPlayer player, BodyMessages.BodySnapshot body, BodyActivity activity) {
        // 调用身份和身体修订号一起交给活动宿主。
        BodyCommand command = BodyCommand.newBuilder()
                .setBodyId(body.getId())
                .setExpectedRevision(body.getRevision())
                .setExecuteActivity(activity)
                .build();
        RequestEnvelope envelope = RequestEnvelope.newBuilder()
                .setProtocolVersion(MeridianProtocol.VERSION)
                .setRequestId(UUID.randomUUID().toString())
                .setBodyCommand(command)
                .build();
        byte[] payload = ActivityHostProtobuf.encodeRequest(ActivityHostRequest.newBuilder()
                .setProtocolVersion(MeridianProtocol.VERSION)
                .setRequestId(envelope.getRequestId())
                .setSubjectId(player.getStringUUID())
                .setActivity(envelope)
                .build());
        for (BodyActivityHost host : activityHosts()) {
            HealthHostResponse response = HealthHostProtobuf.decodeResponse(host.exchange(CALLER, payload));
            if (!response.getRequestId().equals(envelope.getRequestId())) {
                throw new IllegalStateException("身体宿主响应身份不匹配");
            }
            if (response.hasFailure()) {
                return false;
            }
            if (response.hasBody()) {
                return true;
            }
        }
        throw new IllegalStateException("已绑定身体没有对应的活动宿主");
    }

    private static List<BodyHealthHost> healthHosts() {
        List<BodyHealthHost> hosts = FabricLoader.getInstance()
                .getEntrypoints("meridian_health_host", BodyHealthHost.class);
        if (hosts.isEmpty()) {
            throw new IllegalStateException("轻功缺少必需的健康宿主");
        }
        return hosts;
    }

    private static List<BodyActivityHost> activityHosts() {
        List<BodyActivityHost> hosts = FabricLoader.getInstance()
                .getEntrypoints("meridian_activity_host", BodyActivityHost.class);
        if (hosts.isEmpty()) {
            throw new IllegalStateException("轻功缺少必需的活动宿主");
        }
        return hosts;
    }
}

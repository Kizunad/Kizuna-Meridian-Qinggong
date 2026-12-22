package dev.kizuna.meridian.qinggong;

import dev.kizuna.meridian.qinggong.flow.Flow;
import dev.kizuna.meridian.qinggong.flow.FlowFitness;
import io.netty.buffer.ByteBuf;
import java.util.List;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** 轻功的包：客户端报按键；服务端通知结束、各套许可和已学的几套。服务端只信「按了什么」，能不能做由它自己核对。 */
public final class QinggongPackets {
    public static final CustomPacketPayload.Type<Input> INPUT = new CustomPacketPayload.Type<>(
            Identifier.fromNamespaceAndPath(QinggongEffects.NAMESPACE, "input"));
    public static final CustomPacketPayload.Type<Scale> SCALE = new CustomPacketPayload.Type<>(
            Identifier.fromNamespaceAndPath(QinggongEffects.NAMESPACE, "scale"));
    public static final CustomPacketPayload.Type<WaterRun> WATER_RUN = new CustomPacketPayload.Type<>(
            Identifier.fromNamespaceAndPath(QinggongEffects.NAMESPACE, "water_run"));
    public static final CustomPacketPayload.Type<WallRun> WALL_RUN = new CustomPacketPayload.Type<>(
            Identifier.fromNamespaceAndPath(QinggongEffects.NAMESPACE, "wall_run"));
    public static final CustomPacketPayload.Type<FastClimb> FAST_CLIMB = new CustomPacketPayload.Type<>(
            Identifier.fromNamespaceAndPath(QinggongEffects.NAMESPACE, "fast_climb"));
    public static final CustomPacketPayload.Type<Glide> GLIDE = new CustomPacketPayload.Type<>(
            Identifier.fromNamespaceAndPath(QinggongEffects.NAMESPACE, "glide"));
    public static final CustomPacketPayload.Type<Known> KNOWN = new CustomPacketPayload.Type<>(
            Identifier.fromNamespaceAndPath(QinggongEffects.NAMESPACE, "known"));
    public static final CustomPacketPayload.Type<Ended> ENDED = new CustomPacketPayload.Type<>(
            Identifier.fromNamespaceAndPath(QinggongEffects.NAMESPACE, "ended"));
    public static final CustomPacketPayload.Type<FlowMove> FLOW = new CustomPacketPayload.Type<>(
            Identifier.fromNamespaceAndPath(QinggongEffects.NAMESPACE, "flow"));
    public static final CustomPacketPayload.Type<FlowSetup> FLOW_SETUP = new CustomPacketPayload.Type<>(
            Identifier.fromNamespaceAndPath(QinggongEffects.NAMESPACE, "flow_setup"));
    public static final CustomPacketPayload.Type<FlowBody> FLOW_FITNESS = new CustomPacketPayload.Type<>(
            Identifier.fromNamespaceAndPath(QinggongEffects.NAMESPACE, "flow_fitness"));
    public static final CustomPacketPayload.Type<FlowRefused> FLOW_REFUSED = new CustomPacketPayload.Type<>(
            Identifier.fromNamespaceAndPath(QinggongEffects.NAMESPACE, "flow_refused"));

    private QinggongPackets() {
        // 只有登记。
    }

    /** 公共初始化里登记，两端才都能编解码。 */
    public static void register() {
        PayloadTypeRegistry.serverboundPlay().register(INPUT, Input.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(FLOW, FlowMove.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(ENDED, Ended.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(SCALE, Scale.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(WATER_RUN, WaterRun.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(WALL_RUN, WallRun.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(FAST_CLIMB, FastClimb.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(GLIDE, Glide.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(KNOWN, Known.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(FLOW_SETUP, FlowSetup.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(FLOW_FITNESS, FlowBody.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(FLOW_REFUSED, FlowRefused.CODEC);
    }

    /** 客户端按键动作。 */
    public enum Action {
        /** 按下轻功键：贴墙开始爬。 */
        HOLD,
        /** 松开轻功键：停住挂墙。 */
        RELEASE,
        /** 贴墙时按跳跃：蹬墙。 */
        KICK,
        /** 悬空时按跳跃：踏空二段跳（学会了才发）。新动作只往后加，序号随包传。 */
        AIR_STEP,
        /** 腾空、墙在身侧时按下轻功键：飞檐走壁（学会了服务端才准）。 */
        WALL_RUN,
        /** 沿墙跑时松开轻功键。 */
        WALL_RUN_END,
        /** 下落中按住跳跃：张身滑翔（学会了服务端才准）。 */
        GLIDE,
        /** 滑翔中松开跳跃。 */
        GLIDE_END,
        /** 按下轻功键（不论在哪）：水上漂要按住它才踩得住水面。 */
        KEY_DOWN,
        /** 松开轻功键，或开了界面。 */
        KEY_UP
    }

    private static final StreamCodec<ByteBuf, Flow.Move> MOVE = ByteBufCodecs.idMapper(
            ordinal -> Flow.Move.values()[ordinal], Flow.Move::ordinal);

    /** 服务端的连贯移动配置原文，进服时发一次。 */
    public record FlowSetup(String config) implements CustomPacketPayload {
        static final StreamCodec<ByteBuf, FlowSetup> CODEC =
                ByteBufCodecs.STRING_UTF8.map(FlowSetup::new, FlowSetup::config);

        @Override
        public Type<FlowSetup> type() {
            return FLOW_SETUP;
        }
    }

    /** 本人此刻的身体能把连贯移动做成什么样；变了才发。 */
    public record FlowBody(FlowFitness fitness) implements CustomPacketPayload {
        static final StreamCodec<ByteBuf, FlowBody> CODEC = StreamCodec.composite(
                ByteBufCodecs.DOUBLE, FlowFitness::legStrength, ByteBufCodecs.DOUBLE, FlowFitness::legBurst,
                ByteBufCodecs.DOUBLE, FlowFitness::legEndurance, ByteBufCodecs.DOUBLE, FlowFitness::armStrength,
                ByteBufCodecs.BOOL, FlowFitness::slide, ByteBufCodecs.BOOL, FlowFitness::slideJump,
                ByteBufCodecs.BOOL, FlowFitness::wallUp, ByteBufCodecs.BOOL, FlowFitness::ledge,
                ByteBufCodecs.BOOL, FlowFitness::roll, FlowFitness::new).map(FlowBody::new, FlowBody::fitness);

        @Override
        public Type<FlowBody> type() {
            return FLOW_FITNESS;
        }
    }

    /** 服务端不认客户端报的这一段。 */
    public record FlowRefused(Flow.Move move) implements CustomPacketPayload {
        static final StreamCodec<ByteBuf, FlowRefused> CODEC = MOVE.map(FlowRefused::new, FlowRefused::move);

        @Override
        public Type<FlowRefused> type() {
            return FLOW_REFUSED;
        }
    }

    /** 客户端报连贯移动换到哪一段。 */
    public record FlowMove(Flow.Move move) implements CustomPacketPayload {
        static final StreamCodec<ByteBuf, FlowMove> CODEC = MOVE.map(FlowMove::new, FlowMove::move);

        @Override
        public Type<FlowMove> type() {
            return FLOW;
        }
    }

    public record Input(Action action) implements CustomPacketPayload {
        static final StreamCodec<ByteBuf, Input> CODEC = ByteBufCodecs.idMapper(
                ordinal -> Action.values()[ordinal], Action::ordinal).map(Input::new, Input::action);

        @Override
        public Type<Input> type() {
            return INPUT;
        }
    }

    /** 服务端结束了这次贴墙；tired 为真时客户端提示体力不够。 */
    public record Ended(boolean tired) implements CustomPacketPayload {
        static final StreamCodec<ByteBuf, Ended> CODEC = ByteBufCodecs.BOOL.map(Ended::new, Ended::tired);

        @Override
        public Type<Ended> type() {
            return ENDED;
        }
    }

    /** 服务端告知本人此刻的爬速倍数（身体素质），客户端用它走本机攀爬。 */
    public record Scale(double climb) implements CustomPacketPayload {
        static final StreamCodec<ByteBuf, Scale> CODEC = ByteBufCodecs.DOUBLE.map(Scale::new, Scale::climb);

        @Override
        public Type<Scale> type() {
            return SCALE;
        }
    }

    /** 服务端告知本人沿墙跑开始（带沿墙速度、下沉上限、上墙那一拔的向上速度）或结束。 */
    public record WallRun(boolean running, double speed, double sink, double lift) implements CustomPacketPayload {
        static final StreamCodec<ByteBuf, WallRun> CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, WallRun::running, ByteBufCodecs.DOUBLE, WallRun::speed,
                ByteBufCodecs.DOUBLE, WallRun::sink, ByteBufCodecs.DOUBLE, WallRun::lift, WallRun::new);

        @Override
        public Type<WallRun> type() {
            return WALL_RUN;
        }
    }

    /** 服务端告知本人滑翔开始（带前飘速度、最大下落速度）或结束。 */
    public record Glide(boolean running, double speed, double sink) implements CustomPacketPayload {
        static final StreamCodec<ByteBuf, Glide> CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, Glide::running, ByteBufCodecs.DOUBLE, Glide::speed,
                ByteBufCodecs.DOUBLE, Glide::sink, Glide::new);

        @Override
        public Type<Glide> type() {
            return GLIDE;
        }
    }

    /**
     * 服务端告知本人已学的几套（短 ID），供功法谱显示；进服时发一次，学会新的一套再发。
     *
     * @param fresh 这一次刚学会的那套的短 ID；只是同步时为空串
     */
    public record Known(List<String> arts, String fresh) implements CustomPacketPayload {
        static final StreamCodec<ByteBuf, Known> CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), Known::arts,
                ByteBufCodecs.STRING_UTF8, Known::fresh, Known::new);

        public Known {
            // 包里的列表外部改不了。
            arts = List.copyOf(arts);
        }

        @Override
        public Type<Known> type() {
            return KNOWN;
        }
    }

    /** 服务端告知本人有没有快速爬墙的许可；有就不需要轻身散也能贴墙。 */
    public record FastClimb(boolean permitted) implements CustomPacketPayload {
        static final StreamCodec<ByteBuf, FastClimb> CODEC =
                ByteBufCodecs.BOOL.map(FastClimb::new, FastClimb::permitted);

        @Override
        public Type<FastClimb> type() {
            return FAST_CLIMB;
        }
    }

    /** 服务端告知本人能不能水上漂（学会、境界、负重、真元都过了）；客户端据此让水面踩得住。 */
    public record WaterRun(boolean allowed) implements CustomPacketPayload {
        static final StreamCodec<ByteBuf, WaterRun> CODEC = ByteBufCodecs.BOOL.map(WaterRun::new, WaterRun::allowed);

        @Override
        public Type<WaterRun> type() {
            return WATER_RUN;
        }
    }
}

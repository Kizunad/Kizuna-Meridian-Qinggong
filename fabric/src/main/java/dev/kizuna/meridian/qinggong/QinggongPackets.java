package dev.kizuna.meridian.qinggong;

import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** 轻功的两种包：客户端报按键，服务端通知结束。服务端只信「按了什么」，能不能做由它自己核对。 */
public final class QinggongPackets {
    public static final CustomPacketPayload.Type<Input> INPUT = new CustomPacketPayload.Type<>(
            Identifier.fromNamespaceAndPath(QinggongEffects.NAMESPACE, "input"));
    public static final CustomPacketPayload.Type<Scale> SCALE = new CustomPacketPayload.Type<>(
            Identifier.fromNamespaceAndPath(QinggongEffects.NAMESPACE, "scale"));
    public static final CustomPacketPayload.Type<Ended> ENDED = new CustomPacketPayload.Type<>(
            Identifier.fromNamespaceAndPath(QinggongEffects.NAMESPACE, "ended"));

    private QinggongPackets() {
        // 只有登记。
    }

    /** 公共初始化里登记，两端才都能编解码。 */
    public static void register() {
        PayloadTypeRegistry.serverboundPlay().register(INPUT, Input.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(ENDED, Ended.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(SCALE, Scale.CODEC);
    }

    /** 客户端按键动作。 */
    public enum Action {
        /** 按下轻功键：贴墙开始爬。 */
        HOLD,
        /** 松开轻功键：停住挂墙。 */
        RELEASE,
        /** 贴墙时按跳跃：蹬墙。 */
        KICK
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
}

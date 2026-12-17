package dev.kizuna.meridian.qinggong.test;

import com.mojang.authlib.GameProfile;
import dev.kizuna.meridian.protocol.HealthHostProtobuf;
import dev.kizuna.meridian.protocol.MeridianProtocol;
import dev.kizuna.meridian.protocol.pb.BodyMessages;
import dev.kizuna.meridian.protocol.pb.HealthHostMessages.HealthHostRequest;
import dev.kizuna.meridian.protocol.pb.HealthHostMessages.HealthHostResponse;
import dev.kizuna.meridian.qinggong.QinggongStamina;
import dev.kizuna.meridian.server.BodyHealthHost;
import dev.kizuna.meridian.technique.fabric.testing.RecordingConnection;
import dev.kizuna.meridian.technique.fabric.testing.TestPlayers;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.slf4j.LoggerFactory;

/**
 * 体力读身体改走宿主进程内入口（BODY-INSPECT-ROLLOUT，orch 12-17）：同一刻 QinggongStamina 读到的身体，
 * 必须和经字节入口挨个问全部宿主读到的一样；顺带量两种读法每次的耗时，打进日志「QGREAD-BENCH」行，只看数不卡快慢。
 */
public final class QinggongInspectGameTest {
    private static final int TIMEOUT = 200;
    private static final int SETTLE_TICKS = 20;
    private static final int WARMUP = 20;
    private static final int READS = 100;

    @GameTest(maxTicks = TIMEOUT)
    public void staminaReadMatchesTheByteRoundTripOfTheSameTick(GameTestHelper context) {
        var world = context.getLevel();
        var uuid = UUID.randomUUID();
        var player = new ServerPlayer(world.getServer(), world,
                new GameProfile(uuid, "qgi_" + uuid.toString().substring(0, 8)), ClientInformation.createDefault());
        // Human 每刻要往客户端推 meridian:body_view，测试连接不声明这个通道，身体会被当场暂停、两种读法都读不到。
        TestPlayers.logIn(player, new RecordingConnection(List.of(Identifier.parse("meridian:body_view"))));
        player.setGameMode(GameType.SURVIVAL);
        // 登入时落在世界出生点（场地外、未加载的区块），20 刻里会掉下去；照别的轻功测试挪进场地、关重力。
        player.setNoGravity(true /* noGravity */);
        Vec3 spot = context.absoluteVec(new Vec3(1.5, 2, 1.5));
        player.teleportTo(world, spot.x, spot.y, spot.z, java.util.Set.of(), 0, 0, false);
        Method read = staminaRead();
        var hosts = FabricLoader.getInstance().getEntrypoints("meridian_health_host", BodyHealthHost.class);
        context.startSequence()
                .thenIdle(SETTLE_TICKS)
                .thenExecute(() -> {
                    Optional<BodyMessages.BodySnapshot> direct = invoke(read, player);
                    Optional<BodyMessages.BodySnapshot> bytes = byteRoundTrip(hosts, player.getStringUUID());
                    context.assertTrue(direct.isPresent() == bytes.isPresent(), "两种读法认领不一致：进程内 "
                            + direct.isPresent() + " / 字节 " + bytes.isPresent());
                    context.assertTrue(direct.isPresent(), "两种读法都读不到玩家身体（活着 " + player.isAlive()
                            + "，在线 " + (world.getServer().getPlayerList().getPlayer(player.getUUID()) != null) + "）");
                    context.assertTrue(direct.get().equals(bytes.get()), "进程内和字节往返读到的身体不一样：修订号 "
                            + direct.get().getRevision() + " / " + bytes.get().getRevision());
                    for (int index = 0; index < WARMUP; index++) {
                        invoke(read, player);
                        byteRoundTrip(hosts, player.getStringUUID());
                    }
                    long[] directNanos = new long[READS];
                    long[] byteNanos = new long[READS];
                    for (int index = 0; index < READS; index++) {
                        long start = System.nanoTime();
                        invoke(read, player);
                        directNanos[index] = System.nanoTime() - start;
                        start = System.nanoTime();
                        byteRoundTrip(hosts, player.getStringUUID());
                        byteNanos[index] = System.nanoTime() - start;
                    }
                    LoggerFactory.getLogger("meridian_qinggong_test").info(
                            "QGREAD-BENCH player inspect[ms] median={} p90={} bytes[ms] median={} p90={}",
                            ms(directNanos, 50), ms(directNanos, 90), ms(byteNanos, 50), ms(byteNanos, 90));
                    player.discard();
                })
                .thenSucceed();
    }

    /** 改前的读法：编一份 INSPECT 请求字节问每个宿主，第一个给身体且没拒绝的算数。 */
    private static Optional<BodyMessages.BodySnapshot> byteRoundTrip(List<BodyHealthHost> hosts, String subjectId) {
        String requestId = UUID.randomUUID().toString();
        byte[] payload = HealthHostProtobuf.encodeRequest(HealthHostRequest.newBuilder()
                .setProtocolVersion(MeridianProtocol.VERSION).setRequestId(requestId)
                .setSubjectId(subjectId).setInspect(true).build());
        for (BodyHealthHost host : hosts) {
            HealthHostResponse response = HealthHostProtobuf.decodeResponse(host.exchange(payload));
            if (response.getRequestId().equals(requestId) && !response.hasFailure() && response.hasBody()) {
                return Optional.of(response.getBody());
            }
        }
        return Optional.empty();
    }

    private static Method staminaRead() {
        try {
            Method method = QinggongStamina.class.getDeclaredMethod("read", ServerPlayer.class);
            method.setAccessible(true);
            return method;
        } catch (NoSuchMethodException missing) {
            throw new IllegalStateException("QinggongStamina.read(ServerPlayer) 不在了，测试要跟着改", missing);
        }
    }

    @SuppressWarnings("unchecked")
    private static Optional<BodyMessages.BodySnapshot> invoke(Method read, ServerPlayer player) {
        try {
            return (Optional<BodyMessages.BodySnapshot>) read.invoke(null, player);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("调 QinggongStamina.read 失败", failure);
        }
    }

    private static String ms(long[] nanos, int percentile) {
        long[] sorted = nanos.clone();
        Arrays.sort(sorted);
        return String.format("%.3f", sorted[Math.min(sorted.length - 1, sorted.length * percentile / 100)] / 1e6);
    }
}

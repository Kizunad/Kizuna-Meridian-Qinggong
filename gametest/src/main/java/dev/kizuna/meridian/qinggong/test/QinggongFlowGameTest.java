package dev.kizuna.meridian.qinggong.test;

import com.mojang.authlib.GameProfile;
import dev.kizuna.meridian.protocol.BodyProtobuf;
import dev.kizuna.meridian.protocol.MeridianProtocol;
import dev.kizuna.meridian.protocol.pb.BodyMessages.HealthTarget;
import dev.kizuna.meridian.protocol.pb.HealthHostMessages.HealthHostRequest;
import dev.kizuna.meridian.protocol.pb.HealthMessages.DamageBody;
import dev.kizuna.meridian.protocol.pb.HealthMessages.DamageKind;
import dev.kizuna.meridian.protocol.pb.MeridianMessages.BodyCommand;
import dev.kizuna.meridian.protocol.pb.MeridianMessages.RequestEnvelope;
import dev.kizuna.meridian.qinggong.QinggongBurden;
import dev.kizuna.meridian.qinggong.QinggongConfig;
import dev.kizuna.meridian.qinggong.QinggongPackets;
import dev.kizuna.meridian.qinggong.QinggongStamina;
import dev.kizuna.meridian.qinggong.QinggongWallRun;
import dev.kizuna.meridian.qinggong.flow.Flow;
import dev.kizuna.meridian.qinggong.flow.Flow.Move;
import dev.kizuna.meridian.qinggong.flow.FlowConfig;
import dev.kizuna.meridian.qinggong.flow.FlowFitness;
import dev.kizuna.meridian.server.BodyHealthHost;
import dev.kizuna.meridian.technique.fabric.testing.RecordingConnection;
import dev.kizuna.meridian.technique.fabric.testing.TestPlayers;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** 凡人连贯移动的服务端核对：每段至少一条认、几条不认（没疾跑、没体力、过重、墙太高、谎报位置），走真实载荷入口。 */
public final class QinggongFlowGameTest {
    private static final int TIMEOUT = 200;
    private static final double EPSILON = 1.0E-6;
    private static final float FACE_EAST = -90;
    private static final int WALL_X = 4;
    private static final double FLUSH_X = 3.69;
    private static final int FLOOR = 1;
    private static final int HEAVY_SLOT = 9;
    private static final int HEAVY_STONES = 64;
    private static final int BURDEN_SETTLE_TICKS = 12;
    private static final double[] DRAIN = {0.2, 0.05, 0.01, 0.002};

    private static final class Scene implements AutoCloseable {
        final GameTestHelper context;
        final ServerPlayer player;
        final RecordingConnection connection;

        Scene(GameTestHelper context) {
            this.context = context;
            for (int x = 0; x <= 6; x++) {
                for (int z = 0; z <= 4; z++) {
                    context.setBlock(new BlockPos(x, FLOOR, z), Blocks.STONE);
                }
            }
            var id = UUID.randomUUID();
            player = new ServerPlayer(context.getLevel().getServer(), context.getLevel(),
                    new GameProfile(id, "qf_" + id.toString().substring(0, 8)), ClientInformation.createDefault());
            connection = new RecordingConnection(List.of(QinggongPackets.FLOW_REFUSED.id(),
                    QinggongPackets.FLOW_FITNESS.id(), QinggongPackets.FLOW_SETUP.id(),
                    Identifier.parse("kizuna_players_animation:play"), Identifier.parse("kizuna_players_animation:stop"),
                    Identifier.parse("meridian:body_view")));
            TestPlayers.logIn(player, connection);
            player.setGameMode(GameType.SURVIVAL);
            player.setNoGravity(true);
        }

        /** 站在地上，刚在疾跑。 */
        Scene running() {
            at(1.5, FLOOR + 1);
            player.setOnGround(true);
            player.setSprinting(true);
            return this;
        }

        /** 面前一堵 height 格高的墙，人贴着它跳到离地 up 格。 */
        Scene jumping(int height, double up) {
            for (int y = 1; y <= height; y++) {
                context.setBlock(new BlockPos(WALL_X, FLOOR + y, 2), Blocks.STONE);
            }
            at(FLUSH_X, FLOOR + 1 + up);
            player.setOnGround(false);
            return this;
        }

        void at(double x, double y) {
            Vec3 spot = context.absoluteVec(new Vec3(x, y, 2.5));
            player.teleportTo(context.getLevel(), spot.x, spot.y, spot.z, Set.of(), FACE_EAST, 0, false);
        }

        /** 像客户端那样发包。 */
        void report(Move move) {
            player.connection.handleCustomPayload(new ServerboundCustomPayloadPacket(new QinggongPackets.FlowMove(move)));
        }

        double stamina() {
            return QinggongStamina.availableJoules(player).orElseThrow(() -> new AssertionError("读不到身体"));
        }

        void drain() {
            for (double ratio : DRAIN) {
                while (QinggongStamina.pay(player, ratio) == QinggongStamina.Payment.PAID) {
                    // 这一档付到付不起为止。
                }
            }
        }

        long refusals(Move move) {
            return payloads(QinggongPackets.FlowRefused.class).stream().filter(sent -> sent.move() == move).count();
        }

        <T> List<T> payloads(Class<T> type) {
            return connection.packets().stream().filter(ClientboundCustomPayloadPacket.class::isInstance)
                    .map(packet -> ((ClientboundCustomPayloadPacket) packet).payload())
                    .filter(type::isInstance).map(type::cast).toList();
        }

        void refused(Move move, String why) {
            double before = stamina();
            long told = refusals(move);
            Vec3 spot = player.position();
            report(move);
            context.assertTrue(Flow.of(player) == Move.NONE, why + "，也认了");
            context.assertTrue(refusals(move) == told + 1, why + "，没叫客户端退出");
            context.assertTrue(stamina() >= before - EPSILON, why + "，还扣了体力");
            context.assertTrue(player.position().equals(spot), why + "，把人拉走了");
        }

        void accepted(Move move, String what) {
            double before = stamina();
            long told = refusals(move);
            report(move);
            context.assertTrue(Flow.of(player) == move && refusals(move) == told, what + "，却没认");
            context.assertTrue(stamina() < before, what + "，没扣体力");
        }

        @Override
        public void close() {
            Flow.forget(player.getUUID());
            QinggongWallRun.forget(player.getUUID());
            connection.disconnectFromClient();
        }
    }

    @GameTest(maxTicks = TIMEOUT)
    public void slideLowersTheBodyAndCostsStamina(GameTestHelper context) {
        try (var scene = new Scene(context).running()) {
            float tall = scene.player.getBbHeight();
            scene.accepted(Move.SLIDE, "疾跑中滑铲");
            context.assertTrue(scene.player.getBbHeight() < 1, "滑铲时人没矮下来：" + scene.player.getBbHeight());
            double paid = scene.stamina();
            scene.report(Move.SLIDE);
            context.assertTrue(scene.stamina() >= paid - EPSILON, "同一段重复报又扣了一次");
            scene.report(Move.NONE);
            context.assertTrue(Flow.of(scene.player) == Move.NONE && scene.player.getBbHeight() == tall, "滑完没站直");
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void slideNeedsARunOnTheGround(GameTestHelper context) {
        try (var scene = new Scene(context).running()) {
            scene.player.setSprinting(false);
            QinggongWallRun.forget(scene.player.getUUID());
            scene.refused(Move.SLIDE, "没在疾跑");
            scene.player.setSprinting(true);
            scene.player.setOnGround(false);
            scene.refused(Move.SLIDE, "人在空中");
            scene.player.setOnGround(true);
            scene.drain();
            scene.refused(Move.SLIDE, "没有体力");
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void slideJumpOnlyFollowsASlide(GameTestHelper context) {
        try (var scene = new Scene(context).running()) {
            scene.refused(Move.SLIDE_JUMP, "没在滑铲");
            scene.accepted(Move.SLIDE, "疾跑中滑铲");
            double before = scene.stamina();
            scene.report(Move.SLIDE_JUMP);
            context.assertTrue(Flow.of(scene.player) == Move.SLIDE_JUMP && scene.stamina() < before, "滑铲中起跳没认");
            context.assertTrue(scene.player.getBbHeight() > 1, "跳起来还矮着");
            scene.report(Move.NONE);
            scene.accepted(Move.SLIDE, "落地再滑");
            scene.drain();
            scene.report(Move.SLIDE_JUMP);
            context.assertTrue(Flow.of(scene.player) == Move.NONE, "没有体力也跳起来了");
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void wallRunNeedsARunAndAWall(GameTestHelper context) {
        try (var scene = new Scene(context).jumping(4, 0.8)) {
            scene.refused(Move.WALL_UP, "没有助跑");
            scene.player.setSprinting(true);
            scene.accepted(Move.WALL_UP, "疾跑着跳上高墙");
            scene.at(FLUSH_X, FLOOR + 1 + 2.8);
            scene.accepted(Move.LEDGE, "跑到够得着沿的地方");
            scene.report(Move.NONE);
            scene.at(1.5, FLOOR + 1.8);
            scene.refused(Move.WALL_UP, "谎报：身边没有墙");
            scene.at(FLUSH_X, FLOOR + 1.8);
            scene.drain();
            scene.refused(Move.WALL_UP, "没有体力");
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void rollSoftensOnlyARealFall(GameTestHelper context) {
        try (var scene = new Scene(context)) {
            var fall = scene.player.damageSources().fall();
            double height = FlowConfig.get().roll().fall() + 2;
            scene.at(1.5, FLOOR + 1.6);
            scene.player.setOnGround(false);
            scene.player.fallDistance = 1;
            scene.refused(Move.ROLL, "只掉了一格");
            // 再高头就进了测试场的顶盖。
            scene.at(1.5, FLOOR + 4);
            scene.player.fallDistance = height;
            scene.refused(Move.ROLL, "离地还远就报");
            scene.at(1.5, FLOOR + 1.6);
            scene.player.fallDistance = height;
            scene.accepted(Move.ROLL, "快着地时前滚");
            context.assertTrue(scene.player.getBbHeight() < 1, "前滚时人没矮下来");
            context.assertFalse(scene.player.causeFallDamage(height, 1, fall), "滚了还摔伤");
            scene.report(Move.NONE);
            context.assertTrue(scene.player.causeFallDamage(height, 1, fall), "没滚却没摔伤，这条测不出东西");
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void ledgeIsGrabbedWithinReachOnly(GameTestHelper context) {
        try (var scene = new Scene(context).jumping(2, 0.8)) {
            scene.player.fallDistance = 1;
            scene.accepted(Move.LEDGE, "跳起来够着两格墙的沿");
            context.assertTrue(scene.player.fallDistance == 0, "抓住了沿，前面掉的还算着");
            scene.report(Move.NONE);
            scene.player.fallDistance = FlowConfig.get().ledge().fall() + 2;
            scene.refused(Move.LEDGE, "掉得太远");
            scene.player.fallDistance = 0;
            scene.at(1.5, FLOOR + 1.8);
            scene.refused(Move.LEDGE, "谎报：身边没有墙");
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void tallWallAndTiredArmsCannotClimb(GameTestHelper context) {
        try (var scene = new Scene(context).jumping(4, 0.8)) {
            scene.refused(Move.LEDGE, "墙太高");
        }
        try (var scene = new Scene(context).jumping(2, 0.8)) {
            // 上一个人砌的四格墙拆到两格。
            context.setBlock(new BlockPos(WALL_X, FLOOR + 3, 2), Blocks.AIR);
            context.setBlock(new BlockPos(WALL_X, FLOOR + 4, 2), Blocks.AIR);
            // 同一处头顶压着东西也翻不上去。
            context.setBlock(new BlockPos(3, FLOOR + 4, 2), Blocks.STONE);
            scene.refused(Move.LEDGE, "头顶有东西挡着");
            context.setBlock(new BlockPos(3, FLOOR + 4, 2), Blocks.AIR);
            scene.drain();
            scene.refused(Move.LEDGE, "没有体力");
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void heavyLoadForbidsTheLedgeButNotTheSlide(GameTestHelper context) {
        var scene = new Scene(context).jumping(2, 0.8);
        scene.player.getInventory().setItem(HEAVY_SLOT, new ItemStack(Items.STONE, HEAVY_STONES));
        context.runAtTickTime(BURDEN_SETTLE_TICKS, () -> {
            try (scene) {
                double burden = QinggongBurden.multiplier(scene.player);
                context.assertTrue(QinggongBurden.blocked(burden), "一组石头还没到禁用门槛：" + burden);
                scene.at(FLUSH_X, FLOOR + 1.8);
                scene.player.setOnGround(false);
                scene.player.fallDistance = 0;
                scene.refused(Move.LEDGE, "背得太重");
                scene.player.setSprinting(true);
                scene.refused(Move.WALL_UP, "背得太重还上墙");
                scene.running();
                double before = scene.stamina();
                double ratio = QinggongStamina.remainingRatio(scene.player).orElseThrow();
                scene.accepted(Move.SLIDE, "背得重但还滑得动");
                double capacity = before / ratio;
                context.assertTrue(before - scene.stamina() > capacity * FlowConfig.get().slide().stamina() * 1.05,
                        "负重没有加体力费");
            }
            context.succeed();
        });
    }

    @GameTest(maxTicks = TIMEOUT)
    public void tiredBodyIsSlowerAndToldSo(GameTestHelper context) {
        try (var scene = new Scene(context).running()) {
            FlowConfig config = FlowConfig.get();
            FlowFitness fresh = QinggongStamina.flow(scene.player, config, 1);
            for (int i = 0; i < 5; i++) {
                QinggongStamina.pay(scene.player, 0.1);
            }
            FlowFitness tired = QinggongStamina.flow(scene.player, config, 1);
            context.assertTrue(tired.legBurst() < fresh.legBurst() && tired.legEndurance() < fresh.legEndurance()
                    && tired.armStrength() < fresh.armStrength(), "累了以后倍数没降：" + fresh + " → " + tired);
            scene.drain();
            scene.report(Move.SLIDE);
            var sent = scene.payloads(QinggongPackets.FlowBody.class);
            context.assertTrue(!sent.isEmpty() && !sent.getLast().fitness().slide(), "没告诉客户端滑不动了：" + sent);
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void woundedLegsCannotSlideAndWoundedArmsCannotClimb(GameTestHelper context) {
        // 真伤：那一组肌肉只剩一成 HP；伤的是腿就只禁滑铲，伤的是臂就只禁攀沿。
        try (var scene = new Scene(context).running()) {
            injure(scene, QinggongConfig.get().legTag());
            scene.refused(Move.SLIDE, "腿伤得重");
            scene.jumping(2, 0.8);
            scene.refused(Move.WALL_UP, "腿伤得重还上墙");
            scene.at(1.5, FLOOR + 1.6);
            scene.player.fallDistance = FlowConfig.get().roll().fall() + 1;
            scene.refused(Move.ROLL, "腿伤得重还前滚");
            scene.jumping(2, 0.8);
            scene.player.fallDistance = 0;
            scene.accepted(Move.LEDGE, "只伤了腿，还翻得上去");
        }
        try (var scene = new Scene(context).jumping(2, 0.8)) {
            injure(scene, QinggongConfig.get().armTag());
            scene.refused(Move.LEDGE, "臂伤得重");
            scene.player.setSprinting(true);
            scene.accepted(Move.WALL_UP, "只伤了臂，还上得了墙");
            scene.report(Move.NONE);
            scene.running();
            scene.accepted(Move.SLIDE, "只伤了臂，还滑得动");
        }
        context.succeed();
    }

    /** 带这个标签的每块肌肉打掉九成 HP。 */
    private static void injure(Scene scene, String tag) {
        String subject = scene.player.getStringUUID();
        for (BodyHealthHost host : FabricLoader.getInstance()
                .getEntrypoints("meridian_health_host", BodyHealthHost.class)) {
            var found = host.inspect(subject);
            if (found.isEmpty()) {
                continue;
            }
            for (var tissue : BodyProtobuf.fromMessage(found.get()).structure().tissues()) {
                if (tissue.tags().stream().noneMatch(value -> value.value().equals(tag))) {
                    continue;
                }
                var body = host.inspect(subject).orElseThrow();
                var damage = DamageBody.newBuilder().setSourceId("test:flow").setDamageType("test:muscle")
                        .setKind(DamageKind.CUSTOM)
                        .setHit(HealthTarget.newBuilder().setTissueId(tissue.id().value()))
                        .setDamageHp(tissue.maxHp() * 0.9);
                String request = UUID.randomUUID().toString();
                var effect = RequestEnvelope.newBuilder().setProtocolVersion(MeridianProtocol.VERSION)
                        .setRequestId(request).setBodyCommand(BodyCommand.newBuilder().setBodyId(body.getId())
                                .setExpectedRevision(body.getRevision()).setDamageBody(damage));
                var response = host.handle(HealthHostRequest.newBuilder().setProtocolVersion(MeridianProtocol.VERSION)
                        .setRequestId(request).setSubjectId(subject).setEffect(effect).build());
                scene.context.assertTrue(response.hasBody(), "伤没打上：" + response);
            }
            return;
        }
        throw new AssertionError("没有宿主认这个玩家的身体");
    }

    @GameTest(maxTicks = TIMEOUT)
    public void unfinishedSlideIsEndedByTheServer(GameTestHelper context) {
        // 客户端一直不报结束：过了时限服务端收，不能一直矮着；头顶压着东西就等。
        var scene = new Scene(context).running();
        context.setBlock(new BlockPos(1, FLOOR + 2, 2), Blocks.STONE);
        scene.report(Move.SLIDE);
        context.assertTrue(Flow.of(scene.player) == Move.SLIDE, "没滑起来");
        context.runAtTickTime(100, () -> {
            context.assertTrue(Flow.of(scene.player) == Move.SLIDE, "头顶压着石头就叫人站起来");
            context.setBlock(new BlockPos(1, FLOOR + 2, 2), Blocks.AIR);
        });
        context.runAtTickTime(105, () -> {
            try (scene) {
                context.assertTrue(Flow.of(scene.player) == Move.NONE && scene.player.getBbHeight() > 1, "过了时限还矮着");
            }
            context.succeed();
        });
    }
}

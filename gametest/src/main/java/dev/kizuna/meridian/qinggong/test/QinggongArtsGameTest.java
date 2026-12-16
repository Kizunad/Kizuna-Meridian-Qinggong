package dev.kizuna.meridian.qinggong.test;

import com.mojang.authlib.GameProfile;
import dev.kizuna.meridian.qinggong.QinggongAirStep;
import dev.kizuna.meridian.qinggong.QinggongArt;
import dev.kizuna.meridian.qinggong.QinggongArtConfig;
import dev.kizuna.meridian.qinggong.QinggongArts;
import dev.kizuna.meridian.qinggong.QinggongEffects;
import dev.kizuna.meridian.qinggong.QinggongFastClimb;
import dev.kizuna.meridian.qinggong.QinggongGlide;
import dev.kizuna.meridian.qinggong.QinggongLegs;
import dev.kizuna.meridian.qinggong.QinggongMotions;
import dev.kizuna.meridian.qinggong.QinggongPackets;
import dev.kizuna.meridian.qinggong.QinggongQi;
import dev.kizuna.meridian.qinggong.QinggongRules;
import dev.kizuna.meridian.qinggong.QinggongServer;
import dev.kizuna.meridian.qinggong.QinggongStamina;
import dev.kizuna.meridian.qinggong.QinggongWaterRun;
import dev.kizuna.meridian.qinggong.QinggongWallRun;
import dev.kizuna.meridian.technique.fabric.testing.RecordingConnection;
import dev.kizuna.meridian.technique.fabric.testing.TestPlayers;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * 真炁轻功（踏空二段跳、水上漂）的服务端核对：学会与境界、真元与体力结算、次数与落地重置、
 * 水面许可与碰撞层。都用真实身体和正式指令，同步调用入口，不等真实 tick。
 */
public final class QinggongArtsGameTest {
    private static final int TIMEOUT = 200;
    private static final long START_TICK = 5000;
    private static final double PLENTY_QI = 50;
    private static final double EPSILON = 1.0E-6;
    private static final float FACE_EAST_YAW = -90;
    /** 墙面在相对 x = 4；人站在这里正好贴着它（半宽 0.3 加一点余量）。 */
    private static final double FLUSH_X = 3.69;
    private static final int WALL_X = 4;
    private static final int EFFECT_TICKS = 600;
    /** 身侧的墙在相对 z = 3；人站在这里正好贴着它，面朝东时墙在右手边。 */
    private static final double SIDE_FLUSH_Z = 2.69;
    private static final int SIDE_WALL_Z = 3;
    private static final int SIDE_WALL_FROM_X = 0;
    private static final int SIDE_WALL_TO_X = 5;
    private static final int WALL_FROM_Y = 5;
    /** 贴墙会话结一次账的 tick 数。 */
    private static final int PAY_TICKS = QinggongRules.PAY_INTERVAL_TICKS;
    /** 已经下落的格数，够张开滑翔。 */
    private static final double FELL = 3;
    private static final int WALL_TO_Y = 8;
    /** 腿爆发是基准的 1.25 倍：在快慢上下限之内。 */
    private static final float STRONG_LEGS = 1.25f;
    /** 腿耐力只剩基准的两成：低于快慢下限。 */
    private static final double WEAK_LEGS = 0.2;
    /** 远超上限的腿。 */
    private static final double EXTREME_LEGS = 4;

    /** 一块场地和一位登录的玩家；可选开全脉、进真炁境、给真元。 */
    private static final class Scene implements AutoCloseable {
        final GameTestHelper context;
        final ServerPlayer player;
        final RecordingConnection connection;

        Scene(GameTestHelper context) {
            this.context = context;
            var world = context.getLevel();
            var uuid = UUID.randomUUID();
            var profile = new GameProfile(uuid, "qa_" + uuid.toString().substring(0, 8));
            player = new ServerPlayer(world.getServer(), world, profile, ClientInformation.createDefault());
            connection = new RecordingConnection(List.of(QinggongPackets.ENDED.id(), QinggongPackets.WATER_RUN.id(),
                    Identifier.parse("kizuna_players_animation:play"),
                    Identifier.parse("kizuna_players_animation:stop"),
                    Identifier.parse("meridian:body_view")));
            TestPlayers.logIn(player, connection);
            player.setGameMode(GameType.SURVIVAL);
            player.setNoGravity(true /* noGravity */);
            Vec3 spot = context.absoluteVec(new Vec3(2.5, 6, 2.5));
            player.teleportTo(world, spot.x, spot.y, spot.z, Set.of(), FACE_EAST_YAW, 0, false);
        }

        /** 开全脉、进真炁境、把真元设成给定总量。 */
        Scene trueQi(double qi) {
            command("meridian opening complete " + player.getScoreboardName() + " all");
            command("meridian body realm true_qi");
            command(String.format(Locale.ROOT, "meridian qi set %s %.4f", player.getScoreboardName(), qi));
            return this;
        }

        Scene learn(QinggongArt art) {
            context.assertTrue(QinggongArts.learn(player, art), "学不进身体：" + art);
            return this;
        }

        double qi() {
            return QinggongQi.balance(player).orElseThrow(() -> new AssertionError("读不到身体"));
        }

        void airborne() {
            // 悬在半空：不在地上、速度归零。
            player.setOnGround(false);
            player.setDeltaMovement(Vec3.ZERO);
        }

        /** 东西向砌一面墙在人的右手边，人贴过去、腾空、刚在疾跑。 */
        Scene besideWall() {
            for (int x = SIDE_WALL_FROM_X; x <= SIDE_WALL_TO_X; x++) {
                for (int y = WALL_FROM_Y; y <= WALL_TO_Y; y++) {
                    context.setBlock(new BlockPos(x, y, SIDE_WALL_Z), Blocks.STONE);
                }
            }
            Vec3 flush = context.absoluteVec(new Vec3(2.5, 6, SIDE_FLUSH_Z));
            player.teleportTo(context.getLevel(), flush.x, flush.y, flush.z, Set.of(), FACE_EAST_YAW, 0, false);
            airborne();
            player.setSprinting(true);
            return this;
        }

        /** 面前砌一面墙，人贴上去、腾空（面朝东，墙在东）。 */
        Scene facingWall() {
            for (int y = WALL_FROM_Y; y <= WALL_TO_Y; y++) {
                context.setBlock(new BlockPos(WALL_X, y, 2), Blocks.STONE);
            }
            Vec3 flush = context.absoluteVec(new Vec3(FLUSH_X, 6, 2.5));
            player.teleportTo(context.getLevel(), flush.x, flush.y, flush.z, Set.of(), FACE_EAST_YAW, 0, false);
            airborne();
            return this;
        }

        void setQi(double qi) {
            command(String.format(Locale.ROOT, "meridian qi set %s %.4f", player.getScoreboardName(), qi));
        }

        void command(String command) {
            var server = player.level().getServer();
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withEntity(player), command);
        }

        @Override
        public void close() {
            QinggongAirStep.forget(player.getUUID());
            QinggongWaterRun.forget(player.getUUID());
            QinggongWallRun.forget(player.getUUID());
            QinggongFastClimb.forget(player.getUUID());
            QinggongGlide.forget(player.getUUID());
            QinggongServer.forget(player.getUUID());
            connection.disconnectFromClient();
        }
    }

    @GameTest(maxTicks = TIMEOUT)
    public void learnedArtsNeedTheTrueQiRealm(GameTestHelper context) {
        // 学会记进身体；境界不到真炁时学会了也用不了，进了真炁才能用。没学的那套照旧不能用。
        try (var scene = new Scene(context)) {
            scene.learn(QinggongArt.AIR_STEP);
            context.assertTrue(QinggongArts.learned(scene.player).contains(QinggongArt.AIR_STEP), "没记下学会");
            context.assertTrue(!QinggongArts.usable(scene.player, QinggongArt.AIR_STEP), "游炁境就能用真炁轻功");
            scene.trueQi(PLENTY_QI);
            context.assertTrue(QinggongArts.usable(scene.player, QinggongArt.AIR_STEP), "真炁境学会了却用不了");
            context.assertTrue(!QinggongArts.usable(scene.player, QinggongArt.WATER_RUN), "没学的水上漂也能用");
            scene.learn(QinggongArt.AIR_STEP);
            context.assertTrue(QinggongArts.learned(scene.player).size() == 1, "重复学会记了两份");
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void airStepNeedsLearningAndCostsNothingWhenRefused(GameTestHelper context) {
        // 没学会：空中按跳跃不起，真元不动。
        try (var scene = new Scene(context).trueQi(PLENTY_QI)) {
            scene.airborne();
            double before = scene.qi();
            context.assertTrue(!QinggongAirStep.step(scene.player, START_TICK), "没学会也踏空了");
            context.assertTrue(scene.player.getDeltaMovement().y == 0, "没学会却给了速度");
            context.assertTrue(Math.abs(scene.qi() - before) < EPSILON, "没学会却扣了真元");
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void airStepLiftsPaysQiAndIsCountedUntilLanding(GameTestHelper context) {
        // 学会、真炁境、真元够：空中踏一次向上，真元按配置扣；真炁境只能踏一次，落地后还回来。
        try (var scene = new Scene(context).trueQi(PLENTY_QI).learn(QinggongArt.AIR_STEP)) {
            scene.airborne();
            scene.player.fallDistance = 5;
            double before = scene.qi();
            context.assertTrue(QinggongAirStep.step(scene.player, START_TICK), "该踏得起来");
            context.assertTrue(scene.player.getDeltaMovement().y > 0.2, "踏空没有向上：" + scene.player.getDeltaMovement());
            context.assertTrue(scene.player.fallDistance == 0, "踏空那一刻没有清摔落距离");
            double spent = before - scene.qi();
            context.assertTrue(spent > QinggongArtConfig.get().airStepQi() * (1 - 0.01), "真元扣少了：" + spent);
            scene.airborne();
            long later = START_TICK + QinggongArtConfig.get().airStepCooldownTicks() + 1;
            context.assertTrue(!QinggongAirStep.step(scene.player, later), "一次腾空踏了第二次");
            scene.player.setOnGround(true);
            QinggongAirStep.tick(context.getLevel().getServer());
            context.assertTrue(QinggongAirStep.used(scene.player) == 0, "落地没把次数还回来");
            scene.airborne();
            context.assertTrue(QinggongAirStep.step(scene.player, later + 1), "落地后再起跳又踏不了");
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void airStepRefusedWithoutEnoughQi(GameTestHelper context) {
        // 真元不够一次：踏不起，体力也不扣（先查两样都够再扣）。
        double quarter = QinggongArtConfig.get().airStepQi() / 4;
        try (var scene = new Scene(context).trueQi(quarter).learn(QinggongArt.AIR_STEP)) {
            scene.airborne();
            double stamina = QinggongStamina.availableJoules(scene.player).orElseThrow();
            context.assertTrue(!QinggongAirStep.step(scene.player, START_TICK), "真元不够也踏起来了");
            double after = QinggongStamina.availableJoules(scene.player).orElseThrow();
            context.assertTrue(Math.abs(after - stamina) < EPSILON, "真元不够却扣了体力");
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void airStepNeedsToBeOffTheGround(GameTestHelper context) {
        // 站在地上按跳跃是原版跳，不是踏空。
        try (var scene = new Scene(context).trueQi(PLENTY_QI).learn(QinggongArt.AIR_STEP)) {
            scene.player.setOnGround(true);
            context.assertTrue(!QinggongAirStep.step(scene.player, START_TICK), "地上也踏空了");
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void waterSurfaceHoldsOnlyAPermittedRunnerHoldingTheKey(GameTestHelper context) {
        // 有许可且按住轻功键：水面那格对他有碰撞层；光疾跑不算，松开键、水下那格、没许可都没有。
        try (var scene = new Scene(context).trueQi(PLENTY_QI).learn(QinggongArt.WATER_RUN)) {
            BlockPos surface = context.absolutePos(new BlockPos(2, 2, 2));
            context.setBlock(new BlockPos(2, 1, 2), Blocks.WATER);
            context.setBlock(new BlockPos(2, 2, 2), Blocks.WATER);
            var level = context.getLevel();
            QinggongWaterRun.evaluateNow(scene.player);
            scene.player.setSprinting(true);
            context.assertTrue(!QinggongWaterRun.standsOnWater(scene.player, level, surface), "没按轻功键光疾跑就踩住了");
            QinggongWaterRun.holdKey(scene.player, true /* held */);
            context.assertTrue(QinggongWaterRun.standsOnWater(scene.player, level, surface), "有许可按着键却踩不住水面");
            context.assertTrue(!QinggongWaterRun.standsOnWater(scene.player, level, surface.below()), "水下那格也托人");
            var shape = level.getBlockState(surface)
                    .getCollisionShape(level, surface, CollisionContext.of(scene.player));
            context.assertTrue(!shape.isEmpty(), "水面碰撞层没有生效");
            QinggongWaterRun.holdKey(scene.player, false /* held */);
            context.assertTrue(!QinggongWaterRun.standsOnWater(scene.player, level, surface), "松开轻功键也踩得住");
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void waterRunPermitIsWithdrawnWhenQiRunsOut(GameTestHelper context) {
        // 没学会没有许可；学会、真元够有许可；真元不够一秒就收回，水面不再托人。
        try (var scene = new Scene(context).trueQi(PLENTY_QI)) {
            BlockPos surface = context.absolutePos(new BlockPos(2, 1, 2));
            context.setBlock(new BlockPos(2, 1, 2), Blocks.WATER);
            QinggongWaterRun.holdKey(scene.player, true /* held */);
            QinggongWaterRun.evaluateNow(scene.player);
            context.assertTrue(!QinggongWaterRun.standsOnWater(scene.player, context.getLevel(), surface), "没学会也能水上漂");
            scene.learn(QinggongArt.WATER_RUN);
            QinggongWaterRun.evaluateNow(scene.player);
            context.assertTrue(QinggongWaterRun.standsOnWater(scene.player, context.getLevel(), surface), "学会了却没许可");
            scene.command(String.format(Locale.ROOT, "meridian qi set %s %.4f", scene.player.getScoreboardName(),
                    QinggongArtConfig.get().waterRunQiPerSecond() / 4));
            QinggongWaterRun.evaluateNow(scene.player);
            context.assertTrue(!QinggongWaterRun.standsOnWater(scene.player, context.getLevel(), surface), "真元不够还托着");
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void airStepIsNotTakenWhileClingingToAWall(GameTestHelper context) {
        // 贴墙时按跳跃是蹬墙；踏空不能同时起手，不扣真元也不占次数。
        try (var scene = new Scene(context).trueQi(PLENTY_QI).learn(QinggongArt.AIR_STEP)) {
            for (int y = 5; y <= 8; y++) {
                context.setBlock(new BlockPos(WALL_X, y, 2), Blocks.STONE);
            }
            Vec3 flush = context.absoluteVec(new Vec3(FLUSH_X, 6, 2.5));
            scene.player.teleportTo(context.getLevel(), flush.x, flush.y, flush.z, Set.of(), FACE_EAST_YAW, 0, false);
            scene.player.addEffect(new MobEffectInstance(QinggongEffects.qinggong(), EFFECT_TICKS));
            scene.airborne();
            context.assertTrue(QinggongServer.climb(scene.player, QinggongStamina.of(scene.player)), "没贴上墙");
            double before = scene.qi();
            context.assertTrue(!QinggongAirStep.step(scene.player, START_TICK), "贴着墙也踏空了");
            context.assertTrue(QinggongAirStep.used(scene.player) == 0, "贴墙时占了踏空次数");
            context.assertTrue(Math.abs(scene.qi() - before) < EPSILON, "贴墙时扣了踏空的真元");
            QinggongServer.forget(scene.player.getUUID());
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void artConfigFillsMissingKeysWithDefaults(GameTestHelper context) {
        // 只写一个键的配置：其余取默认，写的那个生效；负数报错。
        QinggongArtConfig parsed = QinggongArtConfig.parse("air_step_qi = 7.5\n");
        context.assertTrue(parsed.airStepQi() == 7.5, "写了的键没生效");
        double defaultWater = QinggongArtConfig.defaults().waterRunQiPerSecond();
        context.assertTrue(parsed.waterRunQiPerSecond() == defaultWater, "缺的键没取默认");
        boolean rejected = false;
        try {
            QinggongArtConfig.parse("air_step_qi = -1\n");
        } catch (IllegalStateException expected) {
            rejected = true;
        }
        context.assertTrue(rejected, "负数费用没报错");
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void motionRateFollowsTheLegs(GameTestHelper context) {
        // 爆发定发力式的快慢、耐力定下沉的快慢；夹在上下限之间，读不到身体按常速。
        QinggongLegs strong = new QinggongLegs(STRONG_LEGS, 1, WEAK_LEGS);
        context.assertTrue(QinggongMotions.burstRate(strong) == STRONG_LEGS, "爆发好的人发力式没加快");
        context.assertTrue(QinggongMotions.enduranceRate(strong) == QinggongMotions.MIN_RATE, "耐力差没夹到下限");
        QinggongLegs extreme = new QinggongLegs(EXTREME_LEGS, 1, 1);
        context.assertTrue(QinggongMotions.burstRate(extreme) == QinggongMotions.MAX_RATE, "过强的腿没夹到上限");
        context.assertTrue(QinggongMotions.burstRate(QinggongLegs.NEUTRAL) == 1, "基准身体不是常速");
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void wallRunNeedsLearningSprintAirAndASideWall(GameTestHelper context) {
        // 没学会、没疾跑、站在地上都跑不起来，也不扣真元；都齐了才起跑，先付一秒的真元。
        try (var scene = new Scene(context).trueQi(PLENTY_QI).besideWall()) {
            ServerPlayer player = scene.player;
            double before = scene.qi();
            context.assertTrue(!QinggongWallRun.start(player, START_TICK), "没学会也沿墙跑了");
            scene.learn(QinggongArt.WALL_RUN);
            player.setSprinting(false);
            context.assertTrue(!QinggongWallRun.start(player, START_TICK), "没疾跑也沿墙跑了");
            player.setSprinting(true);
            player.setOnGround(true);
            context.assertTrue(!QinggongWallRun.start(player, START_TICK), "站在地上也沿墙跑了");
            context.assertTrue(Math.abs(scene.qi() - before) < EPSILON, "没跑起来却扣了真元");
            scene.airborne();
            context.assertTrue(QinggongWallRun.start(player, START_TICK), "条件齐了却跑不起来");
            double spent = before - scene.qi();
            double second = QinggongArtConfig.get().wallRun().qiPerSecond();
            context.assertTrue(spent > second * (1 - 0.01), "起跑没先付一秒真元：" + spent);
            context.assertTrue(!QinggongAirStep.step(player, START_TICK), "沿墙跑时按跳跃成了踏空");
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void wallRunIsRefusedWhenFacingTheWall(GameTestHelper context) {
        // 面朝墙是基础轻功的爬墙，不是沿墙跑。
        try (var scene = new Scene(context).trueQi(PLENTY_QI).learn(QinggongArt.WALL_RUN).besideWall()) {
            float faceSouthYaw = 0;
            Vec3 at = scene.player.position();
            scene.player.teleportTo(context.getLevel(), at.x, at.y, at.z, Set.of(), faceSouthYaw, 0, false);
            context.assertTrue(!QinggongWallRun.start(scene.player, START_TICK), "面朝墙也沿墙跑了");
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void wallRunEndsWhenTheWallEndsOrTimeRunsOut(GameTestHelper context) {
        // 墙没了当 tick 结束；墙一直在也跑不过腿耐力给的时长。
        var server = context.getLevel().getServer();
        try (var scene = new Scene(context).trueQi(PLENTY_QI).learn(QinggongArt.WALL_RUN).besideWall()) {
            context.assertTrue(QinggongWallRun.start(scene.player, START_TICK), "跑不起来");
            for (int x = SIDE_WALL_FROM_X; x <= SIDE_WALL_TO_X; x++) {
                for (int y = WALL_FROM_Y; y <= WALL_TO_Y; y++) {
                    context.setBlock(new BlockPos(x, y, SIDE_WALL_Z), Blocks.AIR);
                }
            }
            QinggongWallRun.tick(server);
            context.assertTrue(!QinggongWallRun.running(scene.player), "墙没了还在跑");
            scene.besideWall();
            context.assertTrue(QinggongWallRun.start(scene.player, START_TICK), "重新贴墙跑不起来");
            int limit = QinggongArtConfig.get().wallRun().ticks() * 2;
            for (int tick = 0; tick < limit && QinggongWallRun.running(scene.player); tick++) {
                QinggongWallRun.tick(server);
            }
            context.assertTrue(!QinggongWallRun.running(scene.player), "跑过了时长上限");
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void wallRunJumpKicksAwayFromTheWall(GameTestHelper context) {
        // 跑着按跳跃：离墙（墙在南，往北）、向上，会话结束。
        try (var scene = new Scene(context).trueQi(PLENTY_QI).learn(QinggongArt.WALL_RUN).besideWall()) {
            context.assertTrue(QinggongWallRun.start(scene.player, START_TICK), "跑不起来");
            context.assertTrue(QinggongWallRun.kick(scene.player), "蹬不开");
            Vec3 velocity = scene.player.getDeltaMovement();
            context.assertTrue(velocity.z < 0 && velocity.y > 0, "蹬墙方向不对：" + velocity);
            context.assertTrue(!QinggongWallRun.running(scene.player), "蹬开后还在沿墙跑");
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void fastClimbPermitLetsAClimbStartWithoutTheEffect(GameTestHelper context) {
        // 没有轻身散：没许可贴不上墙；学会、真炁境、真元够一秒就有许可，贴得上，爬速按配置倍数。
        try (var scene = new Scene(context).trueQi(PLENTY_QI).learn(QinggongArt.FAST_CLIMB).facingWall()) {
            ServerPlayer player = scene.player;
            context.assertTrue(!QinggongServer.climb(player, QinggongStamina.of(player)), "没许可没效果也贴上了墙");
            QinggongFastClimb.evaluateNow(player);
            context.assertTrue(QinggongServer.climb(player, QinggongStamina.of(player)), "有许可却贴不上墙");
            double speed = QinggongArtConfig.get().fastClimb().speed();
            context.assertTrue(QinggongFastClimb.speedFactor(player) == speed, "爬速没按快速爬墙的倍数");
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void fastClimbChargesQiAndDropsWhenQiRunsOut(GameTestHelper context) {
        // 按住上爬按秒扣真元；真元付不起就收回许可，身上没轻身散就从墙上掉下来。
        var server = context.getLevel().getServer();
        try (var scene = new Scene(context).trueQi(PLENTY_QI).learn(QinggongArt.FAST_CLIMB).facingWall()) {
            ServerPlayer player = scene.player;
            QinggongFastClimb.evaluateNow(player);
            context.assertTrue(QinggongServer.climb(player, QinggongStamina.of(player)), "贴不上墙");
            double before = scene.qi();
            for (int tick = 0; tick < PAY_TICKS; tick++) {
                QinggongServer.tick(server);
            }
            context.assertTrue(scene.qi() < before - EPSILON, "快速爬墙没扣真元");
            scene.setQi(0);
            for (int tick = 0; tick < PAY_TICKS * 2 && QinggongServer.engaged(player); tick++) {
                QinggongServer.tick(server);
            }
            context.assertTrue(!QinggongFastClimb.active(player), "真元尽了还有许可");
            context.assertTrue(!QinggongServer.engaged(player), "没轻身散、真元尽了还挂在墙上");
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void glideNeedsLearningAndAFall(GameTestHelper context) {
        // 刚离地（没下落）张不开；没学会张不开，也不扣真元；学会且已下落才张开，先付一秒，清摔落。
        try (var scene = new Scene(context).trueQi(PLENTY_QI)) {
            ServerPlayer player = scene.player;
            scene.airborne();
            double before = scene.qi();
            player.fallDistance = FELL;
            context.assertTrue(!QinggongGlide.start(player), "没学会也张开了");
            scene.learn(QinggongArt.GLIDE);
            player.fallDistance = 0;
            context.assertTrue(!QinggongGlide.start(player), "没下落就张开了");
            context.assertTrue(Math.abs(scene.qi() - before) < EPSILON, "没张开却扣了真元");
            player.fallDistance = FELL;
            context.assertTrue(QinggongGlide.start(player), "学会且在下落却张不开");
            double second = QinggongArtConfig.get().glide().qiPerSecond();
            context.assertTrue(before - scene.qi() > second * (1 - 0.01), "张开没先付一秒真元");
            context.assertTrue(player.fallDistance == 0, "张开没清摔落距离");
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void glideKeepsFallDistanceAtZeroUntilLanding(GameTestHelper context) {
        // 滑翔中每 tick 清摔落，落地就收（不摔伤）；松键也收。
        var server = context.getLevel().getServer();
        try (var scene = new Scene(context).trueQi(PLENTY_QI).learn(QinggongArt.GLIDE)) {
            ServerPlayer player = scene.player;
            scene.airborne();
            player.fallDistance = FELL;
            context.assertTrue(QinggongGlide.start(player), "张不开");
            player.fallDistance = FELL;
            QinggongGlide.tick(server);
            context.assertTrue(player.fallDistance == 0, "滑翔中没清摔落距离");
            player.setOnGround(true);
            QinggongGlide.tick(server);
            context.assertTrue(!QinggongGlide.running(player), "落地了还在滑");
            scene.airborne();
            player.fallDistance = FELL;
            context.assertTrue(QinggongGlide.start(player), "再张不开");
            QinggongGlide.stop(player);
            context.assertTrue(!QinggongGlide.running(player), "松键没收");
        }
        context.succeed();
    }
}

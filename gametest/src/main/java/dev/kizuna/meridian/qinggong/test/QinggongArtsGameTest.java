package dev.kizuna.meridian.qinggong.test;

import com.mojang.authlib.GameProfile;
import dev.kizuna.meridian.qinggong.QinggongAirStep;
import dev.kizuna.meridian.qinggong.QinggongArt;
import dev.kizuna.meridian.qinggong.QinggongArtConfig;
import dev.kizuna.meridian.qinggong.QinggongArts;
import dev.kizuna.meridian.qinggong.QinggongBurden;
import dev.kizuna.meridian.qinggong.QinggongScrollItem;
import dev.kizuna.meridian.qinggong.QinggongScrolls;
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
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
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
    /** 背包里塞满一组石头（128 千克）：负重附属判「重载」，倍率超过禁用门槛。 */
    private static final int HEAVY_STONES = 64;
    private static final int HEAVY_SLOT = 9;
    /** 负重附属每 5 tick 才重算一次，放进或拿走石头后等这么久再看。 */
    private static final int BURDEN_SETTLE_TICKS = 12;
    /** 水池：相对 y = 2 是水面那一格，x 1..3、z 2；墙在 x = 4，水面以上两格高。 */
    private static final int POOL_Y = 2;
    private static final int POOL_FROM_X = 1;
    private static final int POOL_TO_X = 3;
    private static final int POOL_WALL_X = 4;
    /** 站在水面碰撞层上时脚的高度（水面层 15/16 格）。 */
    private static final double ON_SURFACE_Y = POOL_Y + 15.0 / 16;
    /** 离墙远的位置（人右缘离墙两格多）和贴墙的位置（离墙不到 0.2 格）。 */
    private static final double FAR_FROM_WALL_X = 1.5;
    private static final double NEAR_WALL_X = 3.5;
    /** 2 格落差着水约 0.5 格/tick，照原版不摔；20 格落差约 1.5 格/tick，超过门槛。 */
    private static final double GENTLE_DROP = 2;
    private static final double HARD_DROP = 20;
    /** 箱子表每张抽这么多次：12% 的池子抽 400 次一次不中的概率小到可以忽略。 */
    private static final int LOOT_ROLLS = 400;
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
                    QinggongPackets.KNOWN.id(),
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

    @GameTest(maxTicks = TIMEOUT)
    public void heavyBurdenBlocksWaterRunAirStepAndGlide(GameTestHelper context) {
        // 背一组石头到「重载」：水上漂没有许可、踏空和滑翔都做不出，也不扣真元；放下石头后三样都回来。
        var scene = new Scene(context).trueQi(PLENTY_QI).learn(QinggongArt.WATER_RUN).learn(QinggongArt.AIR_STEP)
                .learn(QinggongArt.GLIDE);
        BlockPos surface = pool(context);
        scene.player.getInventory().setItem(HEAVY_SLOT, new ItemStack(Items.STONE, HEAVY_STONES));
        context.runAtTickTime(BURDEN_SETTLE_TICKS, () -> {
            var player = scene.player;
            context.assertTrue(QinggongBurden.blocked(QinggongBurden.multiplier(player)),
                    "一组石头还没到禁用门槛：" + QinggongBurden.multiplier(player));
            double before = scene.qi();
            context.assertTrue(!onWater(scene, surface), "重载还能水上漂");
            scene.airborne();
            context.assertTrue(!QinggongAirStep.step(player, START_TICK), "重载还能踏空");
            player.fallDistance = FELL;
            context.assertTrue(!QinggongGlide.start(player), "重载还能滑翔");
            context.assertTrue(Math.abs(scene.qi() - before) < EPSILON, "做不出却扣了真元");
            player.getInventory().setItem(HEAVY_SLOT, ItemStack.EMPTY);
        });
        context.runAtTickTime(BURDEN_SETTLE_TICKS * 2, () -> {
            try (scene) {
                var player = scene.player;
                context.assertTrue(onWater(scene, surface), "放下石头还不能水上漂");
                scene.airborne();
                context.assertTrue(QinggongAirStep.step(player, START_TICK), "放下石头还不能踏空");
                scene.airborne();
                player.fallDistance = FELL;
                context.assertTrue(QinggongGlide.start(player), "放下石头还不能滑翔");
            }
            context.succeed();
        });
    }

    @GameTest(maxTicks = TIMEOUT)
    public void waterRunGivesWayToClimbingNearAWall(GameTestHelper context) {
        // 同一个轻功键：离墙两格水面托人；挪到离墙不到半格，水面不托，让给爬墙。
        try (var scene = new Scene(context).trueQi(PLENTY_QI).learn(QinggongArt.WATER_RUN)) {
            BlockPos surface = pool(context);
            for (int y = POOL_Y + 1; y <= POOL_Y + 2; y++) {
                context.setBlock(new BlockPos(POOL_WALL_X, y, 2), Blocks.STONE);
            }
            standAt(scene, FAR_FROM_WALL_X);
            context.assertTrue(onWater(scene, surface), "离墙两格水面不托人");
            standAt(scene, NEAR_WALL_X);
            context.assertTrue(!onWater(scene, surface), "贴着墙水面还托人，抢了爬墙的键");
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void waterLandingIsSoftUnlessFallingTooFast(GameTestHelper context) {
        // 水上漂着水：落差小照原版落水不摔（摔落清零）；落差大到着水速度超门槛照落地算；松了键不归水上漂管。
        try (var scene = new Scene(context).trueQi(PLENTY_QI).learn(QinggongArt.WATER_RUN)) {
            BlockPos surface = pool(context);
            standAt(scene, FAR_FROM_WALL_X);
            context.assertTrue(onWater(scene, surface), "水面不托人，测不了着水");
            double threshold = QinggongArtConfig.get().waterRunHardLandingSpeed();
            context.assertTrue(QinggongWaterRun.impactSpeed(GENTLE_DROP) < threshold
                    && QinggongWaterRun.impactSpeed(HARD_DROP) > threshold, "落差折速度不对："
                    + QinggongWaterRun.impactSpeed(GENTLE_DROP) + " / " + QinggongWaterRun.impactSpeed(HARD_DROP));
            scene.player.fallDistance = GENTLE_DROP;
            QinggongWaterRun.landing(scene.player, surface);
            context.assertTrue(scene.player.fallDistance == 0, "小落差着水还要摔");
            scene.player.fallDistance = HARD_DROP;
            QinggongWaterRun.landing(scene.player, surface);
            context.assertTrue(scene.player.fallDistance == HARD_DROP, "大落差着水没照落地算");
            QinggongWaterRun.holdKey(scene.player, false /* held */);
            scene.player.fallDistance = GENTLE_DROP;
            QinggongWaterRun.landing(scene.player, surface);
            context.assertTrue(scene.player.fallDistance == GENTLE_DROP, "没在水上漂也被水上漂清了摔落");
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void scrollTeachesItsArtOnceAndIsNotConsumed(GameTestHelper context) {
        // 右键卷轴：学会这一套、告诉客户端（带着刚学会的那套；进服同步那份不算）、卷轴还在手上；再读只说已经会了。
        try (var scene = new Scene(context).trueQi(PLENTY_QI)) {
            var player = scene.player;
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(QinggongScrolls.item(QinggongArt.GLIDE)));
            player.getMainHandItem().use(context.getLevel(), player, InteractionHand.MAIN_HAND);
            context.assertTrue(QinggongArts.learned(player).contains(QinggongArt.GLIDE), "读了卷轴没学会");
            context.assertTrue(player.getMainHandItem().is(QinggongScrolls.item(QinggongArt.GLIDE))
                    && player.getMainHandItem().getCount() == 1, "卷轴被用掉了");
            var known = scene.connection.packets().stream()
                    .filter(ClientboundCustomPayloadPacket.class::isInstance)
                    .map(packet -> ((ClientboundCustomPayloadPacket) packet).payload())
                    .filter(QinggongPackets.Known.class::isInstance).map(QinggongPackets.Known.class::cast)
                    .filter(payload -> !payload.fresh().isEmpty()).toList();
            context.assertTrue(known.size() == 1 && known.get(0).arts().equals(List.of(QinggongArt.GLIDE.id()))
                    && known.get(0).fresh().equals(QinggongArt.GLIDE.id()), "学会没告诉客户端：" + known);
            var again = QinggongScrollItem.read(player, QinggongArt.GLIDE);
            context.assertTrue(again.getContents() instanceof TranslatableContents contents
                    && contents.getKey().equals("message.meridian_qinggong.scroll_known"), "再读没说已经会了：" + again);
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void scrollsTurnUpInTheirOwnChestsOnly(GameTestHelper context) {
        // 每套的卷轴只出在它那几张箱子表里：各抽一张它的表必出过，沙漠神殿（谁的都不是）从不出。
        for (QinggongArt art : QinggongArt.values()) {
            var table = QinggongScrolls.CHESTS.get(art).iterator().next();
            context.assertTrue(rolls(context, table, art) > 0, art + " 的卷轴在 " + table + " 抽了 " + LOOT_ROLLS + " 次没出");
            var desert = Identifier.withDefaultNamespace("chests/desert_pyramid");
            context.assertTrue(rolls(context, desert, art) == 0, art + " 的卷轴出现在沙漠神殿");
        }
        context.succeed();
    }

    private static int rolls(GameTestHelper context, Identifier tableId, QinggongArt art) {
        // 用固定种子逐次抽，数这套卷轴出了几张。
        var level = context.getLevel();
        LootTable table = level.getServer().reloadableRegistries()
                .getLootTable(ResourceKey.create(Registries.LOOT_TABLE, tableId));
        LootParams params = new LootParams.Builder(level)
                .withParameter(LootContextParams.ORIGIN, context.absoluteVec(Vec3.ZERO))
                .create(LootContextParamSets.CHEST);
        int found = 0;
        for (long seed = 0; seed < LOOT_ROLLS; seed++) {
            for (ItemStack stack : table.getRandomItems(params, seed)) {
                if (stack.is(QinggongScrolls.item(art))) {
                    found++;
                }
            }
        }
        return found;
    }

    private static BlockPos pool(GameTestHelper context) {
        // 一排三格深一格的水，返回中间那格水面的绝对坐标。
        for (int x = POOL_FROM_X; x <= POOL_TO_X; x++) {
            context.setBlock(new BlockPos(x, POOL_Y - 1, 2), Blocks.STONE);
            context.setBlock(new BlockPos(x, POOL_Y, 2), Blocks.WATER);
        }
        return context.absolutePos(new BlockPos(2, POOL_Y, 2));
    }

    private static void standAt(Scene scene, double x) {
        // 站到水面碰撞层上，面朝东（墙那边）。
        Vec3 spot = scene.context.absoluteVec(new Vec3(x, ON_SURFACE_Y, 2.5));
        scene.player.teleportTo(scene.context.getLevel(), spot.x, spot.y, spot.z, Set.of(), FACE_EAST_YAW, 0, false);
    }

    private static boolean onWater(Scene scene, BlockPos surface) {
        // 按住轻功键、立刻重核许可和离墙远近，再问水面托不托。
        QinggongWaterRun.holdKey(scene.player, true /* held */);
        QinggongWaterRun.evaluateNow(scene.player);
        return QinggongWaterRun.standsOnWater(scene.player, scene.context.getLevel(), surface);
    }
}

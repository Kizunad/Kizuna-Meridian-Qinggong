package dev.kizuna.meridian.qinggong.test;

import com.mojang.authlib.GameProfile;
import dev.kizuna.meridian.qinggong.QinggongBody;
import dev.kizuna.meridian.qinggong.QinggongClimb;
import dev.kizuna.playeranimation.server.ClimbAnimationOverrides;
import dev.kizuna.meridian.qinggong.QinggongConfig;
import dev.kizuna.meridian.qinggong.QinggongEffects;
import dev.kizuna.meridian.qinggong.QinggongFitness;
import dev.kizuna.meridian.qinggong.QinggongPackets;
import dev.kizuna.meridian.qinggong.QinggongRules;
import dev.kizuna.meridian.qinggong.QinggongServer;
import dev.kizuna.meridian.qinggong.QinggongStamina;
import dev.kizuna.meridian.technique.fabric.testing.RecordingConnection;
import dev.kizuna.meridian.technique.fabric.testing.TestPlayers;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;

/** 轻功的服务端核对：效果、墙、体力、松键挂墙、蹬墙方向与冷却。各用例同步推进 tick，不依赖真实时间。 */
public final class QinggongGameTest {
    private static final int TIMEOUT = 200;
    /** 墙面在玩家东侧（+X）。玩家贴着它站，视线朝东。 */
    private static final double FLUSH_X = 3.69;
    private static final float FACE_EAST_YAW = -90;
    private static final int EFFECT_TICKS = 6000;
    private static final long START_TICK = 1000;
    private static final double EPSILON = 1.0E-6;

    /** 带墙的场地和已登录、站在墙边的玩家。 */
    private static final class Scene implements AutoCloseable {
        final GameTestHelper context;
        final ServerPlayer player;
        final RecordingConnection connection;

        Scene(GameTestHelper context, boolean withEffect, boolean withWall) {
            this.context = context;
            var world = context.getLevel();
            // 地板与墙：东侧 x=4 一列石墙，高 9 格。
            for (int x = 0; x <= 6; x++) {
                for (int z = 0; z <= 6; z++) {
                    context.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
                }
            }
            if (withWall) {
                for (int y = 2; y <= 10; y++) {
                    context.setBlock(new BlockPos(4, y, 3), Blocks.STONE);
                }
            }
            var uuid = UUID.randomUUID();
            var profile = new GameProfile(uuid, "qg_" + uuid.toString().substring(0, 8));
            player = new ServerPlayer(world.getServer(), world, profile, ClientInformation.createDefault());
            connection = new RecordingConnection(List.of(QinggongPackets.ENDED.id(),
                    Identifier.parse("kizuna_players_animation:play"), Identifier.parse("kizuna_players_animation:stop"),
                    Identifier.parse("meridian:body_view")));
            TestPlayers.logIn(player, connection);
            player.setGameMode(GameType.SURVIVAL);
            player.setNoGravity(true /* noGravity */);
            Vec3 spot = context.absoluteVec(new Vec3(FLUSH_X, 3, 3.5));
            player.teleportTo(world, spot.x, spot.y, spot.z, java.util.Set.of(), FACE_EAST_YAW, 0, false);
            if (withEffect) {
                player.addEffect(new MobEffectInstance(QinggongEffects.qinggong(), EFFECT_TICKS));
            }
        }

        double available() {
            return QinggongStamina.availableJoules(player).orElseThrow(() -> new AssertionError("读不到身体"));
        }

        void drain() {
            // 先大笔后小笔地付，直到连最小一档（比一次蹬墙、一段攀爬都小）也付不起。
            for (double ratio : DRAIN_RATIOS) {
                while (QinggongStamina.pay(player, ratio) == QinggongStamina.Payment.PAID) {
                    // 这一档付到付不起为止。
                }
            }
        }

        void tick(int ticks) {
            // 同步推进服务端的轻功逻辑；不等真实 tick。
            for (int i = 0; i < ticks; i++) {
                QinggongServer.tick(context.getLevel().getServer());
            }
        }

        boolean ended(boolean tired) {
            return connection.packets().stream()
                    .filter(ClientboundCustomPayloadPacket.class::isInstance)
                    .map(packet -> ((ClientboundCustomPayloadPacket) packet).payload())
                    .anyMatch(payload -> payload instanceof QinggongPackets.Ended ended && ended.tired() == tired);
        }

        @Override
        public void close() {
            QinggongServer.forget(player.getUUID());
            connection.disconnectFromClient();
        }
    }

    private static final double[] DRAIN_RATIOS = {0.2, 0.05, 0.01, 0.002, 0.0005};

    @GameTest(maxTicks = TIMEOUT)
    public void withoutTheEffectNothingHappens(GameTestHelper context) {
        // 没有轻功效果：按键不触发爬墙，也不扣体力、不提示。
        try (var scene = new Scene(context, false, true)) {
            double before = scene.available();
            var payer = QinggongStamina.of(scene.player);
            context.assertTrue(!QinggongServer.climb(scene.player, payer), "没有效果也爬上了墙");
            context.assertTrue(!QinggongServer.engaged(scene.player), "没有效果却进入了贴墙");
            context.assertTrue(!QinggongServer.kick(scene.player, payer, START_TICK), "没有效果也蹬了墙");
            context.assertTrue(Math.abs(scene.available() - before) < EPSILON, "没有效果也扣了体力");
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void wallClimbPlaysItsOwnClipNotTheLadderOne(GameTestHelper context) {
        // 贴墙时 PA 选的是轻功自己的攀墙剪辑，不是梯子的 climb；没贴墙时回到原版选择。
        try (var scene = new Scene(context, true, true)) {
            var payer = QinggongStamina.of(scene.player);
            context.assertTrue("climb".equals(ClimbAnimationOverrides.clip(scene.player)), "没贴墙时不该覆盖");
            context.assertTrue(QinggongServer.climb(scene.player, payer), "没爬上去");
            context.assertTrue("qinggong_wall_climb".equals(ClimbAnimationOverrides.clip(scene.player)),
                    "贴墙时没有用轻功自己的攀墙剪辑：" + ClimbAnimationOverrides.clip(scene.player));
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void nonPlayerEntityCanClimbAndKickThroughTheServerEntry(GameTestHelper context) {
        // 非玩家实体（挣脱束缚的开脉生物）走同一个服务端入口：要有效果、旁边有墙、体力够；服务端替它抬位移。
        try (var scene = new Scene(context, true, true)) {
            Mob mob = context.spawn(EntityTypes.ZOMBIE, new BlockPos(3, 2, 3));
            Vec3 spot = context.absoluteVec(new Vec3(FLUSH_X, 3, 3.5));
            mob.snapTo(spot.x, spot.y, spot.z, FACE_EAST_YAW, 0);
            mob.setNoGravity(true /* noGravity */);
            QinggongBody tireless = new QinggongBody() {
                @Override
                public QinggongStamina.Payment pay(double capacityRatio) {
                    return QinggongStamina.Payment.PAID;
                }

                @Override
                public QinggongFitness fitness() {
                    return QinggongFitness.NEUTRAL;
                }
            };
            context.assertTrue(!QinggongServer.climb(mob, tireless), "没有效果的生物也爬了");
            mob.addEffect(new MobEffectInstance(QinggongEffects.qinggong(), EFFECT_TICKS));
            context.assertTrue(QinggongServer.climb(mob, tireless), "有效果、贴墙、体力够，生物却没爬上去");
            // Scene.tick 只推进服务端轻功逻辑、不跑实体移动，所以看服务端给的位移而不是位置。
            scene.tick(1);
            context.assertTrue(mob.getDeltaMovement().y > 0, "服务端没有替生物抬位移：" + mob.getDeltaMovement());
            context.assertTrue(QinggongServer.kick(mob, tireless, START_TICK), "生物贴墙却蹬不出去");
            context.assertTrue(mob.getDeltaMovement().x < -0.1, "生物蹬墙没有离开墙：" + mob.getDeltaMovement());
            QinggongServer.forget(mob.getUUID());
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void needsAWallBesideThePlayer(GameTestHelper context) {
        // 有效果但旁边没有墙：不起手，也不扣体力。
        try (var scene = new Scene(context, true, false)) {
            double before = scene.available();
            var payer = QinggongStamina.of(scene.player);
            context.assertTrue(!QinggongServer.climb(scene.player, payer), "没有墙也爬了");
            context.assertTrue(Math.abs(scene.available() - before) < EPSILON, "没有墙却扣了体力");
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void climbingCostsStaminaOnly(GameTestHelper context) {
        // 有效果有墙：贴上墙，原版视作可攀爬；爬一阵体力按做功减少，HP 不动。
        try (var scene = new Scene(context, true, true)) {
            float health = scene.player.getHealth();
            double before = scene.available();
            var payer = QinggongStamina.of(scene.player);
            context.assertTrue(QinggongServer.climb(scene.player, payer), "有效果有墙却没爬上去");
            context.assertTrue(scene.player.onClimbable(), "贴墙中原版不认可攀爬");
            context.assertTrue(QinggongClimb.serverWall(scene.player.getUUID()) != null, "没记下墙的方向");
            scene.tick(40);
            double spent = before - scene.available();
            context.assertTrue(spent > 0, "爬墙没有耗体力");
            context.assertTrue(QinggongServer.engaged(scene.player), "爬墙中途掉下来了");
            context.assertTrue(scene.player.getHealth() == health, "爬墙扣了血");
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void exhaustedStaminaDropsThePlayerWithoutHurting(GameTestHelper context) {
        // 体力耗尽：贴墙结束并通知客户端「体力不够」，不扣 HP；之后再按也起不了手。
        try (var scene = new Scene(context, true, true)) {
            float health = scene.player.getHealth();
            var payer = QinggongStamina.of(scene.player);
            context.assertTrue(QinggongServer.climb(scene.player, payer), "没爬上去");
            // 先把体力抽干。
            scene.drain();
            scene.tick(QinggongRules.PAY_INTERVAL_TICKS + 1);
            context.assertTrue(!QinggongServer.engaged(scene.player), "没体力了还挂在墙上");
            context.assertTrue(scene.ended(true), "没有通知客户端体力不够");
            context.assertTrue(!QinggongServer.climb(scene.player, payer), "没体力还能重新起手");
            context.assertTrue(scene.player.getHealth() == health, "体力不够时扣了血");
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void releasingHangsThenDropsWhenTheLimitIsUp(GameTestHelper context) {
        // 松开：挂在墙上不掉，到限时就放手；再按重新计。
        try (var scene = new Scene(context, true, true)) {
            var payer = QinggongStamina.of(scene.player);
            context.assertTrue(QinggongServer.climb(scene.player, payer), "没爬上去");
            QinggongServer.hang(scene.player);
            scene.tick(QinggongConfig.get().hangTicks() - 2);
            context.assertTrue(QinggongServer.engaged(scene.player), "限时没到就掉下来了");
            // 再按一次：计时重来。
            context.assertTrue(QinggongServer.climb(scene.player, payer), "挂墙时重新按住没生效");
            QinggongServer.hang(scene.player);
            // 疲劳会让臂耐力比值略降，挂墙限时随之变化；所以只验「过了半程还在、放宽到两倍必掉」。
            scene.tick(QinggongConfig.get().hangTicks() / 2);
            context.assertTrue(QinggongServer.engaged(scene.player), "重新按住后计时没有重来");
            scene.tick(QinggongConfig.get().hangTicks() * 2);
            context.assertTrue(!QinggongServer.engaged(scene.player), "限时到了还挂在墙上");
            context.assertTrue(!scene.player.onClimbable(), "放手后原版仍认可攀爬");
            context.assertTrue(scene.ended(false), "放手后没通知客户端");
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void kickLeavesTheWallUpwardAndIsRateLimited(GameTestHelper context) {
        // 蹬墙：墙在东，所以速度朝西（离墙）并向上；耗体力；连发被间隔拦下。
        try (var scene = new Scene(context, true, true)) {
            var payer = QinggongStamina.of(scene.player);
            context.assertTrue(QinggongServer.climb(scene.player, payer), "没爬上去");
            double before = scene.available();
            context.assertTrue(QinggongServer.kick(scene.player, payer, START_TICK), "贴墙时蹬不出去");
            Vec3 velocity = scene.player.getDeltaMovement();
            context.assertTrue(velocity.x < -0.1, "蹬墙没有离开墙（墙在东，应向西）：" + velocity);
            context.assertTrue(Math.abs(velocity.z) < EPSILON, "蹬墙横向偏了：" + velocity);
            context.assertTrue(velocity.y > 0.3, "蹬墙没有向上：" + velocity);
            context.assertTrue(before - scene.available() > 0, "蹬墙没有耗体力");
            context.assertTrue(!QinggongServer.engaged(scene.player), "蹬墙后还挂着");
            context.assertTrue(scene.player.hurtMarked, "没有标记速度待同步给玩家");

            // 不在墙上就蹬不了；贴回去后间隔内也蹬不了。
            context.assertTrue(!QinggongServer.kick(scene.player, payer, START_TICK + 1), "不在墙上也蹬了");
            Vec3 spot = context.absoluteVec(new Vec3(FLUSH_X, 3, 3.5));
            scene.player.teleportTo(context.getLevel(), spot.x, spot.y, spot.z, java.util.Set.of(), FACE_EAST_YAW, 0, false);
            context.assertTrue(QinggongServer.climb(scene.player, payer), "第二次没爬上去");
            context.assertTrue(!QinggongServer.kick(scene.player, payer, START_TICK + 2), "间隔内连续蹬墙");
            context.assertTrue(QinggongServer.kick(scene.player, payer,
                    START_TICK + QinggongRules.KICK_COOLDOWN_TICKS), "间隔过后蹬不了");
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void kickWithoutStaminaFailsAndKeepsHanging(GameTestHelper context) {
        // 体力不够就做不出蹬墙：不扣、不伤，仍挂在墙上。
        try (var scene = new Scene(context, true, true)) {
            var payer = QinggongStamina.of(scene.player);
            context.assertTrue(QinggongServer.climb(scene.player, payer), "没爬上去");
            scene.drain();
            float health = scene.player.getHealth();
            context.assertTrue(!QinggongServer.kick(scene.player, payer, START_TICK), "没体力也蹬了");
            context.assertTrue(QinggongServer.engaged(scene.player), "蹬不出时不该放手");
            context.assertTrue(scene.player.getHealth() == health, "蹬不出时扣了血");
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void strongAndTiredBodiesClimbDifferently(GameTestHelper context) {
        // 身体素质：同一个人精力充沛与累垮后，爬速、挂墙时长、蹬墙水平与竖直速度都不同，且都不越过配置上下限。
        try (var fresh = new Scene(context, true, true); var tired = new Scene(context, true, true)) {
            QinggongFitness strong = QinggongStamina.fitness(fresh.player);
            while (QinggongStamina.pay(tired.player, 0.1) == QinggongStamina.Payment.PAID) {
                // 把另一人的腿臂累垮。
            }
            QinggongFitness weak = QinggongStamina.fitness(tired.player);
            context.assertTrue(weak.climb() < strong.climb(), "累垮的身体爬得一样快：" + weak + " vs " + strong);
            context.assertTrue(weak.hang() < strong.hang(), "累垮的身体挂得一样久：" + weak + " vs " + strong);
            context.assertTrue(weak.kickVertical() < strong.kickVertical(), "累垮的身体蹬得一样高：" + weak + " vs " + strong);
            var config = QinggongConfig.get();
            context.assertTrue(weak.climb() >= config.minimumScale() && strong.climb() <= config.maximumScale(),
                    "素质倍数越过了配置的上下限");

            // 落到实际结果：同一面墙，弱身体蹬得更低、挂得更短。
            var freshBody = QinggongStamina.of(fresh.player);
            context.assertTrue(QinggongServer.climb(fresh.player, freshBody), "强身体没爬上去");
            context.assertTrue(QinggongServer.kick(fresh.player, freshBody, START_TICK), "强身体蹬不了");
            double strongRise = fresh.player.getDeltaMovement().y;
            context.assertTrue(strongRise > config.kickVertical() * weak.kickVertical(), "强身体没有比弱身体蹬得高");
        }
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void networkInputIsCheckedByTheServer(GameTestHelper context) {
        // 经真实载荷入口：没效果的玩家发 HOLD 不会贴墙；有效果才行。
        try (var scene = new Scene(context, false, true)) {
            send(scene, QinggongPackets.Action.HOLD);
            context.assertTrue(!QinggongServer.engaged(scene.player), "没有效果，伪造按键也贴上了墙");
            scene.player.addEffect(new MobEffectInstance(QinggongEffects.qinggong(), EFFECT_TICKS));
            send(scene, QinggongPackets.Action.HOLD);
            context.assertTrue(QinggongServer.engaged(scene.player), "有效果的按键没有生效");
            send(scene, QinggongPackets.Action.RELEASE);
            context.assertTrue(QinggongServer.engaged(scene.player), "松键后应当挂墙");
        }
        context.succeed();
    }

    private static void send(Scene scene, QinggongPackets.Action action) {
        // 走正式的服务端接收器，和真实客户端发包同一入口。
        scene.player.connection.handleCustomPayload(new net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket(
                new QinggongPackets.Input(action)));
    }
}

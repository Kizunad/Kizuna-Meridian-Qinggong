package dev.kizuna.meridian.qinggong.clienttest;

import com.mojang.authlib.GameProfile;
import dev.kizuna.meridian.qinggong.QinggongEffects;
import dev.kizuna.meridian.qinggong.QinggongPackets;
import dev.kizuna.meridian.qinggong.QinggongRules;
import dev.kizuna.meridian.qinggong.QinggongServer;
import dev.kizuna.meridian.qinggong.QinggongStamina;
import dev.kizuna.meridian.technique.fabric.testing.RecordingConnection;
import dev.kizuna.meridian.technique.fabric.testing.TestPlayers;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.UUID;

/**
 * 轻功连拍，给人看：本机玩家真按住轻功键（默认 Z）爬墙、松开挂墙、按跳跃蹬墙，第三人称从身后拍（玩家视角）；
 * 再让一个真实在线的假玩家在墙另一面做同样的事，本机玩家站远处看它（旁人视角：动作经服务端的 PA 播放同步）。
 * 截图写到运行目录 {@code screenshots/}，文件名「场景_序号」，序号按 tick 顺序。这里只断言位置变化，不判画面。
 */
public final class QinggongWallClientTest implements FabricClientGameTest {
    private static final int SETTLE_TICKS = 10;
    private static final int WALL_HEIGHT = 16;
    private static final int WALL_HALF_WIDTH = 4;
    /** 墙在玩家东侧，墙面 x = WALL_X；玩家贴着它站。 */
    private static final int WALL_X = 3;
    private static final double FLUSH_OFFSET = 0.31;
    private static final float FACE_EAST = -90;
    private static final float FACE_WEST = 90;
    /** 墙厚两格（fill 含两端），东面在 WALL_X + 2。 */
    private static final int WALL_EAST_FACE = WALL_X + 2;
    /** 旁人站在墙东面这么远，假玩家爬 4 格也在画面里。 */
    private static final int VIEWER_DISTANCE = 6;
    /** 原版俯仰角负值是抬头；微微抬头，让假玩家爬到顶时仍在画面里。 */
    private static final float VIEWER_PITCH = -10;
    private static final int CLIMB_TICKS = 50;
    private static final int HANG_TICKS = 24;
    private static final int KICK_TICKS = 28;
    private static final int SHOT_EVERY = 2;
    private static final int KEY_HOLD_TICKS = 2;
    private static final int EFFECT_SECONDS = 600;
    private static final double MINIMUM_RISE = 2.0;
    private static final double CLIMB_PER_TICK = 0.08;
    /** 原版空中运动：每 tick 竖直先减重力再乘阻力，水平乘空气摩擦。 */
    private static final double GRAVITY = 0.08;
    private static final double VERTICAL_DRAG = 0.98;
    private static final double AIR_FRICTION = 0.91;

    private int shots;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!ClientScenes.selected(ClientScenes.WALL)) {
            return;
        }
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            int surface = world.getServer().computeOnServer(
                    server -> server.overworld().getHeight(Heightmap.Types.MOTION_BLOCKING, 0, 0));
            BlockPos origin = new BlockPos(0, surface, 0);
            prepareStage(context, world, origin);
            playerView(context, world, origin);
            bystanderView(context, world, origin);
        }
    }

    private void prepareStage(ClientGameTestContext context, TestSingleplayerContext world, BlockPos origin) {
        // 正午晴天，藏界面，清出场地，立一堵厚两格的石墙（两面都能贴）。
        world.getServer().runCommand("time set noon");
        world.getServer().runCommand("gamerule advance_time false");
        world.getServer().runCommand("weather clear");
        context.runOnClient(client -> {
            if (!client.gui.hud.isHidden()) {
                client.gui.hud.toggle();
            }
        });
        BlockPos from = origin.offset(-12, 0, -12);
        BlockPos to = origin.offset(12, WALL_HEIGHT + 4, 12);
        world.getServer().runCommand("fill " + at(from) + " " + at(to) + " air");
        world.getServer().runCommand("fill " + at(from.below()) + " " + at(to.atY(origin.getY() - 1)) + " grass_block");
        BlockPos wallFrom = origin.offset(WALL_X, 0, -WALL_HALF_WIDTH);
        BlockPos wallTo = origin.offset(WALL_X + 1, WALL_HEIGHT, WALL_HALF_WIDTH);
        world.getServer().runCommand("fill " + at(wallFrom) + " " + at(wallTo) + " stone");
        AABB area = new AABB(Vec3.atLowerCornerOf(from), Vec3.atLowerCornerOf(to.offset(1, 1, 1)));
        world.getServer().runOnServer(server -> server.overworld()
                .getEntities((Entity) null, area, entity -> !(entity instanceof Player))
                .forEach(Entity::discard));
    }

    /** 玩家视角：真按键，第三人称从身后拍。 */
    private void playerView(ClientGameTestContext context, TestSingleplayerContext world, BlockPos origin) {
        // 站到墙边，朝墙，给轻功效果；原版命令给，和玩家自己用药或管理员输入同一入口。
        Vec3 feet = Vec3.atLowerCornerOf(origin).add(WALL_X - FLUSH_OFFSET, 0, 0.5);
        world.getServer().runCommand(String.format("tp @a %.3f %.3f %.3f %.2f 0", feet.x, feet.y, feet.z, FACE_EAST));
        world.getServer().runCommand("gamemode survival @a");
        world.getServer().runCommand("effect give @a meridian_qinggong:qinggong " + EFFECT_SECONDS + " 0 true");
        context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
        settle(context, world);
        double startY = playerY(context);

        shoot(context, "player_00_before");
        // 按住轻功键爬墙。
        context.getInput().holdKey(GLFW.GLFW_KEY_Z);
        for (int tick = 1; tick <= CLIMB_TICKS; tick++) {
            context.waitTick();
            if (tick % SHOT_EVERY == 0) {
                shoot(context, "player_climb_" + tick);
            }
        }
        double climbedY = playerY(context);
        check(climbedY - startY >= MINIMUM_RISE, "按住轻功键没有爬上去：" + startY + " → " + climbedY);

        // 松开：停在墙上。
        context.getInput().releaseKey(GLFW.GLFW_KEY_Z);
        for (int tick = 1; tick <= HANG_TICKS; tick++) {
            context.waitTick();
            if (tick % (SHOT_EVERY * 2) == 0) {
                shoot(context, "player_hang_" + tick);
            }
        }
        double hangY = playerY(context);
        check(Math.abs(hangY - climbedY) < 0.5, "松开后没有挂住：" + climbedY + " → " + hangY);

        // 再按跳跃蹬墙：向西离开墙，向上。
        double beforeX = playerX(context);
        // 跳跃键要按住够一个客户端 tick，客户端才看得到按下的沿；一闪而过会漏。
        context.getInput().holdKey(GLFW.GLFW_KEY_SPACE);
        context.waitTicks(KEY_HOLD_TICKS);
        context.getInput().releaseKey(GLFW.GLFW_KEY_SPACE);
        for (int tick = 1; tick <= KICK_TICKS; tick++) {
            context.waitTick();
            shoot(context, "player_kick_" + tick);
        }
        double afterX = playerX(context);
        check(afterX < beforeX - 0.5, "蹬墙没有离开墙（墙在东）：" + beforeX + " → " + afterX);
    }

    /** 旁人视角：墙另一面的假玩家在服务端做同样的事，本机玩家站远处看。 */
    private void bystanderView(ClientGameTestContext context, TestSingleplayerContext world, BlockPos origin) {
        // 假玩家贴在墙东面，朝西；本机玩家站在东侧远处朝西看它。
        Vec3 spot = Vec3.atLowerCornerOf(origin).add(WALL_EAST_FACE + FLUSH_OFFSET, 0, 0.5);
        Vec3 viewer = Vec3.atLowerCornerOf(origin).add(WALL_EAST_FACE + VIEWER_DISTANCE, 0, 0.5);
        ServerPlayer[] fake = new ServerPlayer[1];
        world.getServer().runOnServer(server -> {
            var level = server.overworld();
            var uuid = UUID.randomUUID();
            var profile = new GameProfile(uuid, "wall_" + uuid.toString().substring(0, 8));
            fake[0] = new ServerPlayer(server, level, profile, ClientInformation.createDefault());
            // 人体宿主要求连接收得到 body_view，否则把这具身体暂停，体力付不了，轻功一步也起不了手。
            TestPlayers.logIn(fake[0], new RecordingConnection(List.of(QinggongPackets.ENDED.id(),
                    Identifier.parse("kizuna_players_animation:play"),
                    Identifier.parse("kizuna_players_animation:stop"), Identifier.parse("meridian:body_view"))));
            fake[0].setGameMode(GameType.SURVIVAL);
            fake[0].setNoGravity(true /* noGravity */);
            fake[0].teleportTo(level, spot.x, spot.y, spot.z, java.util.Set.of(), FACE_WEST, 0, false);
            fake[0].addEffect(new MobEffectInstance(QinggongEffects.qinggong(), EFFECT_SECONDS * 20));
        });
        // 本机玩家经服务端接口传到远处（不靠命令选择器，免得名字对不上而人没动），略仰头让攀升的假玩家一直在画面里。
        UUID viewerId = context.computeOnClient(client -> client.player.getUUID());
        world.getServer().runOnServer(server -> {
            ServerPlayer local = server.getPlayerList().getPlayer(viewerId);
            local.setGameMode(GameType.CREATIVE);
            local.teleportTo(server.overworld(), viewer.x, viewer.y, viewer.z, java.util.Set.of(), FACE_WEST,
                    VIEWER_PITCH, false);
        });
        context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
        settle(context, world);
        // 先确认镜头真在墙东、且客户端真有这个假玩家的实体，免得又录出一堵空墙。
        check(playerX(context) > spot.x + 1, "本机玩家没到墙东侧远处：" + playerX(context));
        UUID fakeId = fake[0].getUUID();
        check(world.getServer().computeOnServer(server -> server.overworld()
                        .getBlockState(fake[0].blockPosition()).isAir()),
                "假玩家埋进墙里了，旁人视角会看不见它：" + spot);
        check(context.computeOnClient(client -> client.level.getPlayerByUUID(fakeId) != null),
                "客户端没有收到假玩家的实体，旁人视角会是空画面");
        shoot(context, "bystander_00_before");

        // 假玩家爬：服务端每 tick 按爬速抬它的位置（真人是客户端抬，这里替身代抬），PA 据位移播攀爬。
        boolean climbing = world.getServer().computeOnServer(server ->
                QinggongServer.climb(fake[0], QinggongStamina.of(fake[0])));
        check(climbing, "假玩家起手爬墙被服务端拒了");
        for (int tick = 1; tick <= CLIMB_TICKS; tick++) {
            world.getServer().runOnServer(server -> fake[0].teleportTo(server.overworld(), fake[0].getX(),
                    fake[0].getY() + CLIMB_PER_TICK, fake[0].getZ(), java.util.Set.of(), FACE_WEST, 0, false));
            context.waitTick();
            if (tick % SHOT_EVERY == 0) {
                shoot(context, "bystander_climb_" + tick);
            }
        }
        // 松开挂住，再蹬墙。
        world.getServer().runOnServer(server -> QinggongServer.hang(fake[0]));
        for (int tick = 1; tick <= HANG_TICKS; tick++) {
            context.waitTick();
            if (tick % (SHOT_EVERY * 2) == 0) {
                shoot(context, "bystander_hang_" + tick);
            }
        }
        check(world.getServer().computeOnServer(server -> QinggongServer.engaged(fake[0])),
                "假玩家挂墙途中就掉了，蹬不了墙");
        double wallX = fake[0].getX();
        boolean kicked = world.getServer().computeOnServer(server ->
                QinggongServer.kick(fake[0], QinggongStamina.of(fake[0]), server.overworld().getGameTime()));
        check(kicked, "假玩家蹬墙没蹬出来（服务端拒了）");
        // 蹬墙只写速度；真人由自己的客户端按速度走，假玩家没有客户端，服务端也不替玩家积分速度，
        // 所以这里照原版空中运动替它逐 tick 走（同爬墙的替身代抬），落地即停。
        Vec3[] velocity = {world.getServer().computeOnServer(server -> fake[0].getDeltaMovement())};
        for (int tick = 1; tick <= KICK_TICKS; tick++) {
            world.getServer().runOnServer(server -> {
                Vec3 v = velocity[0];
                double y = Math.max(spot.y, fake[0].getY() + v.y);
                fake[0].teleportTo(server.overworld(), fake[0].getX() + v.x, y, fake[0].getZ() + v.z,
                        java.util.Set.of(), FACE_WEST, 0, false);
                velocity[0] = y <= spot.y ? Vec3.ZERO
                        : new Vec3(v.x * AIR_FRICTION, (v.y - GRAVITY) * VERTICAL_DRAG, v.z * AIR_FRICTION);
            });
            context.waitTick();
            shoot(context, "bystander_kick_" + tick);
        }
        double kickedX = world.getServer().computeOnServer(server -> fake[0].getX());
        check(kickedX > wallX + 0.5, "假玩家蹬墙没有离开墙（墙在西）：" + wallX + " → " + kickedX);
        world.getServer().runOnServer(server -> QinggongServer.forget(fake[0].getUUID()));
    }

    private void settle(ClientGameTestContext context, TestSingleplayerContext world) {
        // 等服务端结果同步到客户端，再等区块网格重建。
        context.waitTicks(SETTLE_TICKS);
        world.getConnection().waitForChunksRender();
    }

    private void shoot(ClientGameTestContext context, String name) {
        // 命令回显会挡画面，拍之前清掉；文件名带全局序号，排序即时间顺序。
        context.runOnClient(client -> client.gui.hud.getChat().clearMessages(false));
        context.takeScreenshot(TestScreenshotOptions.of(String.format("%03d_%s", shots++, name)).disableCounterPrefix());
    }

    private static double playerY(ClientGameTestContext context) {
        return context.computeOnClient(client -> client.player.getY());
    }

    private static double playerX(ClientGameTestContext context) {
        return context.computeOnClient(client -> client.player.getX());
    }

    private static String at(BlockPos pos) {
        return pos.getX() + " " + pos.getY() + " " + pos.getZ();
    }

    private static void check(boolean condition, String message) {
        // 失败抛异常，kz 把客户端测试异常判为没过。
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}

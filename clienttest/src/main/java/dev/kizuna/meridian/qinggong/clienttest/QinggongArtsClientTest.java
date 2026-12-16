package dev.kizuna.meridian.qinggong.clienttest;

import dev.kizuna.meridian.qinggong.QinggongArt;
import dev.kizuna.meridian.qinggong.QinggongArts;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * 真炁轻功实拍，给人看：本机玩家真按键做踏空二段跳（先原地跳一次作对照，旁边立一根标了高度的柱子）、
 * 水上漂（按住轻功键疾跑过水面，松开轻功键就沉）。每段按两个机位各拍一遍（侧面、侧后 45°），
 * 逐刻截帧写到运行目录 {@code screenshots/}，文件名按时间排序。
 */
public final class QinggongArtsClientTest implements FabricClientGameTest {
    private static final int SETTLE_TICKS = 10;
    /** 水上漂的许可每整秒由服务端核一次再发给本人，等够一秒多。 */
    private static final int PERMIT_TICKS = 30;
    private static final int FRAME_WIDTH = 960;
    private static final int FRAME_HEIGHT = 720;
    private static final int KEY_HOLD_TICKS = 2;
    private static final int LAND_LIMIT_TICKS = 40;
    /** 落地收势后再拍这些刻就收（不到一秒，不留站着发呆）。 */
    private static final int AFTER_LAND_TICKS = 12;
    private static final int APEX_WAIT_LIMIT = 14;
    /** 起跳后竖直速度降到这么低就算到顶，在这时踏第二步。 */
    private static final double APEX_SPEED = 0.05;
    /** 原版原地跳的顶点约 1.25 格；踏空要明显超过它。 */
    private static final double PLAIN_JUMP_APEX = 1.25;
    private static final double STEP_MARGIN = 0.4;
    private static final int RUN_TICKS = 40;
    /** 松开轻功键后还按着前进这些刻（看得出是松键才沉的），再全松拍沉下去。 */
    private static final int LET_GO_TICKS = 8;
    private static final int SINK_TICKS = 16;
    private static final double MINIMUM_RUN = 6.0;
    private static final double SURFACE_TOLERANCE = 0.2;
    private static final double SINK_DEPTH = 0.5;
    private static final double PLENTY_QI = 200;
    private static final float FACE_EAST = -90;
    /** 场地：西边空地踏空，东边一条两格深的水渠跑水。 */
    private static final int STEP_SPOT_X = -8;
    private static final int RUN_START_X = 1;
    private static final int POOL_FROM_X = 4;
    private static final int POOL_TO_X = 26;
    private static final int POOL_HALF_WIDTH = 3;
    private static final int POOL_DEPTH = 2;
    private static final int STAGE_HALF = 14;
    private static final int STAGE_EAST = 30;
    private static final int STAGE_HEIGHT = 12;
    /** 高度标杆：立在踏空点身后两格、往东错开一格（侧面看不被人挡住），一格一色（白红相间），共这么多格。 */
    private static final int POLE_BEHIND = 2;
    private static final int POLE_ASIDE = 1;
    private static final int POLE_HEIGHT = 5;
    /** 侧面机位：在标杆北边这么远、这么高，平视（踏空顶点也在画里）；侧后 45° 跟拍离人这么远。 */
    private static final double SIDE_BACK = 5.0;
    private static final double SIDE_HEIGHT = 2.4;
    private static final double SIDE_LOOK = 2.2;
    private static final double WATER_SIDE_BACK = 5.5;
    private static final double WATER_SIDE_HEIGHT = 1.4;
    private static final double WATER_LOOK = 0.4;
    private static final double CLOSE = 3.2;
    private static final double CLOSE_HEIGHT = 2.4;
    private static final double LOOK_HEIGHT = 1.0;

    private int frames;
    /** filmUntil 拍这一跳时到过的最高脚底高度。 */
    private double jumpPeak;
    private ClientCamera camera;
    private ClientCamera.Shot shot;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!ClientScenes.selected(ClientScenes.ARTS)) {
            return;
        }
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            int surface = world.getServer().computeOnServer(
                    server -> server.overworld().getHeight(Heightmap.Types.MOTION_BLOCKING, 0, 0));
            BlockPos origin = new BlockPos(0, surface, 0);
            prepareStage(context, world, origin);
            prepareBody(context, world);
            for (ClientCamera.Shot view : airStepShots(origin)) {
                withCamera(context, view, () -> airStep(context, world, origin));
            }
            for (ClientCamera.Shot view : waterRunShots(origin)) {
                withCamera(context, view, () -> waterRun(context, world, origin));
            }
        }
    }

    private void prepareStage(ClientGameTestContext context, TestSingleplayerContext world, BlockPos origin) {
        // 正午晴天，藏界面；清出场地铺草，西边立一根高度标杆，东边挖一条水渠灌满水。
        world.getServer().runCommand("time set noon");
        world.getServer().runCommand("gamerule advance_time false");
        world.getServer().runCommand("weather clear");
        context.runOnClient(client -> {
            if (!client.gui.hud.isHidden()) {
                client.gui.hud.toggle();
            }
        });
        BlockPos from = origin.offset(-STAGE_HALF, 0, -STAGE_HALF);
        BlockPos to = origin.offset(STAGE_EAST, STAGE_HEIGHT, STAGE_HALF);
        world.getServer().runCommand("fill " + at(from) + " " + at(to) + " air");
        world.getServer().runCommand("fill " + at(from.below(POOL_DEPTH + 1)) + " "
                + at(to.atY(origin.getY() - 1)) + " grass_block");
        BlockPos poolFrom = origin.offset(POOL_FROM_X, -POOL_DEPTH, -POOL_HALF_WIDTH);
        BlockPos poolTo = origin.offset(POOL_TO_X, -1, POOL_HALF_WIDTH);
        world.getServer().runCommand("fill " + at(poolFrom) + " " + at(poolTo) + " water");
        for (int level = 0; level < POLE_HEIGHT; level++) {
            String block = level % 2 == 0 ? "white_concrete" : "red_concrete";
            world.getServer().runCommand("setblock " + at(origin.offset(STEP_SPOT_X + POLE_ASIDE, level, POLE_BEHIND))
                    + " " + block);
        }
        AABB area = new AABB(Vec3.atLowerCornerOf(from), Vec3.atLowerCornerOf(to.offset(1, 1, 1)));
        world.getServer().runOnServer(server -> server.overworld()
                .getEntities((Entity) null, area, entity -> !(entity instanceof Player))
                .forEach(Entity::discard));
    }

    private void prepareBody(ClientGameTestContext context, TestSingleplayerContext world) {
        // 生存模式；开全脉、进真炁境、给足真元，学会踏空和水上漂。都走正式指令和学会入口。
        UUID id = context.computeOnClient(client -> client.player.getUUID());
        world.getServer().runCommand("gamemode survival @a");
        world.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            String name = player.getScoreboardName();
            asPlayer(player, "meridian opening complete " + name + " all");
            asPlayer(player, "meridian body realm true_qi");
            check(QinggongArts.learn(player, QinggongArt.AIR_STEP), "学不进踏空");
            check(QinggongArts.learn(player, QinggongArt.WATER_RUN), "学不进水上漂");
            check(QinggongArts.usable(player, QinggongArt.AIR_STEP), "真炁境学会了踏空却用不了");
        });
    }

    /** 踏空两个机位：正侧面定机位（人和标杆同框，两跳高低一眼看得出），侧后 45° 跟拍。 */
    private static List<ClientCamera.Shot> airStepShots(BlockPos origin) {
        double ground = origin.getY();
        // 对准标杆：原地跳在它西边一格，踏空往东前冲，起落两头都在画里。
        double x = origin.getX() + STEP_SPOT_X + POLE_ASIDE + 0.5;
        Vec3 sideEye = new Vec3(x, ground + SIDE_HEIGHT, origin.getZ() + 0.5 - SIDE_BACK);
        Vec3 sideLook = new Vec3(x, ground + SIDE_LOOK, origin.getZ() + 0.5);
        return List.of(new ClientCamera.Shot("side", feet -> sideEye, feet -> sideLook), rear45(ground));
    }

    /** 水上漂两个机位：侧面跟拍（贴近水面，看得出脚踩在水上、松键就沉），侧后 45° 跟拍。 */
    private static List<ClientCamera.Shot> waterRunShots(BlockPos origin) {
        double ground = origin.getY();
        double sideZ = origin.getZ() + 0.5 - WATER_SIDE_BACK;
        return List.of(new ClientCamera.Shot("side", feet -> new Vec3(feet.x, ground + WATER_SIDE_HEIGHT, sideZ),
                feet -> new Vec3(feet.x, ground + WATER_LOOK, feet.z)), rear45(ground));
    }

    /** 侧后 45° 跟拍：机位高度不随人起落，地面、水面一直在画里。 */
    private static ClientCamera.Shot rear45(double ground) {
        return new ClientCamera.Shot("rear45", feet -> new Vec3(feet.x - CLOSE, ground + CLOSE_HEIGHT, feet.z - CLOSE),
                feet -> feet.add(0, LOOK_HEIGHT, 0));
    }

    /** 放好机位拍一段，拍完（不管过没过）交还本人视角、拆机位。 */
    private void withCamera(ClientGameTestContext context, ClientCamera.Shot view, Runnable scene) {
        camera = ClientCamera.place(context);
        shot = view;
        try {
            scene.run();
        } finally {
            camera.remove(context);
            camera = null;
            shot = null;
        }
    }

    /** 踏空二段跳：先原地跳一次作对照，落地；再起跳，到顶时再按跳跃，比原地跳高出一截，落地收。 */
    private void airStep(ClientGameTestContext context, TestSingleplayerContext world, BlockPos origin) {
        String tag = "air_step_" + shot.name();
        stand(context, world, Vec3.atLowerCornerOf(origin).add(STEP_SPOT_X + 0.5, 0, 0.5));
        double startY = playerY(context);
        frame(context, tag + "_before");
        tapJump(context, tag + "_plain");
        check(filmUntil(context, tag + "_plain", LAND_LIMIT_TICKS), "原地跳没落地");
        // 对照跳必须是一次纯原地跳：起跳那一下不许被当成踏空。
        check(jumpPeak - startY < PLAIN_JUMP_APEX + STEP_MARGIN, "原地跳一按就踏了空：升了 " + (jumpPeak - startY));
        film(context, tag + "_plain", AFTER_LAND_TICKS);
        tapJump(context, tag + "_jump");
        int waited = 0;
        while (verticalSpeed(context) > APEX_SPEED && waited++ < APEX_WAIT_LIMIT) {
            context.waitTick();
            frame(context, tag + "_rise");
        }
        tapJump(context, tag + "_step");
        double peak = playerY(context);
        for (int tick = 1; tick <= LAND_LIMIT_TICKS && !onGround(context); tick++) {
            context.waitTick();
            frame(context, tag + "_step");
            peak = Math.max(peak, playerY(context));
        }
        check(onGround(context), "踏空后没落地");
        film(context, tag + "_land", AFTER_LAND_TICKS);
        check(peak - startY > PLAIN_JUMP_APEX + STEP_MARGIN, "踏空没有比原地跳高：升了 " + (peak - startY));
    }

    /** 水上漂：按住轻功键疾跑冲上水面跑一段，脚不沾水；先松开轻功键（还按着前进）就沉，再全松。 */
    private void waterRun(ClientGameTestContext context, TestSingleplayerContext world, BlockPos origin) {
        String tag = "water_run_" + shot.name();
        stand(context, world, Vec3.atLowerCornerOf(origin).add(RUN_START_X + 0.5, 0, 0.5));
        context.waitTicks(PERMIT_TICKS);
        double startX = playerX(context);
        double lowest = Double.MAX_VALUE;
        frame(context, tag + "_before");
        context.getInput().holdKey(GLFW.GLFW_KEY_Z);
        context.getInput().holdKey(GLFW.GLFW_KEY_W);
        context.getInput().holdKey(GLFW.GLFW_KEY_LEFT_CONTROL);
        for (int tick = 1; tick <= RUN_TICKS; tick++) {
            context.waitTick();
            frame(context, tag + "_run");
            if (playerX(context) > origin.getX() + POOL_FROM_X + 1) {
                lowest = Math.min(lowest, playerY(context));
            }
        }
        check(playerX(context) - startX > MINIMUM_RUN, "没跑上水面：" + startX + " → " + playerX(context));
        check(lowest > origin.getY() - SURFACE_TOLERANCE, "跑水途中沉下去了，最低到 " + lowest);
        context.getInput().releaseKey(GLFW.GLFW_KEY_Z);
        film(context, tag + "_letgo", LET_GO_TICKS);
        context.getInput().releaseKey(GLFW.GLFW_KEY_LEFT_CONTROL);
        context.getInput().releaseKey(GLFW.GLFW_KEY_W);
        film(context, tag + "_sink", SINK_TICKS);
        check(playerY(context) < origin.getY() - SINK_DEPTH, "松开轻功键后没有沉水：" + playerY(context));
    }

    private void stand(ClientGameTestContext context, TestSingleplayerContext world, Vec3 feet) {
        // 传到起点朝东、补满真元，等同步和区块（视角由机位管）。
        UUID id = context.computeOnClient(client -> client.player.getUUID());
        world.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            player.teleportTo(server.overworld(), feet.x, feet.y, feet.z, java.util.Set.of(), FACE_EAST, 0, false);
            player.setDeltaMovement(Vec3.ZERO);
            asPlayer(player, String.format(Locale.ROOT, "meridian qi set %s %.1f", player.getScoreboardName(),
                    PLENTY_QI));
        });
        context.waitTicks(SETTLE_TICKS);
        world.getConnection().waitForChunksRender();
    }

    private void tapJump(ClientGameTestContext context, String tag) {
        // 跳跃键按住够两刻，客户端才看得到按下的沿；按住期间照常截帧。
        context.getInput().holdKey(GLFW.GLFW_KEY_SPACE);
        film(context, tag, KEY_HOLD_TICKS);
        context.getInput().releaseKey(GLFW.GLFW_KEY_SPACE);
    }

    private void film(ClientGameTestContext context, String tag, int ticks) {
        // 走若干刻，每刻一帧。
        for (int tick = 1; tick <= ticks; tick++) {
            context.waitTick();
            frame(context, tag);
        }
    }

    private boolean filmUntil(ClientGameTestContext context, String tag, int limit) {
        // 每刻一帧，先离地再落地才算这一跳完了；到上限还没落地返回假。
        boolean left = false;
        jumpPeak = playerY(context);
        for (int tick = 1; tick <= limit; tick++) {
            context.waitTick();
            frame(context, tag);
            jumpPeak = Math.max(jumpPeak, playerY(context));
            boolean ground = onGround(context);
            if (left && ground) {
                return true;
            }
            left |= !ground;
        }
        return false;
    }

    private static boolean onGround(ClientGameTestContext context) {
        return context.computeOnClient(client -> client.player.onGround());
    }

    private void frame(ClientGameTestContext context, String name) {
        // 逐刻截一帧，不让世界多走；聊天回显清掉免得挡画面；有机位就先按人此刻的位置摆好。
        String file = String.format("arts_%04d_%s.png", frames++, name);
        context.runOnClient(client -> {
            client.gui.hud.getChat().clearMessages(false);
            if (camera != null) {
                shot.aim(client, camera);
            }
            Path path = client.gameDirectory.toPath().resolve("screenshots").resolve(file);
            path.getParent().toFile().mkdirs();
            ClientFrames.capture(client, path, FRAME_WIDTH, FRAME_HEIGHT);
        });
    }

    private static void asPlayer(ServerPlayer player, String command) {
        // 以玩家本人为来源执行正式指令（境界指令作用于来源实体）。
        var server = player.level().getServer();
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withEntity(player), command);
    }

    private static double playerY(ClientGameTestContext context) {
        return context.computeOnClient(client -> client.player.getY());
    }

    private static double playerX(ClientGameTestContext context) {
        return context.computeOnClient(client -> client.player.getX());
    }

    private static double verticalSpeed(ClientGameTestContext context) {
        return context.computeOnClient(client -> client.player.getDeltaMovement().y);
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

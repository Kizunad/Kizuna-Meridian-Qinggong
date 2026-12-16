package dev.kizuna.meridian.qinggong.clienttest;

import dev.kizuna.meridian.qinggong.QinggongArt;
import dev.kizuna.meridian.qinggong.QinggongArtConfig;
import dev.kizuna.meridian.qinggong.QinggongArts;
import dev.kizuna.meridian.qinggong.QinggongFastClimb;
import dev.kizuna.meridian.qinggong.QinggongGlide;
import dev.kizuna.meridian.qinggong.QinggongStamina;
import dev.kizuna.meridian.qinggong.QinggongWall;
import dev.kizuna.meridian.qinggong.QinggongWallRun;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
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
import java.util.function.Predicate;

/**
 * 真炁轻功实拍第二组，给人看：飞檐走壁（疾跑起跳贴着身侧的墙跑一段，再蹬开）、
 * 迅速爬墙（不服轻身散，按住轻功键快爬）、高处缓落滑翔（下落中按住跳跃，前飘落地不摔）。
 * 身后、身前两个第三人称视角各拍一遍；逐刻截帧写到 {@code screenshots/aerial_*.png}。
 */
public final class QinggongAerialClientTest implements FabricClientGameTest {
    private static final int SETTLE_TICKS = 10;
    /** 快速爬墙的许可每整秒由服务端核一次再发给本人，等够一秒多。 */
    private static final int PERMIT_TICKS = 30;
    private static final int FRAME_WIDTH = 960;
    private static final int FRAME_HEIGHT = 720;
    private static final int KEY_HOLD_TICKS = 2;
    private static final double PLENTY_QI = 200;
    private static final float FACE_EAST = -90;
    /** 贴墙站位离墙面留的缝，要小于轻功探墙的距离。 */
    private static final double FLUSH_GAP = 0.05;
    private static final double HALF_BODY = 0.3;
    /** 场地：南边一堵长墙跑壁，西北一堵高墙爬，北边一座高台起跳滑翔。 */
    private static final int STAGE_WEST = -16;
    private static final int STAGE_EAST = 40;
    /** 北边留到滑翔全景机位那么远，免得野外的树和坡挡镜头；一次 fill 有方块数上限，按这么宽一条条填。 */
    private static final int STAGE_NORTH = 36;
    private static final int STAGE_SOUTH = 16;
    private static final int FILL_STRIP = 8;
    private static final int STAGE_HEIGHT = 16;
    private static final int RUN_WALL_Z = 2;
    private static final int RUN_WALL_TO_X = 30;
    private static final int RUN_WALL_HEIGHT = 6;
    /** 起跑点离墙西端三格：疾跑十二刻起跳时已到墙边，按轻功键那刻墙在身侧。 */
    private static final int RUN_START_X = -3;
    private static final int CLIMB_WALL_X = -4;
    private static final int CLIMB_WALL_FROM_Z = -8;
    private static final int CLIMB_WALL_TO_Z = -4;
    private static final int CLIMB_WALL_HEIGHT = 12;
    private static final double CLIMB_SPOT_Z = -5.5;
    /** 滑翔高台：三乘三的石柱，人站在东沿往东走下去。 */
    private static final int TOWER_X = -12;
    private static final int TOWER_Z = -14;
    private static final int TOWER_HEIGHT = 12;
    private static final double TOWER_EDGE = 1.2;
    /** 飞檐走壁：地上疾跑够这些刻再起跳，起跳后这些刻按轻功键。 */
    private static final int SPRINT_TICKS = 12;
    private static final int TAKEOFF_TICKS = 3;
    /** 沿墙跑这些刻再蹬开：上墙那一拔、沿墙跑、蹬离三拍都在片里。 */
    private static final int WALL_RUN_TICKS = 26;
    private static final int START_WAIT_LIMIT = 6;
    private static final double MINIMUM_WALL_RUN = 5.0;
    /** 走壁时脚离地至少一人高（原版玩家站高 1.8 格）。 */
    private static final double MINIMUM_WALL_HEIGHT = 1.8;
    private static final double MINIMUM_KICK = 0.5;
    private static final int CLIMB_TICKS = 40;
    private static final int HANG_TICKS = 20;
    private static final double MINIMUM_FAST_RISE = 3.0;
    /** 走下高台：按住前进最多这些刻等脚离台，离台后自由落这些刻再按住跳跃。 */
    private static final int WALK_OFF_LIMIT = 30;
    private static final int FREE_FALL_TICKS = 6;
    private static final int GLIDE_LIMIT_TICKS = 200;
    private static final int LAND_LIMIT_TICKS = 40;
    /** 落地收势后再拍这些刻就收（不到一秒，不留站着发呆）。 */
    private static final int AFTER_LAND_TICKS = 12;
    /** 滑翔前飘至少要有「前飘速度 × 滑了几 tick」的这个比例（张身那一刻、落地那一刻不满速）。 */
    private static final double GLIDE_DRIFT_SHARE = 0.8;
    /** 客户端收到的前飘速度和起飘前按身体算的，相对差多少算对上（中间几 tick 体力略有涨落）。 */
    private static final double SPEED_TOLERANCE = 0.02;
    /** 跟拍近景：人在画面里约占三分之一高（竖直视角 70° 时离人四格多）。 */
    private static final double CLOSE = 3.2;
    private static final double CLOSE_HEIGHT = 2.4;
    private static final double LOOK_HEIGHT = 1.0;
    /** 走壁全景：墙北面十二格外平视整段墙。 */
    private static final double WALL_WIDE_BACK = 12;
    private static final double WALL_WIDE_CENTER = 8;
    private static final double WALL_WIDE_HEIGHT = 3;
    /** 滑翔全景：塔、人、落点同框。 */
    private static final double GLIDE_WIDE_BACK = 20;
    private static final double GLIDE_WIDE_CENTER = 12;
    private static final double GLIDE_WIDE_HEIGHT = 7;
    private static final double GLIDE_WIDE_LOOK = 5;

    private int frames;
    private ClientCamera camera;
    private ClientCamera.Shot shot;

    @Override
    public void runTest(ClientGameTestContext context) {
        // 只在 aerial 场景（或全部）时跑；走壁、滑翔各按两个机位各拍一遍，快速爬墙身后拍一遍。
        if (!ClientScenes.selected(ClientScenes.AERIAL)) {
            return;
        }
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            int surface = world.getServer().computeOnServer(
                    server -> server.overworld().getHeight(Heightmap.Types.MOTION_BLOCKING, 0, 0));
            BlockPos origin = new BlockPos(0, surface, 0);
            prepareStage(context, world, origin);
            prepareBody(context, world);
            for (ClientCamera.Shot view : wallRunShots(origin)) {
                withCamera(context, view, () -> wallRun(context, world, origin));
            }
            fastClimb(context, world, origin);
            for (ClientCamera.Shot view : glideShots(origin)) {
                withCamera(context, view, () -> glide(context, world, origin));
            }
        }
    }

    /** 走壁两个机位：侧后 45° 跟拍（看得到墙面、地面和身子向墙倾），墙北面远处的全景。 */
    private static List<ClientCamera.Shot> wallRunShots(BlockPos origin) {
        double ground = origin.getY();
        Vec3 wideEye = new Vec3(origin.getX() + WALL_WIDE_CENTER, ground + WALL_WIDE_HEIGHT,
                origin.getZ() + RUN_WALL_Z - WALL_WIDE_BACK);
        Vec3 wideLook = new Vec3(wideEye.x, ground + WALL_WIDE_HEIGHT, origin.getZ() + RUN_WALL_Z);
        return List.of(
                new ClientCamera.Shot("rear45", feet -> new Vec3(feet.x - CLOSE, ground + CLOSE_HEIGHT, feet.z - CLOSE),
                        feet -> feet.add(0, LOOK_HEIGHT, 0)),
                new ClientCamera.Shot("wide", feet -> wideEye, feet -> wideLook));
    }

    /** 滑翔两个机位：塔、人、落点同框的全景，侧面跟拍近景看姿势。 */
    private static List<ClientCamera.Shot> glideShots(BlockPos origin) {
        double ground = origin.getY();
        Vec3 wideEye = new Vec3(origin.getX() + TOWER_X + GLIDE_WIDE_CENTER, ground + GLIDE_WIDE_HEIGHT,
                origin.getZ() + TOWER_Z - GLIDE_WIDE_BACK);
        Vec3 wideLook = new Vec3(wideEye.x, ground + GLIDE_WIDE_LOOK, origin.getZ() + TOWER_Z);
        return List.of(
                new ClientCamera.Shot("wide", feet -> wideEye, feet -> wideLook),
                new ClientCamera.Shot("close", feet -> feet.add(-CLOSE, LOOK_HEIGHT, -CLOSE),
                        feet -> feet.add(0, LOOK_HEIGHT, 0)));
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

    private void prepareStage(ClientGameTestContext context, TestSingleplayerContext world, BlockPos origin) {
        // 正午晴天，藏界面；清出场地铺草，立一堵长墙（跑壁）、一堵高墙（爬）和一座高台（滑翔）。
        world.getServer().runCommand("time set noon");
        world.getServer().runCommand("gamerule advance_time false");
        world.getServer().runCommand("weather clear");
        context.runOnClient(client -> {
            if (!client.gui.hud.isHidden()) {
                client.gui.hud.toggle();
            }
        });
        BlockPos from = origin.offset(STAGE_WEST, 0, -STAGE_NORTH);
        BlockPos to = origin.offset(STAGE_EAST, STAGE_HEIGHT, STAGE_SOUTH);
        for (int x = from.getX(); x <= to.getX(); x += FILL_STRIP) {
            int last = Math.min(to.getX(), x + FILL_STRIP - 1);
            world.getServer().runCommand("fill " + at(new BlockPos(x, from.getY(), from.getZ())) + " "
                    + at(new BlockPos(last, to.getY(), to.getZ())) + " air");
            world.getServer().runCommand("fill " + at(new BlockPos(x, from.getY() - 1, from.getZ())) + " "
                    + at(new BlockPos(last, origin.getY() - 1, to.getZ())) + " grass_block");
        }
        world.getServer().runCommand("fill " + at(origin.offset(0, 0, RUN_WALL_Z)) + " "
                + at(origin.offset(RUN_WALL_TO_X, RUN_WALL_HEIGHT, RUN_WALL_Z)) + " stone");
        world.getServer().runCommand("fill " + at(origin.offset(CLIMB_WALL_X, 0, CLIMB_WALL_FROM_Z)) + " "
                + at(origin.offset(CLIMB_WALL_X, CLIMB_WALL_HEIGHT, CLIMB_WALL_TO_Z)) + " stone");
        world.getServer().runCommand("fill " + at(origin.offset(TOWER_X - 1, 0, TOWER_Z - 1)) + " "
                + at(origin.offset(TOWER_X + 1, TOWER_HEIGHT - 1, TOWER_Z + 1)) + " stone_bricks");
        AABB area = new AABB(Vec3.atLowerCornerOf(from), Vec3.atLowerCornerOf(to.offset(1, 1, 1)));
        world.getServer().runOnServer(server -> server.overworld()
                .getEntities((Entity) null, area, entity -> !(entity instanceof Player))
                .forEach(Entity::discard));
    }

    private void prepareBody(ClientGameTestContext context, TestSingleplayerContext world) {
        // 生存模式；开全脉、进真炁境，只学这三套（不学踏空，免得空中按跳跃先踏一步）。
        UUID id = context.computeOnClient(client -> client.player.getUUID());
        world.getServer().runCommand("gamemode survival @a");
        world.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            asPlayer(player, "meridian opening complete " + player.getScoreboardName() + " all");
            asPlayer(player, "meridian body realm true_qi");
            for (QinggongArt art : List.of(QinggongArt.WALL_RUN, QinggongArt.FAST_CLIMB, QinggongArt.GLIDE)) {
                check(QinggongArts.learn(player, art), "学不进 " + art);
                check(QinggongArts.usable(player, art), "真炁境学会了却用不了 " + art);
            }
        });
    }

    /** 飞檐走壁：贴着南边的墙疾跑、起跳、按轻功键拔上墙沿墙跑；跑一段按跳跃蹬开，落地收。 */
    private void wallRun(ClientGameTestContext context, TestSingleplayerContext world, BlockPos origin) {
        String tag = "wall_run_" + shot.name();
        double flushZ = origin.getZ() + RUN_WALL_Z - HALF_BODY - FLUSH_GAP;
        stand(context, world, new Vec3(origin.getX() + RUN_START_X + 0.5, origin.getY(), flushZ), null);
        frame(context, tag + "_before");
        context.getInput().holdKey(GLFW.GLFW_KEY_W);
        context.getInput().holdKey(GLFW.GLFW_KEY_LEFT_CONTROL);
        film(context, tag + "_sprint", SPRINT_TICKS);
        tapKey(context, GLFW.GLFW_KEY_SPACE, tag + "_jump");
        film(context, tag + "_air", TAKEOFF_TICKS);
        context.getInput().holdKey(GLFW.GLFW_KEY_Z);
        check(filmUntil(context, tag + "_start", START_WAIT_LIMIT, client -> QinggongWallRun.clientRunning()),
                "腾空按轻功键没起跑");
        double startX = playerX(context);
        double highest = 0;
        StringBuilder trace = new StringBuilder();
        for (int tick = 1; tick <= WALL_RUN_TICKS; tick++) {
            trace.append(filmTrace(context, tag + "_run", 1));
            highest = Math.max(highest, playerY(context) - origin.getY());
        }
        check(QinggongWallRun.clientRunning(), "沿墙没跑够就停了（服务端记的原因 " + QinggongWallRun.lastEnd()
                + "）；逐刻 y/vy/地/跑/墙：" + trace);
        check(playerX(context) - startX > MINIMUM_WALL_RUN, "沿墙没跑出去：" + startX + " → " + playerX(context));
        check(highest >= MINIMUM_WALL_HEIGHT, "走壁离地不到一人高：最高 " + highest + " 格；逐刻：" + trace);
        double runZ = playerZ(context);
        tapKey(context, GLFW.GLFW_KEY_SPACE, tag + "_kick");
        context.getInput().releaseKey(GLFW.GLFW_KEY_Z);
        context.getInput().releaseKey(GLFW.GLFW_KEY_LEFT_CONTROL);
        context.getInput().releaseKey(GLFW.GLFW_KEY_W);
        check(!QinggongWallRun.clientRunning(), "按跳跃后还在沿墙跑");
        check(filmUntil(context, tag + "_away", LAND_LIMIT_TICKS, client -> client.player.onGround()), "蹬开后没落地");
        film(context, tag + "_land", AFTER_LAND_TICKS);
        check(runZ - playerZ(context) > MINIMUM_KICK, "蹬墙没离开墙（墙在南）：" + runZ + " → " + playerZ(context));
    }

    /** 迅速爬墙：身上没有轻身散，凭真炁许可按住轻功键快爬；松开挂住。用户已认可身后视角，只拍这一个。 */
    private void fastClimb(ClientGameTestContext context, TestSingleplayerContext world, BlockPos origin) {
        String tag = "fast_climb_back";
        double flushX = origin.getX() + CLIMB_WALL_X - HALF_BODY - FLUSH_GAP;
        stand(context, world, new Vec3(flushX, origin.getY(), origin.getZ() + CLIMB_SPOT_Z),
                CameraType.THIRD_PERSON_BACK);
        context.waitTicks(PERMIT_TICKS);
        check(context.computeOnClient(client -> QinggongFastClimb.permitted(client.player)),
                "真炁境学会了快速爬墙，本人却没拿到许可");
        double startY = playerY(context);
        frame(context, tag + "_before");
        context.getInput().holdKey(GLFW.GLFW_KEY_Z);
        film(context, tag + "_climb", CLIMB_TICKS);
        double climbedY = playerY(context);
        check(climbedY - startY >= MINIMUM_FAST_RISE, "快速爬墙没爬上去：" + startY + " → " + climbedY);
        context.getInput().releaseKey(GLFW.GLFW_KEY_Z);
        film(context, tag + "_hang", HANG_TICKS);
        check(Math.abs(playerY(context) - climbedY) < 0.5, "松开后没挂住：" + climbedY + " → " + playerY(context));
        // 挂墙只有蹬开才下得来：按跳跃蹬墙落回地面，给下一段留干净的起点。
        tapKey(context, GLFW.GLFW_KEY_SPACE, tag + "_kick");
        film(context, tag + "_down", HANG_TICKS);
    }

    /** 滑翔：站上高台东沿往前走下去，先自由落一小段，再按住跳跃张身前飘；落地不掉血。 */
    private void glide(ClientGameTestContext context, TestSingleplayerContext world, BlockPos origin) {
        String tag = "glide_" + shot.name();
        Vec3 top = new Vec3(origin.getX() + TOWER_X + TOWER_EDGE, origin.getY() + TOWER_HEIGHT,
                origin.getZ() + TOWER_Z + 0.5);
        stand(context, world, top, null);
        float health = context.computeOnClient(client -> client.player.getHealth());
        frame(context, tag + "_before");
        context.getInput().holdKey(GLFW.GLFW_KEY_W);
        boolean off = filmUntil(context, tag + "_walk", WALK_OFF_LIMIT, client -> !client.player.onGround());
        context.getInput().releaseKey(GLFW.GLFW_KEY_W);
        check(off, "走不下高台");
        film(context, tag + "_fall", FREE_FALL_TICKS);
        context.getInput().holdKey(GLFW.GLFW_KEY_SPACE);
        check(filmUntil(context, tag + "_open", START_WAIT_LIMIT, client -> QinggongGlide.clientRunning()),
                "下落中按住跳跃没张开滑翔");
        // 走下台和下落会累腿、爆发跟着掉，所以在张开那一刻取腿，和服务端起飘时用的同一份。
        double expected = expectedGlideSpeed(context, world);
        double startX = playerX(context);
        boolean landed = filmUntil(context, tag + "_glide", GLIDE_LIMIT_TICKS, client -> client.player.onGround());
        context.getInput().releaseKey(GLFW.GLFW_KEY_SPACE);
        film(context, tag + "_land", AFTER_LAND_TICKS);
        check(landed, "滑翔一直没落地");
        double speed = context.computeOnClient(client -> QinggongGlide.clientSpeed());
        int glided = context.computeOnClient(client -> QinggongGlide.clientTicks());
        check(Math.abs(speed - expected) <= expected * SPEED_TOLERANCE,
                "前飘速度没按腿爆发算：收到 " + speed + "，应为 " + expected);
        double drift = playerX(context) - startX;
        check(glided > 0 && drift > expected * glided * GLIDE_DRIFT_SHARE, "滑翔没往前飘够：" + drift
                + " 格（前飘 " + expected + " 格/tick，滑了 " + glided + " tick）");
        float after = context.computeOnClient(client -> client.player.getHealth());
        check(after >= health, "滑翔落地掉血：" + health + " → " + after);
    }

    /** 按测试玩家此刻的腿爆发算滑翔前飘速度，和服务端发给客户端的是同一个式子。 */
    private static double expectedGlideSpeed(ClientGameTestContext context, TestSingleplayerContext world) {
        UUID id = context.computeOnClient(client -> client.player.getUUID());
        return world.getServer().computeOnServer(server -> QinggongArtConfig.get().glide().speed()
                * QinggongStamina.legs(server.getPlayerList().getPlayer(id)).burst());
    }

    private void stand(ClientGameTestContext context, TestSingleplayerContext world, Vec3 feet, CameraType view) {
        // 传到起点朝东、补满真元和血，切视角（用机位拍时传 null 不动），等同步和区块。
        UUID id = context.computeOnClient(client -> client.player.getUUID());
        world.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            player.teleportTo(server.overworld(), feet.x, feet.y, feet.z, java.util.Set.of(), FACE_EAST, 0, false);
            player.setDeltaMovement(Vec3.ZERO);
            player.resetFallDistance();
            player.setHealth(player.getMaxHealth());
            asPlayer(player, String.format(Locale.ROOT, "meridian qi set %s %.1f", player.getScoreboardName(),
                    PLENTY_QI));
        });
        if (view != null) {
            context.runOnClient(client -> client.options.setCameraType(view));
        }
        context.waitTicks(SETTLE_TICKS);
        world.getConnection().waitForChunksRender();
    }

    private void tapKey(ClientGameTestContext context, int key, String tag) {
        // 按住够两刻，客户端才看得到按下的沿；按住期间照常截帧。
        context.getInput().holdKey(key);
        film(context, tag, KEY_HOLD_TICKS);
        context.getInput().releaseKey(key);
    }

    private void film(ClientGameTestContext context, String tag, int ticks) {
        // 走若干刻，每刻一帧。
        for (int tick = 1; tick <= ticks; tick++) {
            context.waitTick();
            frame(context, tag);
        }
    }

    private String filmTrace(ClientGameTestContext context, String tag, int ticks) {
        // 走若干刻，每刻一帧，并记下高度、竖直速度、着地、走壁中、身侧有墙，失败时报出来好查是谁停的。
        StringBuilder trace = new StringBuilder();
        for (int tick = 1; tick <= ticks; tick++) {
            context.waitTick();
            frame(context, tag);
            String sample = context.computeOnClient(client -> String.format(Locale.ROOT, " %.2f/%.2f/%s/%s/%s",
                    client.player.getY(), client.player.getDeltaMovement().y, flag(client.player.onGround()),
                    flag(QinggongWallRun.clientRunning()), flag(QinggongWall.side(client.player).isPresent())));
            trace.append(sample);
        }
        return trace.toString();
    }

    private static String flag(boolean value) {
        return value ? "1" : "0";
    }

    private boolean filmUntil(ClientGameTestContext context, String tag, int limit,
            Predicate<net.minecraft.client.Minecraft> done) {
        // 每刻一帧，直到条件成立或到上限；返回成没成。
        for (int tick = 1; tick <= limit; tick++) {
            context.waitTick();
            frame(context, tag);
            if (context.computeOnClient(done::test)) {
                return true;
            }
        }
        return false;
    }

    private void frame(ClientGameTestContext context, String name) {
        // 逐刻截一帧，不让世界多走；聊天回显清掉免得挡画面；有机位就先按人此刻的位置摆好。
        String file = String.format("aerial_%04d_%s.png", frames++, name);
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

    private static double playerX(ClientGameTestContext context) {
        return context.computeOnClient(client -> client.player.getX());
    }

    private static double playerY(ClientGameTestContext context) {
        return context.computeOnClient(client -> client.player.getY());
    }

    private static double playerZ(ClientGameTestContext context) {
        return context.computeOnClient(client -> client.player.getZ());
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

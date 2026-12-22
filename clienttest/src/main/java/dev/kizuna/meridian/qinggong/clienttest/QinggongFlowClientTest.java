package dev.kizuna.meridian.qinggong.clienttest;

import dev.kizuna.meridian.qinggong.client.flow.FlowClient;
import dev.kizuna.meridian.qinggong.flow.Flow.Move;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

/**
 * 凡人连贯移动的试跑道：助跑 → 滑铲过一格高的洞 → 滑铲起跳过沟 → 上墙跑、攀沿翻上四格墙 → 六格落差跳下前滚 → 接着跑。
 * 全程真按键；侧面第三人称、第一人称各跑一遍，每刻一帧存到 screenshots/flow-&lt;机位&gt;/，curve.tsv 记每刻的速度和在哪一段。
 */
public final class QinggongFlowClientTest implements FabricClientGameTest {
    private static final int WIDTH = 960;
    private static final int HEIGHT = 540;
    private static final float FACE_EAST = -90;
    private static final int LENGTH = 56;
    private static final int STRIP = 8;
    private static final int TUNNEL = 13;
    private static final int TUNNEL_END = 14;
    private static final int DITCH = 18;
    private static final int DITCH_END = 19;
    private static final int WALL = 27;
    private static final int WALL_END = 33;
    private static final int WALL_HEIGHT = 4;
    /** 高台另一边的地比起点低两格，合起来六格落差，不滚就摔伤。 */
    private static final int LOWER = 2;
    private static final double FINISH = 50;
    private static final int LIMIT = 400;
    private static final double FASTEST = 0.49;
    /** 换段那几刻水平速度至少剩上一刻的几成。 */
    private static final double KEEPS = 0.7;
    private static final int SETTLE = 20;
    private static final double SIDE = 1.75;
    private static final double SIDE_HEIGHT = 0.9;
    /** 机位比人靠前一点，看得见前面要过的东西。 */
    private static final double SIDE_LEAD = 0.45;

    private int floor;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!ClientScenes.selected(ClientScenes.FLOW)) {
            return;
        }
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            floor = world.getServer().computeOnServer(
                    server -> server.overworld().getHeight(Heightmap.Types.MOTION_BLOCKING, 0, 0)) + 4;
            build(context, world);
            run(context, world, false);
            run(context, world, true);
        }
    }

    private void build(ClientGameTestContext context, TestSingleplayerContext world) {
        // 清出场地、铺地，再摆洞、沟、墙和低地；一次 fill 有方块数上限，分条填。
        command(world, "time set noon");
        command(world, "gamerule advance_time false");
        command(world, "gamerule spawn_mobs false");
        command(world, "weather clear");
        for (int x = -6; x < LENGTH; x += STRIP) {
            fill(world, x, 0, -10, x + STRIP - 1, 14, 10, "air");
            fill(world, x, -4, -10, x + STRIP - 1, -1, 10, "grass_block");
        }
        // 洞和墙靠镜头这边只铺到跑道边；洞顶正压着人的那一排用玻璃，侧面看得见滑铲。
        fill(world, TUNNEL, 1, -2, TUNNEL_END, 2, -1, "stone_bricks");
        fill(world, TUNNEL, 1, 0, TUNNEL_END, 2, 0, "glass");
        fill(world, DITCH, -3, -2, DITCH_END, -1, 2, "air");
        // 墙靠镜头的那一排也用玻璃：人贴墙翻上时，石墙棱会挡掉右半身。
        fill(world, WALL, 0, -2, WALL_END, WALL_HEIGHT - 1, -1, "stone_bricks");
        fill(world, WALL, 0, 0, WALL_END, WALL_HEIGHT - 1, 0, "glass");
        fill(world, WALL_END + 1, -LOWER, -10, LENGTH, -1, 10, "air");
        context.runOnClient(client -> {
            if (!client.gui.hud.isHidden()) {
                client.gui.hud.toggle();
            }
        });
    }

    private void run(ClientGameTestContext context, TestSingleplayerContext world, boolean first) {
        String name = first ? "first" : "side";
        Path directory = directory(context, name);
        List<String> rows = new ArrayList<>(List.of("tick\tx\ty\tz\tspeed\tmove"));
        command(world, "gamemode survival @a");
        command(world, "effect give @a minecraft:instant_health 1 4 true");
        command(world, String.format(Locale.ROOT, "tp @a 0.5 %d 0.5 %.1f 0", floor, FACE_EAST));
        context.waitTicks(SETTLE);
        world.getConnection().waitForChunksRender();
        ClientCamera camera = first ? null : ClientCamera.place(context);
        if (first) {
            context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
        }
        Set<Move> seen = EnumSet.noneOf(Move.class);
        var input = context.getInput();
        double stalled = Double.MAX_VALUE;
        double fastest = 0;
        double last = 0;
        Move was = Move.NONE;
        List<String> drops = new ArrayList<>();
        try {
            input.holdKey(GLFW.GLFW_KEY_W);
            input.holdKey(GLFW.GLFW_KEY_LEFT_CONTROL);
            Vec3 before = feet(context);
            boolean running = false;
            for (int tick = 0; tick < LIMIT && before.x < FINISH; tick++) {
                keys(input, before);
                context.waitTick();
                int frame = tick;
                Vec3 now = context.computeOnClient(client -> {
                    if (camera != null) {
                        Vec3 at = client.player.position();
                        camera.aim(new Vec3(at.x + SIDE_LEAD, at.y + SIDE_HEIGHT, at.z + SIDE), new Vec3(at.x + SIDE_LEAD, at.y + 1, at.z));
                    }
                    ClientFrames.capture(client, directory.resolve(String.format("%04d.png", frame)), WIDTH, HEIGHT);
                    return client.player.position();
                });
                Move move = context.computeOnClient(client -> FlowClient.current());
                seen.add(move);
                double speed = Math.hypot(now.x - before.x, now.z - before.z);
                rows.add(String.format(Locale.ROOT, "%d\t%.3f\t%.3f\t%.3f\t%.4f\t%s", tick, now.x, now.y - floor,
                        now.z, speed, move));
                // 跑起来以后，除了翻上那几刻（本来就朝上走），水平速度不该归零。
                running |= speed > 0.25;
                if (running && move != Move.LEDGE && move != Move.WALL_UP) {
                    stalled = Math.min(stalled, speed);
                }
                fastest = Math.max(fastest, speed);
                // 墙上本来就朝上走，不算；离地、着地是原版自己的摩擦，只看滑铲、起跳、前滚。
                boolean flat = EnumSet.of(Move.SLIDE, Move.SLIDE_JUMP, Move.ROLL).contains(move);
                if (flat && was != Move.LEDGE && speed < last * KEEPS) {
                    drops.add(String.format(Locale.ROOT, "第 %d 刻 %s→%s %.3f→%.3f", tick, was, move, last, speed));
                }
                last = speed;
                was = move;
                before = now;
            }
            // kz 只数 screenshots 根目录下的图，收尾留一张。
            context.runOnClient(client -> ClientFrames.capture(client,
                    directory.resolveSibling("flow_" + name + "_end.png"), WIDTH, HEIGHT));
            check(before.x >= FINISH, name + " 没跑到头，停在 " + before + "，走过 " + seen);
        } finally {
            input.releaseKey(GLFW.GLFW_KEY_W);
            input.releaseKey(GLFW.GLFW_KEY_LEFT_CONTROL);
            input.releaseKey(GLFW.GLFW_KEY_LEFT_SHIFT);
            input.releaseKey(GLFW.GLFW_KEY_SPACE);
            if (camera != null) {
                camera.remove(context);
            }
            write(directory.resolve("curve.tsv"), rows);
        }
        // 哪种接法都不许比 9.7 格/秒还猛。
        check(fastest <= FASTEST, name + " 有一刻冲到每 tick " + fastest + " 格");
        check(drops.isEmpty(), name + " 换段掉速：" + drops);
        check(seen.containsAll(EnumSet.complementOf(EnumSet.of(Move.NONE))), name + " 有几段没走到：" + seen);
        write(directory.resolve("slowest.txt"), List.of("除上墙、攀沿外最慢一刻 " + stalled));
    }

    /** 自动驾驶：到哪儿按什么键，和人一样只按疾跑、潜行、跳。 */
    private void keys(net.fabricmc.fabric.api.client.gametest.v1.TestInput input, Vec3 at) {
        // 高台边跳下来，离低地两格以内才按潜行：着地前一瞬滚。
        boolean landing = at.x > WALL_END + 1 && at.y < floor - LOWER + 2;
        // 第二遍腿已经累了、滑得短：贴近洞口才滑，出洞就按跳，滑铲收之前还剩一两刻。
        boolean low = at.x > TUNNEL - 0.9 && at.x < TUNNEL_END - 1 || landing && at.x < WALL_END + 6;
        boolean jump = at.x > DITCH - 1.7 && at.x < DITCH + 1 || at.x > WALL - 2.4 && at.x < WALL + 0.5;
        hold(input, GLFW.GLFW_KEY_LEFT_SHIFT, low);
        hold(input, GLFW.GLFW_KEY_SPACE, jump);
    }

    private static void hold(net.fabricmc.fabric.api.client.gametest.v1.TestInput input, int key, boolean down) {
        if (down) {
            input.holdKey(key);
        } else {
            input.releaseKey(key);
        }
    }

    private static Vec3 feet(ClientGameTestContext context) {
        return context.computeOnClient(client -> client.player.position());
    }

    private static Path directory(ClientGameTestContext context, String name) {
        try {
            return Files.createDirectories(context.computeOnClient(client -> client.gameDirectory.toPath())
                    .resolve("screenshots/flow-" + name));
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private static void write(Path path, List<String> lines) {
        try {
            Files.write(path, lines);
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private void fill(TestSingleplayerContext world, int x, int y, int z, int toX, int toY, int toZ, String block) {
        BlockPos from = new BlockPos(x, floor + y, z);
        BlockPos to = new BlockPos(toX, floor + toY, toZ);
        command(world, "fill " + from.getX() + " " + from.getY() + " " + from.getZ() + " " + to.getX() + " "
                + to.getY() + " " + to.getZ() + " " + block);
    }

    private static void command(TestSingleplayerContext world, String command) {
        world.getServer().runCommand(command);
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}

package dev.kizuna.meridian.qinggong.client.flow;

import dev.kizuna.meridian.qinggong.QinggongClimb;
import dev.kizuna.meridian.qinggong.QinggongGlide;
import dev.kizuna.meridian.qinggong.QinggongPackets;
import dev.kizuna.meridian.qinggong.QinggongWall;
import dev.kizuna.meridian.qinggong.QinggongWallRun;
import dev.kizuna.meridian.qinggong.flow.Flow;
import dev.kizuna.meridian.qinggong.flow.Flow.Move;
import dev.kizuna.meridian.qinggong.flow.FlowConfig;
import dev.kizuna.meridian.qinggong.flow.FlowFitness;
import dev.kizuna.meridian.qinggong.flow.FlowLedge;
import dev.kizuna.meridian.qinggong.flow.FlowRules;
import java.util.OptionalDouble;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

/**
 * 凡人连贯移动的本机状态机：疾跑中按潜行滑铲、滑铲中按跳起跳，跳起来够得着沿就攀着翻上去、
 * 够不着就先上墙跑几步，高处落地前按潜行前滚；每次换段都从上一段的末速度算起。
 * 每个客户端 tick 末跑一次，给下一 tick 的速度；换段时报服务端。数值和身体倍数都由服务端发来，没收到就不动。
 */
public final class FlowClient {
    private static final int LONG_AGO = 99;
    private static final double SKIN = 0.02;
    /** 翻上时贴住墙的力。 */
    private static final double PRESS = 0.06;
    /** 前滚报了以后这么多 tick 还没着地就不等了。 */
    private static final int ROLL_WAIT = 3;
    private static FlowConfig config;
    private static FlowFitness fitness;
    private static Move move = Move.NONE;
    private static int tick;
    private static int sinceSprint = LONG_AGO;
    private static int sinceGround = LONG_AGO;
    private static int sinceLowPress = LONG_AGO;
    private static int sinceJumpPress = LONG_AGO;
    private static boolean lowWas;
    private static boolean jumpWas;
    private static boolean landed;
    private static double launch;
    private static double lift;
    private static double entry;
    private static double runSpeed;
    private static double takeoff;
    private static double peak;
    private static double ledge;
    private static int over;
    private static Vec3 heading = Vec3.ZERO;
    private static Direction wall;

    private FlowClient() { }

    /** 登记三个包：配置、身体、不认。 */
    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(QinggongPackets.FLOW_SETUP,
                (payload, context) -> config = FlowConfig.parse(payload.config()));
        ClientPlayNetworking.registerGlobalReceiver(QinggongPackets.FLOW_FITNESS,
                (payload, context) -> fitness = payload.fitness());
        ClientPlayNetworking.registerGlobalReceiver(QinggongPackets.FLOW_REFUSED, (payload, context) -> {
            // 只退出那一段，位置和速度不动，接着就是原版跑跳。
            if (move == payload.move()) {
                enter(context.player(), Move.NONE);
            }
        });
        FlowSettings.register();
    }

    public static void tick(Minecraft client) {
        LocalPlayer player = client.player;
        if (player == null) {
            config = null;
            fitness = null;
            move = Move.NONE;
            return;
        }
        FlowSettings.tick(player);
        boolean low = client.options.keyShift.isDown();
        sinceLowPress = low && !lowWas ? 0 : sinceLowPress + 1;
        lowWas = low;
        boolean jump = client.options.keyJump.isDown();
        sinceJumpPress = jump && !jumpWas ? 0 : sinceJumpPress + 1;
        jumpWas = jump;
        sinceSprint = player.isSprinting() ? 0 : sinceSprint + 1;
        sinceGround = player.onGround() ? 0 : sinceGround + 1;
        // 位置差就是上一 tick 真走了多少；撞墙那一 tick 以前的跑速还留几 tick，翻上去以后接着用。
        double speed = Math.hypot(player.getX() - player.xo, player.getZ() - player.zo);
        runSpeed = Math.max(speed, runSpeed * 0.9);
        if (player.onGround()) {
            takeoff = player.getY();
            peak = player.getY();
        } else {
            peak = Math.max(peak, player.getY());
        }
        if (config == null || fitness == null || client.gui.screen() != null || !player.isAlive() || player.isInWater()
                || player.isSpectator() || player.getAbilities().flying || player.isPassenger() || player.isFallFlying()
                || player.onClimbable() || QinggongClimb.engaged(player) || QinggongWallRun.clientRunning()
                || QinggongGlide.clientRunning()) {
            enter(player, Move.NONE);
            // 爬着、滑翔着松开以后再掉，从松开那里算。
            peak = player.getY();
            return;
        }
        switch (move) {
            case SLIDE -> slide(player);
            case LEDGE -> climb(player);
            case WALL_UP -> wallUp(player);
            case ROLL -> roll(player);
            case NONE, SLIDE_JUMP -> free(player, speed);
        }
        tick++;
    }

    /** 没在任何一段里，或滑铲起跳腾空中：看能接哪一段。 */
    private static void free(LocalPlayer player, double speed) {
        if (player.onGround()) {
            if (move == Move.SLIDE_JUMP && tick > 1) {
                enter(player, Move.NONE);
            }
            if (fitness.slide() && sinceLowPress <= FlowRules.BUFFER && sinceSprint <= FlowRules.SPRINT_GRACE
                    && speed > config.slide().stop()) {
                sinceLowPress = LONG_AGO;
                entry = speed;
                heading = flat(player);
                enter(player, Move.SLIDE);
                slide(player);
            }
            return;
        }
        if (move == Move.SLIDE_JUMP) {
            carry(player);
        }
        // 下一 tick 就着地、掉得够高、刚按了潜行：摔落由服务端在着地那一下算，所以抢在前一 tick 报。
        double sink = player.getDeltaMovement().y;
        if (fitness.roll() && sinceLowPress <= FlowRules.BUFFER && sink < 0
                && peak - player.getY() - sink >= config.roll().fall() && FlowLedge.groundWithin(player, -sink)) {
            sinceLowPress = LONG_AGO;
            heading = flat(player);
            entry = Math.min(config.handoffPeak(), Math.max(config.roll().speed(), runSpeed));
            landed = false;
            enter(player, Move.ROLL);
            return;
        }
        // 按着潜行就是不想抓、不想上墙。
        if (lowWas || player.zza <= 0) {
            return;
        }
        var facing = QinggongWall.find(player);
        if (facing.isEmpty()) {
            return;
        }
        OptionalDouble top = FlowLedge.top(player, facing.get(), config.ledge().reach());
        if (fitness.ledge() && FlowSettings.autoLedge() && top.isPresent() && FlowRules.grabs(config, top.getAsDouble() - player.getY(), top.getAsDouble() - takeoff,
                player.getDeltaMovement().y < 0, peak - player.getY())) {
            wall = facing.get();
            ledge = top.getAsDouble();
            entry = runSpeed;
            over = 0;
            enter(player, Move.LEDGE);
            climb(player);
            return;
        }
        // 跳到最高也够不着沿的墙才上；一两格的台阶和矮墙留给跳和攀沿。
        double jumpable = sink < 0 ? config.ledge().reach()
                : takeoff + FlowRules.JUMP_HEIGHT + config.ledge().reach() - player.getY();
        if (fitness.wallUp() && jumpWas && sinceSprint <= FlowRules.SPRINT_GRACE && runSpeed >= config.wallUp().entry()
                && FlowLedge.top(player, facing.get(), jumpable).isEmpty()) {
            wall = facing.get();
            entry = runSpeed;
            lift = sink;
            enter(player, Move.WALL_UP);
            wallUp(player);
        }
    }

    /** 滑铲起跳腾空：水平速度不低于起跳带的那些，转向照原版；撞上东西就不硬推。 */
    private static void carry(LocalPlayer player) {
        Vec3 velocity = player.getDeltaMovement();
        double flat = velocity.horizontalDistance();
        double keep = FlowRules.carried(config, launch, tick);
        if (flat > 0.05 && flat < keep && !player.horizontalCollision) {
            player.setDeltaMovement(velocity.x / flat * keep, velocity.y, velocity.z / flat * keep);
        }
    }

    private static void wallUp(LocalPlayer player) {
        OptionalDouble top = FlowLedge.top(player, wall, config.ledge().reach());
        if (top.isPresent() && fitness.ledge() && FlowSettings.autoLedge() && !lowWas) {
            ledge = top.getAsDouble();
            over = 0;
            enter(player, Move.LEDGE);
            climb(player);
            return;
        }
        double up = FlowRules.wallLift(config, fitness, lift, tick);
        // 跑完了、松了跳键、墙没了、碰了头：照原版往下掉。
        if (tick >= config.wallUp().ticks() || up <= 0 || !jumpWas || tick > 0 && player.verticalCollision
                || QinggongWall.find(player).isEmpty()) {
            enter(player, Move.NONE);
            return;
        }
        player.setDeltaMovement(wall.getStepX() * PRESS, up, wall.getStepZ() * PRESS);
    }

    private static void roll(LocalPlayer player) {
        if (!landed) {
            if (!player.onGround()) {
                if (tick > ROLL_WAIT) {
                    enter(player, Move.NONE);
                }
                return;
            }
            landed = true;
            tick = 0;
        }
        if (tick >= config.roll().ticks() && FlowLedge.canStand(player)) {
            enter(player, Move.NONE);
            player.setSprinting(player.zza > 0);
            handOff(player, heading, entry);
            return;
        }
        player.setDeltaMovement(heading.x * entry, player.getDeltaMovement().y, heading.z * entry);
    }

    private static void slide(LocalPlayer player) {
        boolean covered = !FlowLedge.canStand(player);
        double now = FlowRules.slide(config, fitness, entry, tick, covered);
        if (!covered && fitness.slideJump() && sinceJumpPress <= FlowRules.BUFFER && sinceGround <= FlowRules.COYOTE) {
            sinceJumpPress = LONG_AGO;
            enter(player, Move.SLIDE_JUMP);
            player.setSprinting(true);
            launch = FlowRules.launch(config, fitness, now, entry);
            player.setDeltaMovement(heading.x * launch, FlowRules.launchLift(config, fitness, player.onGround(),
                    player.getDeltaMovement().y), heading.z * launch);
            return;
        }
        // 做不出滑铲起跳时就是原版的跳，水平速度接着带；掉出边沿、撞上东西也收。
        boolean left = !player.onGround() && (player.getDeltaMovement().y > 0 || sinceGround > FlowRules.COYOTE);
        boolean stopped = tick > 1 && player.horizontalCollision;
        if (!covered && (left || stopped) || FlowRules.slideOver(config, fitness, now, tick, covered)) {
            enter(player, Move.NONE);
            player.setSprinting(player.zza > 0 && !stopped);
            handOff(player, heading, stopped ? 0 : now);
            return;
        }
        player.setDeltaMovement(heading.x * now, player.getDeltaMovement().y, heading.z * now);
    }

    private static void climb(LocalPlayer player) {
        double left = ledge - player.getY();
        if (over == 0 && left > 0) {
            // 还没到沿：往上翻，最后一 tick 只补到刚好过沿。头顶忽然多了东西就松手。
            if (tick > FlowRules.ledgeTicks(config, fitness)) {
                enter(player, Move.NONE);
                return;
            }
            player.setDeltaMovement(wall.getStepX() * PRESS, Math.min(FlowRules.lift(config, fitness), left + SKIN),
                    wall.getStepZ() * PRESS);
            return;
        }
        // 过了沿：带着上墙前的跑速往里走，脚下有墙顶了再往下贴，踩实就接着跑。
        over++;
        double speed = Math.max(config.ledge().forward(), entry);
        boolean above = !player.level().noCollision(player,
                player.getBoundingBox().move(0, -FlowRules.LEDGE_SETTLE, 0));
        player.setDeltaMovement(wall.getStepX() * speed, above ? -FlowRules.LEDGE_SETTLE : 0, wall.getStepZ() * speed);
        if (over > 1 && player.onGround() || over > FlowRules.LEDGE_OVER_TICKS) {
            enter(player, Move.NONE);
            player.setSprinting(player.zza > 0);
            handOff(player, new Vec3(wall.getStepX(), 0, wall.getStepZ()), speed);
        }
    }

    /** 交回原版跑步；脚没踩实时没有地面摩擦，速度照旧。 */
    private static void handOff(LocalPlayer player, Vec3 way, double speed) {
        double keep = player.onGround() ? FlowRules.handoff(config, speed) : speed;
        player.setDeltaMovement(way.x * keep, player.getDeltaMovement().y, way.z * keep);
    }

    private static void enter(LocalPlayer player, Move next) {
        if (next == move) {
            return;
        }
        move = next;
        tick = 0;
        Flow.client(player, next);
        if (ClientPlayNetworking.canSend(QinggongPackets.FLOW)) {
            ClientPlayNetworking.send(new QinggongPackets.FlowMove(next));
        }
    }

    private static Vec3 flat(LocalPlayer player) {
        // 有水平速度按速度方向，没有就按视线。
        Vec3 flat = player.getDeltaMovement().horizontal();
        return flat.length() > 0.05 ? flat.normalize() : Vec3.directionFromRotation(0, player.getYRot());
    }

    /** 此刻在哪一段，录像的曲线用。 */
    public static Move current() {
        return move;
    }
}

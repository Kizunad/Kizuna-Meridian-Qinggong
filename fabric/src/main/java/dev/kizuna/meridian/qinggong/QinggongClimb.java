package dev.kizuna.meridian.qinggong;

import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 谁正贴墙攀爬。服务端一份（权威，供原版 onClimbable、跌落重置和 PA 攀爬动作读），
 * 客户端一份（只有本机玩家，让按键当 tick 就有手感）。单人游戏两端同在一个 JVM，所以分开存。
 */
public final class QinggongClimb {
    /** 服务端：实体 → 墙的方向。 */
    private static final Map<UUID, Direction> SERVER = new ConcurrentHashMap<>();

    private static volatile UUID clientPlayer;
    private static volatile Direction clientWall;
    private static volatile boolean clientHolding;
    /** 服务端告知的爬速倍数（素质），默认 1。 */
    private static volatile double clientScale = 1;

    private QinggongClimb() {
        // 只有状态表。
    }

    public static void serverEngage(UUID entity, Direction wall) {
        SERVER.put(entity, wall);
    }

    public static void serverRelease(UUID entity) {
        SERVER.remove(entity);
    }

    public static Direction serverWall(UUID entity) {
        return SERVER.get(entity);
    }

    public static void clientEngage(UUID player, Direction wall, boolean holding) {
        clientPlayer = player;
        clientWall = wall;
        clientHolding = holding;
    }

    public static void clientScale(double scale) {
        clientScale = scale;
    }

    public static void clientRelease() {
        clientPlayer = null;
        clientWall = null;
        clientHolding = false;
    }

    /** 原版 onClimbable 与攀爬速度的混入读它：这个实体此刻是否按轻功贴着墙。 */
    public static boolean engaged(LivingEntity entity) {
        if (entity.level().isClientSide()) {
            return entity.getUUID().equals(clientPlayer);
        }
        return SERVER.containsKey(entity.getUUID());
    }

    /** 客户端本机玩家这一 tick 的攀爬位移：贴墙压一点，按住键上爬，松开挂住。 */
    public static Vec3 clientMotion() {
        Direction wall = clientWall;
        if (wall == null) {
            return Vec3.ZERO;
        }
        double climb = 0;
        if (clientHolding) {
            climb = QinggongConfig.get().climbSpeed() * clientScale;
        }
        return new Vec3(wall.getStepX() * QinggongRules.WALL_PRESS_SPEED, climb,
                wall.getStepZ() * QinggongRules.WALL_PRESS_SPEED);
    }
}

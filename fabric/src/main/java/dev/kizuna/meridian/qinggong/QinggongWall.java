package dev.kizuna.meridian.qinggong;

import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;

/** 判断实体旁边是不是一面可攀的墙；客户端和服务端用同一份，结果才一致。 */
public final class QinggongWall {
    private QinggongWall() {
        // 只有静态判断。
    }

    /**
     * 身边一定距离内有没有墙（不管朝向），水上漂让给爬墙时用。从脚往上让开一点，脚下的水面和同高的岸不算。
     * 会读方块碰撞，别在碰撞计算里调用。
     */
    public static boolean near(LivingEntity entity, double clearance) {
        AABB box = entity.getBoundingBox();
        AABB probe = new AABB(box.minX - clearance, box.minY + QinggongRules.WATER_WALL_PROBE_LIFT,
                box.minZ - clearance, box.maxX + clearance, box.maxY, box.maxZ + clearance);
        return !entity.level().noBlockCollision(entity, probe);
    }

    /** 返回墙所在的方向（从实体指向墙）。要贴着墙、并且大致面朝墙。 */
    public static Optional<Direction> find(LivingEntity entity) {
        // 视线只取水平分量；竖直看天看地不影响判墙。
        Vec3 look = entity.getLookAngle();
        double horizontal = Math.hypot(look.x, look.z);
        if (horizontal < 1.0E-4) {
            return Optional.empty();
        }
        double lookX = look.x / horizontal;
        double lookZ = look.z / horizontal;

        // 四个水平方向各把包围盒挪出一小段，挪过去有碰撞就是墙；取最正对视线的那面。
        AABB box = entity.getBoundingBox();
        Direction best = null;
        double bestFacing = QinggongRules.FACING_MINIMUM;
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            AABB probe = box.move(direction.getStepX() * QinggongRules.WALL_REACH, 0,
                    direction.getStepZ() * QinggongRules.WALL_REACH);
            if (entity.level().noCollision(entity, probe)) {
                continue;
            }
            double facing = lookX * direction.getStepX() + lookZ * direction.getStepZ();
            if (facing > bestFacing) {
                bestFacing = facing;
                best = direction;
            }
        }
        return Optional.ofNullable(best);
    }

    /**
     * 飞檐走壁的墙：在身侧、和视线大致平行（视线与墙法线夹角余弦的绝对值低于 {@link QinggongRules#FACING_MINIMUM}），
     * 正好和 {@link #find} 的「面朝墙」互斥，所以同一个键不会既爬又跑。两侧都有墙取更平行的那面。
     */
    public static Optional<Direction> side(LivingEntity entity) {
        Optional<Vec3> forward = forward(entity);
        if (forward.isEmpty()) {
            return Optional.empty();
        }
        AABB box = entity.getBoundingBox();
        Direction best = null;
        double bestFacing = QinggongRules.FACING_MINIMUM;
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            // 挪出去有碰撞才是墙；取视线投影最小（最平行）的一面。
            AABB probe = box.move(direction.getStepX() * QinggongRules.WALL_REACH, 0,
                    direction.getStepZ() * QinggongRules.WALL_REACH);
            double facing = Math.abs(forward.get().x * direction.getStepX() + forward.get().z * direction.getStepZ());
            if (facing < bestFacing && !entity.level().noCollision(entity, probe)) {
                bestFacing = facing;
                best = direction;
            }
        }
        return Optional.ofNullable(best);
    }

    /** 沿墙跑的方向：水平视线去掉朝墙分量后的单位向量（墙面切向里和视线同向的那一边）。 */
    public static Vec3 along(LivingEntity entity, Direction wall) {
        Vec3 look = forward(entity).orElse(Vec3.ZERO);
        Vec3 tangent = new Vec3(-wall.getStepZ(), 0, wall.getStepX());
        if (tangent.dot(look) < 0) {
            tangent = tangent.scale(-1);
        }
        return tangent;
    }

    /** 墙在右手边（右手方向 = 视线顺时针转 90°）；选左右两条剪辑用。 */
    public static boolean onRight(LivingEntity entity, Direction wall) {
        Vec3 look = forward(entity).orElse(Vec3.ZERO);
        return -look.z * wall.getStepX() + look.x * wall.getStepZ() > 0;
    }

    private static Optional<Vec3> forward(LivingEntity entity) {
        // 水平视线的单位向量；竖直看天看地时没有。
        Vec3 look = entity.getLookAngle();
        double horizontal = Math.hypot(look.x, look.z);
        if (horizontal < 1.0E-4) {
            return Optional.empty();
        }
        return Optional.of(new Vec3(look.x / horizontal, 0, look.z / horizontal));
    }

    /** 蹬墙的速度：沿墙法线离开，再加竖直分量；水平与竖直各按身体素质缩放。 */
    public static Vec3 kickVelocity(Direction wall, QinggongFitness fitness) {
        // 离墙方向与墙的朝向相反。
        QinggongConfig config = QinggongConfig.get();
        double horizontal = config.kickHorizontal() * fitness.kickHorizontal();
        return new Vec3(-wall.getStepX() * horizontal, config.kickVertical() * fitness.kickVertical(),
                -wall.getStepZ() * horizontal);
    }
}

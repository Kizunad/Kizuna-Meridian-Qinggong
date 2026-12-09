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

    /** 蹬墙的速度：沿墙法线离开，再加竖直分量；水平与竖直各按身体素质缩放。 */
    public static Vec3 kickVelocity(Direction wall, QinggongFitness fitness) {
        // 离墙方向与墙的朝向相反。
        QinggongConfig config = QinggongConfig.get();
        double horizontal = config.kickHorizontal() * fitness.kickHorizontal();
        return new Vec3(-wall.getStepX() * horizontal, config.kickVertical() * fitness.kickVertical(),
                -wall.getStepZ() * horizontal);
    }
}

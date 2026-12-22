package dev.kizuna.meridian.qinggong.flow;

import java.util.OptionalDouble;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;

/** 找墙沿和站不站得直；两端用同一份，服务端核对时才和客户端看到的一样。 */
public final class FlowLedge {
    /** 逐半格往上探：台阶、半砖的沿也找得到。 */
    private static final double PROBE = 0.5;
    private static final double SKIN = 0.02;
    private static final double INSIDE = 0.4;

    private FlowLedge() { }

    /** 墙顶在多高：能站进一个人、自己头顶这一路也没东西挡着；reach 以内没有就没有。 */
    public static OptionalDouble top(LivingEntity player, Direction side, double reach) {
        AABB own = standing(player);
        AABB inside = own.move(side.getStepX() * INSIDE, 0, side.getStepZ() * INSIDE);
        for (double top = Math.floor(player.getY()) + PROBE; top <= player.getY() + reach; top += PROBE) {
            double up = top - player.getY();
            if (up <= 0) {
                continue;
            }
            if (!player.level().noCollision(player, own.move(0, up, 0))) {
                return OptionalDouble.empty();
            }
            if (player.level().noCollision(player, inside.move(0, up, 0))) {
                return OptionalDouble.of(top);
            }
        }
        return OptionalDouble.empty();
    }

    /** 脚下 distance 格以内有没有地。 */
    public static boolean groundWithin(LivingEntity player, double distance) {
        return !player.level().noCollision(player, player.getBoundingBox().expandTowards(0, -distance, 0));
    }

    /** 站得直吗；滑在矮洞里就站不直。 */
    public static boolean canStand(LivingEntity player) {
        return player.level().noCollision(player, standing(player));
    }

    private static AABB standing(LivingEntity player) {
        return new AABB(player.getX() - 0.3, player.getY() + SKIN, player.getZ() - 0.3,
                player.getX() + 0.3, player.getY() + 1.8, player.getZ() + 0.3);
    }
}

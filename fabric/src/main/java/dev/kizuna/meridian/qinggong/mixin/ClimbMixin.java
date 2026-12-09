package dev.kizuna.meridian.qinggong.mixin;

import dev.kizuna.meridian.qinggong.QinggongClimb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 贴墙攀爬时，实体对原版来说就是「在可攀爬的东西上」：跌落距离重置、PA 播攀爬动作、原版不当悬空都由此而来。 */
@Mixin(LivingEntity.class)
public abstract class ClimbMixin {
    @Inject(method = "onClimbable", at = @At("HEAD"), cancellable = true)
    private void qinggongOnClimbable(CallbackInfoReturnable<Boolean> result) {
        // 轻功贴墙中直接算可攀爬。
        if (QinggongClimb.engaged((LivingEntity) (Object) this)) {
            result.setReturnValue(true);
        }
    }

    @Inject(method = "handleOnClimbable", at = @At("RETURN"), cancellable = true)
    private void qinggongClimbMotion(Vec3 delta, CallbackInfoReturnable<Vec3> result) {
        // 原版的上爬速度（跳跃键、撞墙都爬）换成轻功的：按住才上，松开挂住。
        // 服务端的玩家不走这条移动（位置来自客户端包），只有本机玩家真正用到。
        if (QinggongClimb.engaged((LivingEntity) (Object) this)) {
            result.setReturnValue(QinggongClimb.clientMotion());
        }
    }
}

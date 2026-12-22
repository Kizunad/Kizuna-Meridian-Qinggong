package dev.kizuna.meridian.qinggong.mixin;

import dev.kizuna.meridian.qinggong.flow.Flow;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 连贯移动：滑铲、前滚时人矮下来；动作给速度的时候方向键不再往上加，滑铲里起跳没有原版那一推；前滚着地少算几格摔落。 */
@Mixin(LivingEntity.class)
public abstract class FlowBodyMixin {
    @Inject(method = "getDimensions", at = @At("HEAD"), cancellable = true)
    private void flowDimensions(Pose pose, CallbackInfoReturnable<EntityDimensions> result) {
        // 只改玩家；不借原版趴姿，趴姿会让动画仓停画身体。
        if ((Object) this instanceof Player player) {
            EntityDimensions low = Flow.dimensions(player);
            if (low != null) {
                result.setReturnValue(low);
            }
        }
    }

    @ModifyVariable(method = "travel", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private Vec3 flowInput(Vec3 input) {
        return (Object) this instanceof Player player && Flow.of(player).driven() ? Vec3.ZERO : input;
    }

    /** 滑铲的速度已经比跑快，原版疾跑起跳再推 0.2 会猛冲一刻又掉回来；起跳多快由状态机给。 */
    @Redirect(method = "jumpFromGround", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;isSprinting()Z"))
    private boolean flowJumpPush(LivingEntity entity) {
        return entity.isSprinting() && !(entity instanceof Player player && Flow.of(player).ownsPush());
    }

    @ModifyVariable(method = "causeFallDamage", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private double flowFall(double distance) {
        return (Object) this instanceof Player player ? Math.max(0, distance - Flow.forgiven(player)) : distance;
    }
}

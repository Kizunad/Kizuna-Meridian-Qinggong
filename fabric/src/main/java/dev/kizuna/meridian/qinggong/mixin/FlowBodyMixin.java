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
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 连贯移动：滑铲时人矮下来；动作给速度的时候方向键不再往上加。 */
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
}

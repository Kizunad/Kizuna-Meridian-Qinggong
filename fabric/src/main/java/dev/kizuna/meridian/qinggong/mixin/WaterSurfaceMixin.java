package dev.kizuna.meridian.qinggong.mixin;

import dev.kizuna.meridian.qinggong.QinggongWaterRun;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 水上漂：对正在水上漂的人，水面多一层碰撞；只在人从上面来时才挡（从水里往上不卡头）。 */
@Mixin(LiquidBlock.class)
public abstract class WaterSurfaceMixin {
    @Inject(method = "getCollisionShape", at = @At("HEAD"), cancellable = true)
    private void qinggongWaterSurface(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context,
                                      CallbackInfoReturnable<VoxelShape> result) {
        // 只认带实体的碰撞上下文；脚在水面层之上才托住。
        if (context instanceof EntityCollisionContext entityContext && entityContext.getEntity() != null
                && context.isAbove(QinggongWaterRun.SURFACE, pos, true /* defaultValue */)
                && QinggongWaterRun.standsOnWater(entityContext.getEntity(), level, pos)) {
            result.setReturnValue(QinggongWaterRun.SURFACE);
        }
    }
}

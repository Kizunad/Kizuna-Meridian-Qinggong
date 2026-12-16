package dev.kizuna.meridian.qinggong.mixin;

import dev.kizuna.meridian.qinggong.QinggongWaterRun;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 水上漂从高处落到水面：结算摔落前交给水上漂判一下，不太猛就照原版落水不摔。 */
@Mixin(ServerPlayer.class)
public abstract class WaterLandingMixin {
    /** 着地那一刻、摔落伤害结算之前。 */
    @Inject(method = "checkFallDamage", at = @At("HEAD"))
    private void qinggongWaterLanding(double y, boolean onGround, BlockState state, BlockPos pos, CallbackInfo info) {
        if (onGround) {
            QinggongWaterRun.landing((ServerPlayer) (Object) this, pos);
        }
    }
}

package dev.kizuna.meridian.qinggong.clienttest.mixin;

import dev.kizuna.meridian.qinggong.QinggongWallRun;
import dev.kizuna.meridian.qinggong.clienttest.WallRunEnds;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 只在实拍测试里：记下沿墙跑为什么结束，断言失败时一起报出来；正式包不带这份记录。 */
@Mixin(value = QinggongWallRun.class, remap = false)
abstract class WallRunEndMixin {
    /** 每 tick 推进返回了结束原因就记下。 */
    @Inject(method = "advance", at = @At("RETURN"))
    private static void meridianQinggongClienttest$ended(CallbackInfoReturnable<String> info) {
        if (info.getReturnValue() != null) {
            WallRunEnds.record(info.getReturnValue());
        }
    }

    /** 松轻功键：在跑才算一次结束。 */
    @Inject(method = "stop", at = @At("HEAD"))
    private static void meridianQinggongClienttest$released(ServerPlayer player, CallbackInfo info) {
        if (QinggongWallRun.running(player)) {
            WallRunEnds.record("松键");
        }
    }

    /** 按跳跃蹬开：在跑才算一次结束。 */
    @Inject(method = "kick", at = @At("HEAD"))
    private static void meridianQinggongClienttest$kicked(ServerPlayer player, CallbackInfoReturnable<Boolean> info) {
        if (QinggongWallRun.running(player)) {
            WallRunEnds.record("蹬开");
        }
    }
}

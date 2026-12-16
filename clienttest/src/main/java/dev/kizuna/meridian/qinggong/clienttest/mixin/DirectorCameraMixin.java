package dev.kizuna.meridian.qinggong.clienttest.mixin;

import dev.kizuna.meridian.qinggong.clienttest.ClientCamera;
import net.minecraft.client.Camera;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 实拍机位：摄像机照常对齐本人之后，有机位就改写成机位的位置和朝向，并标成离体，好画出本人。 */
@Mixin(Camera.class)
abstract class DirectorCameraMixin {
    @Shadow
    private boolean detached;

    @Shadow
    protected abstract void setPosition(Vec3 position);

    @Shadow
    protected abstract void setRotation(float yRot, float xRot);

    /** 对齐实体收尾时套用连拍机位；没开机位什么也不做。 */
    @Inject(method = "alignWithEntity", at = @At("TAIL"))
    private void meridianQinggongClienttest$director(float partialTicks, CallbackInfo info) {
        ClientCamera.Pose pose = ClientCamera.pose();
        if (pose == null) {
            return;
        }
        setRotation(pose.yaw(), pose.pitch());
        setPosition(pose.eye());
        detached = true;
    }
}

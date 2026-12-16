package dev.kizuna.meridian.qinggong.clienttest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

import java.util.function.UnaryOperator;

/**
 * 实拍用的机位：镜头实体始终是本人（原版只在镜头实体是本人时才收键位、才上报位置、才画出本人），
 * 只把渲染用的摄像机挪走：每帧截图前定好机位点和朝向，由 DirectorCameraMixin 在摄像机对齐实体之后改写。
 * 这样侧面、侧后 45°、远景全景都能摆，不受第三人称只能贴在身后、身前的限制。
 */
public final class ClientCamera {
    private static final double DEGREES = 180 / Math.PI;
    private static final float RIGHT_ANGLE = 90;

    /** 此刻生效的机位；没有就照常跟人。只在客户端线程读写。 */
    private static Pose current;

    /** 摄像机的位置与朝向（原版角度约定：yaw 绕竖轴，pitch 抬头为负）。 */
    public record Pose(Vec3 eye, float yaw, float pitch) {
    }

    /** 一个机位：名字进帧文件名；机位点和对准点都按人此刻脚下的位置算（定机位就不理会脚下）。 */
    record Shot(String name, UnaryOperator<Vec3> eye, UnaryOperator<Vec3> target) {
        /** 按本机玩家此刻的位置摆好机位。 */
        void aim(Minecraft client, ClientCamera camera) {
            Vec3 feet = client.player.position();
            camera.aim(eye.apply(feet), target.apply(feet));
        }
    }

    private ClientCamera() {
    }

    /** 摄像机混入每帧取用的机位；没开机位时为空。 */
    public static Pose pose() {
        return current;
    }

    /** 开机位：切到第三人称（摄像机离体，本人才画得出来），机位在第一次截帧前摆好。 */
    static ClientCamera place(ClientGameTestContext context) {
        context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
        return new ClientCamera();
    }

    /** 把机位挪到 eye、对准 target；在截帧的同一次客户端调用里用。 */
    void aim(Vec3 eye, Vec3 target) {
        Vec3 look = target.subtract(eye);
        double flat = Math.sqrt(look.x * look.x + look.z * look.z);
        float yaw = (float) (Math.atan2(look.z, look.x) * DEGREES) - RIGHT_ANGLE;
        float pitch = (float) (-Math.atan2(look.y, flat) * DEGREES);
        current = new Pose(eye, yaw, pitch);
    }

    /** 拍完：撤掉机位，摄像机照常跟人。 */
    void remove(ClientGameTestContext context) {
        context.runOnClient(client -> current = null);
    }
}

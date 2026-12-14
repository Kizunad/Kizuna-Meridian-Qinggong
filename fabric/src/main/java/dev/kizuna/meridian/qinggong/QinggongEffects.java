package dev.kizuna.meridian.qinggong;

import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;

/** 轻功状态效果。效果本身没有逐 tick 行为，只是按键触发的许可。 */
public final class QinggongEffects {
    public static final String NAMESPACE = "meridian_qinggong";
    public static final Identifier QINGGONG_ID = Identifier.fromNamespaceAndPath(NAMESPACE, "qinggong");
    /** 月白色，和原版各药水（尤其水下呼吸）分得开；轻身散的瓶色与服药粒子也取这里。 */
    private static final int COLOR = 0xABCFE0;

    private static Holder<MobEffect> qinggong;

    private QinggongEffects() {
        // 只有注册表登记。
    }

    /** 公共初始化里登记一次。 */
    public static void register() {
        // 效果只作许可，登记为有益状态；显示名与图标由资源包提供。
        qinggong = Registry.registerForHolder(BuiltInRegistries.MOB_EFFECT, QINGGONG_ID,
                new MobEffect(MobEffectCategory.BENEFICIAL, COLOR) {});
    }

    public static Holder<MobEffect> qinggong() {
        // 登记之前调用说明初始化顺序错了，直接报错。
        if (qinggong == null) {
            throw new IllegalStateException("轻功效果尚未登记");
        }
        return qinggong;
    }
}

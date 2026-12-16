package dev.kizuna.meridian.qinggong;

import java.util.Optional;

/** 五套真炁轻功。学会后被动生效，不占技能轮盘；真炁境才能用。ID 写进身体进度，改名要保留旧 ID。 */
public enum QinggongArt {
    /** 踏空二段跳：离地后再按跳跃，空中再起一次。 */
    AIR_STEP("air_step"),
    /** 水上漂：疾跑踏上水面不沉，停下就沉。 */
    WATER_RUN("water_run"),
    /** 飞檐走壁：沿墙面横向跑。 */
    WALL_RUN("wall_run"),
    /** 快速爬墙：现有攀爬的升级。 */
    FAST_CLIMB("fast_climb"),
    /** 高处缓落滑翔：下落中按住跳跃，张身前滑，落地不摔伤。 */
    GLIDE("glide");

    private final String id;

    QinggongArt(String id) {
        this.id = id;
    }

    /** 写进身体进度、语言键和图鉴的短 ID。 */
    public String id() {
        return id;
    }

    /** 按短 ID 找；旧存档里不认识的 ID 跳过，不报错。 */
    public static Optional<QinggongArt> byId(String id) {
        // 逐个比对，五项用不着建表。
        for (QinggongArt art : values()) {
            if (art.id.equals(id)) {
                return Optional.of(art);
            }
        }
        return Optional.empty();
    }
}

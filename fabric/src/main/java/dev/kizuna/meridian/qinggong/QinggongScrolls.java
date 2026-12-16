package dev.kizuna.meridian.qinggong;

import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.loot.v3.LootTableEvents;
import net.fabricmc.fabric.api.loot.v3.LootTableSource;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.storage.loot.LootPool;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.entries.LootItem;
import net.minecraft.world.level.storage.loot.predicates.LootItemRandomChanceCondition;

import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 五套真炁轻功各一张卷轴：物品身份、创造栏位置、遗迹箱子里的来源。
 * 放哪几张箱子表、概率多少是待定文档里的草案（orch 12-17 rev 489），定了再改这里。
 */
public final class QinggongScrolls {
    /** 每张箱子表各抽一次的概率，和真炁残卷同一档占位值。 */
    public static final float CHEST_CHANCE = 0.12f;
    /** 卷轴和功法卷放在同一个创造栏里。 */
    private static final ResourceKey<CreativeModeTab> TECHNIQUE_TAB = ResourceKey.create(Registries.CREATIVE_MODE_TAB,
            Identifier.fromNamespaceAndPath("meridian_technique", "techniques"));
    /** 各套卷轴放进哪几张原版箱子表：踏空在高处虚空边，水上漂在海边，走壁在高墙大宅，快爬在矿井地下，滑翔在雪山崖顶。 */
    public static final Map<QinggongArt, Set<Identifier>> CHESTS = new EnumMap<>(Map.of(
            QinggongArt.AIR_STEP, chests("end_city_treasure", "stronghold_corridor"),
            QinggongArt.WATER_RUN, chests("shipwreck_supply", "buried_treasure", "underwater_ruin_big"),
            QinggongArt.WALL_RUN, chests("woodland_mansion", "village/village_weaponsmith", "pillager_outpost"),
            QinggongArt.FAST_CLIMB, chests("abandoned_mineshaft", "simple_dungeon", "ancient_city"),
            QinggongArt.GLIDE, chests("igloo_chest", "ruined_portal", "jungle_temple")));
    private static final Map<QinggongArt, Item> ITEMS = new EnumMap<>(QinggongArt.class);
    /** 本次加载里胜出资源来自原版实验包的战利品表。扫描目录和 MODIFY 回调在同一加载线程上先后执行，按线程各存一份。 */
    private static final ThreadLocal<Set<Identifier>> FEATURE_PACK_TABLES = ThreadLocal.withInitial(HashSet::new);

    private QinggongScrolls() {
        // 物品只在模组初始化时登记一次。
    }

    /** 登记五件卷轴、放进创造栏、接上箱子来源。 */
    public static void register() {
        // 物品 ID 是「<套>_scroll」，和语言键、贴图同名。
        for (QinggongArt art : QinggongArt.values()) {
            Identifier id = id(art);
            ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, id);
            ITEMS.put(art, Registry.register(BuiltInRegistries.ITEM, id, new QinggongScrollItem(art, key)));
        }
        CreativeModeTabEvents.modifyOutputEvent(TECHNIQUE_TAB).register(output -> {
            // 排在功法卷之后，按五套的声明顺序。
            for (QinggongArt art : QinggongArt.values()) {
                output.accept(ITEMS.get(art));
            }
        });
        LootTableEvents.MODIFY.register((key, table, source, registries) -> {
            // 只往原版的表里加（含原版实验包改过的）；数据包替换过的表不动。每套一个独立池，不改原有抽取。
            if (isVanilla(key.identifier(), source)) {
                addPools(key.identifier(), table);
            }
        });
    }

    /** 某套卷轴的物品。 */
    public static Item item(QinggongArt art) {
        return ITEMS.get(art);
    }

    /** 某套卷轴的物品 ID，客户端图鉴也用它画图标。 */
    public static Identifier id(QinggongArt art) {
        return Identifier.fromNamespaceAndPath(QinggongEffects.NAMESPACE, art.id() + "_scroll");
    }

    /** 记下一张战利品表胜出资源的包来源，由 LootTablePackMixin 在扫描目录时调用。 */
    public static void recordLootTablePack(Identifier tableId, PackSource pack) {
        // 每次扫描都按本次胜出的资源重写，上一个世界启用过的实验包不会带到下一次加载。
        if (pack == PackSource.FEATURE) {
            FEATURE_PACK_TABLES.get().add(tableId);
        } else {
            FEATURE_PACK_TABLES.get().remove(tableId);
        }
    }

    private static boolean isVanilla(Identifier tableId, LootTableSource source) {
        // Fabric API 的 LootTableSource 把原版实验包（如 trade_rebalance，GameTest 世界开着）覆盖的表报成 DATA_PACK，
        // 废弃矿井等表因此认不出是原版。按扫描时记下的包来源补判，和 Progression 残卷注入同一办法。
        if (source.isBuiltin()) {
            return true;
        }
        return source == LootTableSource.DATA_PACK && FEATURE_PACK_TABLES.get().contains(tableId);
    }

    private static void addPools(Identifier tableId, LootTable.Builder table) {
        // 一张表可能是几套的来源，各加各的池。
        for (Map.Entry<QinggongArt, Set<Identifier>> entry : CHESTS.entrySet()) {
            if (entry.getValue().contains(tableId)) {
                table.withPool(LootPool.lootPool()
                        .when(LootItemRandomChanceCondition.randomChance(CHEST_CHANCE))
                        .add(LootItem.lootTableItem(ITEMS.get(entry.getKey()))));
            }
        }
    }

    private static Set<Identifier> chests(String... paths) {
        // 原版箱子表都在 minecraft:chests/ 下。
        return Set.copyOf(List.of(paths).stream()
                .map(path -> Identifier.fromNamespaceAndPath("minecraft", "chests/" + path)).toList());
    }
}

package quest_framework.flood.registry

import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.item.CreativeModeTabs
import net.minecraft.world.item.Item
import net.minecraft.world.item.Rarity
import net.minecraft.core.Registry
import quest_framework.flood.QuestFramework
import quest_framework.flood.admin.AdminWandItem
import net.minecraft.world.item.ArmorItem
import quest_framework.flood.item.DummyArmorItem
import quest_framework.flood.item.DummyConsumableQuestItem
import quest_framework.flood.item.DummyQuestBlockItem
import quest_framework.flood.item.DummyQuestItem

/**
 * Registers the fixed item shells available to data-defined quest items.
 * Runtime quest definitions customize these shells through NBT and renderers.
 */
object ModItems {
	val ADMIN_WAND: Item = AdminWandItem(
		Item.Properties()
			.stacksTo(1)
			.rarity(Rarity.EPIC),
	)
	val DUMMY_ITEM: Item = DummyQuestItem(Item.Properties().stacksTo(64))
	val DUMMY_KEY: Item = DummyQuestItem(Item.Properties().stacksTo(16))
	val DUMMY_TOOL: Item = DummyQuestItem(Item.Properties().durability(1024), mineable = true)
	val DUMMY_WEAPON: Item = DummyQuestItem(Item.Properties().durability(1024), mineable = true)
	val DUMMY_FOOD: Item = DummyConsumableQuestItem(Item.Properties().stacksTo(64), drink = false)
	val DUMMY_DRINK: Item = DummyConsumableQuestItem(Item.Properties().stacksTo(16), drink = true)
	val DUMMY_BLOCK_ITEM: Item = DummyQuestBlockItem(ModBlocks.DUMMY_BLOCK, Item.Properties().stacksTo(64))
	val DUMMY_TORCH_ITEM: Item = DummyQuestBlockItem(ModBlocks.DUMMY_TORCH_BLOCK, Item.Properties().stacksTo(64))
	val DUMMY_STAIRS_ITEM: Item = DummyQuestBlockItem(ModBlocks.DUMMY_STAIRS_BLOCK, Item.Properties().stacksTo(64))
	val DUMMY_WALL_ITEM: Item = DummyQuestBlockItem(ModBlocks.DUMMY_WALL_BLOCK, Item.Properties().stacksTo(64))
	val DUMMY_FENCE_ITEM: Item = DummyQuestBlockItem(ModBlocks.DUMMY_FENCE_BLOCK, Item.Properties().stacksTo(64))
	val DUMMY_DOOR_ITEM: Item = DummyQuestBlockItem(ModBlocks.DUMMY_DOOR_BLOCK, Item.Properties().stacksTo(64))
	val DUMMY_SLAB_ITEM: Item = DummyQuestBlockItem(ModBlocks.DUMMY_SLAB_BLOCK, Item.Properties().stacksTo(64))
	val DUMMY_CARPET_ITEM: Item = DummyQuestBlockItem(ModBlocks.DUMMY_CARPET_BLOCK, Item.Properties().stacksTo(64))

	val DUMMY_HELMET: Item = DummyArmorItem(ArmorItem.Type.HELMET, Item.Properties().durability(1024))
	val DUMMY_CHESTPLATE: Item = DummyArmorItem(ArmorItem.Type.CHESTPLATE, Item.Properties().durability(1024))
	val DUMMY_LEGGINGS: Item = DummyArmorItem(ArmorItem.Type.LEGGINGS, Item.Properties().durability(1024))
	val DUMMY_BOOTS: Item = DummyArmorItem(ArmorItem.Type.BOOTS, Item.Properties().durability(1024))

	fun register() {
		Registry.register(BuiltInRegistries.ITEM, QuestFramework.id("admin_wand"), ADMIN_WAND)
		Registry.register(BuiltInRegistries.ITEM, QuestFramework.id("dummy_item"), DUMMY_ITEM)
		Registry.register(BuiltInRegistries.ITEM, QuestFramework.id("dummy_key"), DUMMY_KEY)
		Registry.register(BuiltInRegistries.ITEM, QuestFramework.id("dummy_tool"), DUMMY_TOOL)
		Registry.register(BuiltInRegistries.ITEM, QuestFramework.id("dummy_weapon"), DUMMY_WEAPON)
		Registry.register(BuiltInRegistries.ITEM, QuestFramework.id("dummy_food"), DUMMY_FOOD)
		Registry.register(BuiltInRegistries.ITEM, QuestFramework.id("dummy_drink"), DUMMY_DRINK)
		Registry.register(BuiltInRegistries.ITEM, QuestFramework.id("dummy_block_item"), DUMMY_BLOCK_ITEM)
		Registry.register(BuiltInRegistries.ITEM, QuestFramework.id("dummy_torch"), DUMMY_TORCH_ITEM)
		Registry.register(BuiltInRegistries.ITEM, QuestFramework.id("dummy_stairs"), DUMMY_STAIRS_ITEM)
		Registry.register(BuiltInRegistries.ITEM, QuestFramework.id("dummy_wall"), DUMMY_WALL_ITEM)
		Registry.register(BuiltInRegistries.ITEM, QuestFramework.id("dummy_fence"), DUMMY_FENCE_ITEM)
		Registry.register(BuiltInRegistries.ITEM, QuestFramework.id("dummy_door"), DUMMY_DOOR_ITEM)
		Registry.register(BuiltInRegistries.ITEM, QuestFramework.id("dummy_slab"), DUMMY_SLAB_ITEM)
		Registry.register(BuiltInRegistries.ITEM, QuestFramework.id("dummy_carpet"), DUMMY_CARPET_ITEM)
		Registry.register(BuiltInRegistries.ITEM, QuestFramework.id("dummy_helmet"), DUMMY_HELMET)
		Registry.register(BuiltInRegistries.ITEM, QuestFramework.id("dummy_chestplate"), DUMMY_CHESTPLATE)
		Registry.register(BuiltInRegistries.ITEM, QuestFramework.id("dummy_leggings"), DUMMY_LEGGINGS)
		Registry.register(BuiltInRegistries.ITEM, QuestFramework.id("dummy_boots"), DUMMY_BOOTS)

		ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.TOOLS_AND_UTILITIES).register { entries ->
			entries.accept(ADMIN_WAND)
			entries.accept(DUMMY_ITEM)
			entries.accept(DUMMY_KEY)
			entries.accept(DUMMY_TOOL)
			entries.accept(DUMMY_WEAPON)
			entries.accept(DUMMY_FOOD)
			entries.accept(DUMMY_DRINK)
			entries.accept(DUMMY_BLOCK_ITEM)
			entries.accept(DUMMY_TORCH_ITEM)
			entries.accept(DUMMY_STAIRS_ITEM)
			entries.accept(DUMMY_WALL_ITEM)
			entries.accept(DUMMY_FENCE_ITEM)
			entries.accept(DUMMY_DOOR_ITEM)
			entries.accept(DUMMY_SLAB_ITEM)
			entries.accept(DUMMY_CARPET_ITEM)
			entries.accept(DUMMY_HELMET)
			entries.accept(DUMMY_CHESTPLATE)
			entries.accept(DUMMY_LEGGINGS)
			entries.accept(DUMMY_BOOTS)
		}
	}
}

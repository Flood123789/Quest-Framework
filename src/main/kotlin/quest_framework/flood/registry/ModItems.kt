package quest_framework.flood.registry

import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.item.CreativeModeTabs
import net.minecraft.world.item.Item
import net.minecraft.world.item.Rarity
import net.minecraft.core.Registry
import quest_framework.flood.QuestFramework
import quest_framework.flood.admin.AdminWandItem
import quest_framework.flood.item.DummyQuestItem

object ModItems {
	val ADMIN_WAND: Item = AdminWandItem(
		Item.Properties()
			.stacksTo(1)
			.rarity(Rarity.EPIC),
	)
	val DUMMY_ITEM: Item = DummyQuestItem(Item.Properties().stacksTo(64))
	val DUMMY_KEY: Item = DummyQuestItem(Item.Properties().stacksTo(16))
	val DUMMY_TOOL: Item = DummyQuestItem(Item.Properties().stacksTo(1))
	val DUMMY_WEAPON: Item = DummyQuestItem(Item.Properties().stacksTo(1))
	val DUMMY_BLOCK_ITEM: Item = DummyQuestItem(Item.Properties().stacksTo(64))

	fun register() {
		Registry.register(BuiltInRegistries.ITEM, QuestFramework.id("admin_wand"), ADMIN_WAND)
		Registry.register(BuiltInRegistries.ITEM, QuestFramework.id("dummy_item"), DUMMY_ITEM)
		Registry.register(BuiltInRegistries.ITEM, QuestFramework.id("dummy_key"), DUMMY_KEY)
		Registry.register(BuiltInRegistries.ITEM, QuestFramework.id("dummy_tool"), DUMMY_TOOL)
		Registry.register(BuiltInRegistries.ITEM, QuestFramework.id("dummy_weapon"), DUMMY_WEAPON)
		Registry.register(BuiltInRegistries.ITEM, QuestFramework.id("dummy_block_item"), DUMMY_BLOCK_ITEM)

		ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.TOOLS_AND_UTILITIES).register { entries ->
			entries.accept(ADMIN_WAND)
			entries.accept(DUMMY_ITEM)
			entries.accept(DUMMY_KEY)
			entries.accept(DUMMY_TOOL)
			entries.accept(DUMMY_WEAPON)
			entries.accept(DUMMY_BLOCK_ITEM)
		}
	}
}

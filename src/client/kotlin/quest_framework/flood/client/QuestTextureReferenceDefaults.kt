package quest_framework.flood.client

import quest_framework.flood.item.QuestItemDefinition

/** Chooses a sensible vanilla texture reference for each dummy item shape. */
object QuestTextureReferenceDefaults {
	fun forItem(item: QuestItemDefinition): String =
		when (item.baseDummyItem) {
			"dummy_helmet" -> "minecraft:item/iron_helmet"
			"dummy_chestplate" -> "minecraft:item/iron_chestplate"
			"dummy_leggings" -> "minecraft:item/iron_leggings"
			"dummy_boots" -> "minecraft:item/iron_boots"
			"dummy_weapon" -> "minecraft:item/iron_sword"
			"dummy_tool" -> ironToolFor(item.id.ifBlank { item.displayName })
			"dummy_key" -> "minecraft:item/tripwire_hook"
			"dummy_food" -> "minecraft:item/apple"
			"dummy_drink" -> "minecraft:item/honey_bottle"
			"dummy_item" -> "minecraft:item/paper"
			else -> ""
		}

	private fun ironToolFor(value: String): String {
		val id = value.lowercase()
		return when {
			"pick" in id -> "minecraft:item/iron_pickaxe"
			"shovel" in id || "spade" in id -> "minecraft:item/iron_shovel"
			"hoe" in id -> "minecraft:item/iron_hoe"
			"axe" in id -> "minecraft:item/iron_axe"
			"sword" in id || "blade" in id -> "minecraft:item/iron_sword"
			else -> "minecraft:item/iron_pickaxe"
		}
	}
}

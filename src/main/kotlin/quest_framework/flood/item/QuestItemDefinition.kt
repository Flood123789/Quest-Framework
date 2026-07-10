package quest_framework.flood.item

import quest_framework.flood.quest.QuestDefinition

class QuestItemDefinition {
	var id: String = ""
	var baseItem: String = ""
	var baseDummyItem: String = "dummy_item"
	var displayName: String = ""
	var lore: MutableList<String> = mutableListOf()
	var behavior: String = ""
	var targetPlace: String = ""
	var targetAnchor: String = ""
	var cleanup: String = "remove_on_complete"
	var texturePrompt: String = ""
	var textureSet: String = ""
	// Vanilla/mod block id whose 3D model a dummy block item renders with.
	var blockShape: String = ""
	// Resource path of an existing texture (any loaded mod or vanilla) sent to
	// the image model as the layout reference to restyle.
	var referenceTexture: String = ""
	var textureVersion: Int = 0
	var activeTextureVersion: Int = 0
	var attackDamage: Double = 0.0
	var attackSpeed: Double = 0.0
	var armor: Double = 0.0
	var armorToughness: Double = 0.0
	var durability: Int = 0
	var miningSpeed: Double = 0.0
	var glint: Boolean = false
	var enchantments: MutableMap<String, Int> = linkedMapOf()

	fun normalize(): QuestItemDefinition {
		id = QuestDefinition.sanitizeId(id, "item")
		baseItem = baseItem.trim()
		baseDummyItem = QuestDefinition.sanitizeId(baseDummyItem, "dummy_item")
		displayName = displayName.ifBlank { id }.trim()
		lore = lore.map { it.trim() }.filter { it.isNotBlank() }.toMutableList()
		behavior = QuestDefinition.sanitizeId(behavior, "")
		targetPlace = QuestDefinition.sanitizeId(targetPlace, "")
		targetAnchor = QuestDefinition.sanitizeId(targetAnchor, "")
		cleanup = QuestDefinition.sanitizeId(cleanup, "remove_on_complete")
		texturePrompt = texturePrompt.trim()
		textureSet = QuestDefinition.sanitizeId(textureSet, "")
		blockShape = blockShape.trim().lowercase()
		referenceTexture = referenceTexture.trim().lowercase()
		textureVersion = textureVersion.coerceAtLeast(0)
		activeTextureVersion = activeTextureVersion.coerceIn(0, textureVersion)
		attackDamage = attackDamage.coerceIn(0.0, 1024.0)
		attackSpeed = attackSpeed.coerceIn(0.0, 16.0)
		armor = armor.coerceIn(0.0, 30.0)
		armorToughness = armorToughness.coerceIn(0.0, 20.0)
		durability = durability.coerceIn(0, 1024)
		miningSpeed = miningSpeed.coerceIn(0.0, 64.0)
		enchantments = enchantments.entries
			.filter { it.key.isNotBlank() }
			.associate { entry ->
				val id = entry.key.trim().lowercase().let { if (it.contains(':')) it else "minecraft:$it" }
				id to entry.value.coerceIn(1, 255)
			}
			.toMutableMap()
		return this
	}
}

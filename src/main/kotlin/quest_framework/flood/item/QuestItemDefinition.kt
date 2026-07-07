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
		return this
	}
}

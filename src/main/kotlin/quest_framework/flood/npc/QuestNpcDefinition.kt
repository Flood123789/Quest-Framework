package quest_framework.flood.npc

class QuestNpcDefinition {
	var schemaVersion: Int = 1
	var questId: String = ""
	var npcId: String = ""
	var displayName: String = ""
	var role: String = "main"
	var personality: String = "Helpful, grounded, and aware of the quest."
	var description: String = "A quest character who can guide players without spoiling every answer."
	var dialogueStyle: String = "Roleplay in character with natural, specific wording. Sound like a person in the world, not a quest menu."
	var speechExamples: MutableList<String> = mutableListOf()
	var fallbackDialogue: MutableMap<String, MutableList<String>> = linkedMapOf()
	var entityUuid: String = ""
	var entityType: String = "minecraft:villager"
	var dimension: String = "minecraft:overworld"
	var x: Double = 0.0
	var y: Double = 0.0
	var z: Double = 0.0
	var yaw: Float = 0.0f
	var hasStartPosition: Boolean = false
	var startDimension: String = ""
	var startX: Double = 0.0
	var startY: Double = 0.0
	var startZ: Double = 0.0
	var startYaw: Float = 0.0f
	var fixedFallbackLine: String = "I am still gathering my thoughts. Ask me about the quest in a moment."
	var movement: MutableList<QuestNpcMovementStep> = mutableListOf()

	fun normalize(): QuestNpcDefinition {
		questId = sanitizeId(questId, "default_quest")
		npcId = sanitizeId(npcId, "npc")
		displayName = displayName.ifBlank { npcId }.trim()
		role = role.ifBlank { "main" }.trim().lowercase()
		personality = personality.ifBlank { "Helpful, grounded, and aware of the quest." }.trim()
		description = description.ifBlank { "A quest character who can guide players without spoiling every answer." }.trim()
		dialogueStyle = dialogueStyle.ifBlank { "Roleplay in character with natural, specific wording. Sound like a person in the world, not a quest menu." }.trim()
		speechExamples = speechExamples.map { it.trim() }.filter { it.isNotBlank() }.take(8).toMutableList()
		fallbackDialogue = fallbackDialogue
			.mapKeys { sanitizeId(it.key, "") }
			.filterKeys { it.isNotBlank() }
			.mapValues { entry -> entry.value.map { it.trim() }.filter { it.isNotBlank() }.take(12).toMutableList() }
			.filterValues { it.isNotEmpty() }
			.toMutableMap()
		entityUuid = entityUuid.trim()
		entityType = entityType.ifBlank { "minecraft:villager" }.trim().lowercase()
		dimension = dimension.ifBlank { "minecraft:overworld" }.trim()
		if (!hasStartPosition) {
			startDimension = dimension
			startX = x
			startY = y
			startZ = z
			startYaw = yaw
			hasStartPosition = true
		}
		startDimension = startDimension.ifBlank { dimension }.trim()
		fixedFallbackLine = fixedFallbackLine.ifBlank { "I am still gathering my thoughts. Ask me about the quest in a moment." }.trim()
		movement = movement
			.map { it.normalize() }
			.filter { it.stage.isNotBlank() }
			.sortedWith(compareBy({ it.stage }, { it.order }, { it.name }))
			.toMutableList()
		return this
	}

	companion object {
		fun sanitizeId(value: String, fallback: String): String {
			val sanitized = value.trim()
				.lowercase()
				.replace(Regex("[^a-z0-9_.-]"), "_")
				.trim('_')
			return sanitized.ifBlank { fallback }
		}
	}
}

class QuestNpcMovementStep {
	var stage: String = ""
	var name: String = ""
	var dimension: String = "minecraft:overworld"
	var x: Double = 0.0
	var y: Double = 0.0
	var z: Double = 0.0
	var order: Int = 0
	var speed: Double = 0.9
	var teleportFallback: Boolean = true

	fun normalize(): QuestNpcMovementStep {
		stage = QuestNpcDefinition.sanitizeId(stage, "")
		name = QuestNpcDefinition.sanitizeId(name, stage.ifBlank { "waypoint" })
		dimension = dimension.ifBlank { "minecraft:overworld" }.trim()
		order = order.coerceAtLeast(0)
		speed = speed.coerceIn(0.1, 2.0)
		return this
	}
}

package quest_framework.flood.npc

/**
 * Persistent identity, characterization, location, and movement for a quest
 * NPC. [entityUuid] links this definition to the live Minecraft entity.
 */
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
	var entityType: String = "quest-framework:person"
	/** Optional Minecraft account name whose skin is rendered on Person entities. */
	var skinName: String = ""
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
	var lookAtPlayer: Boolean = true
	var wanderMode: Boolean = false
	var wanderRadius: Double = 8.0
	/** If enabled, the live quest-spawned entity is removed when the quest completes. */
	var despawnOnQuestComplete: Boolean = false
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
		entityType = entityType.ifBlank { "quest-framework:person" }.trim().lowercase()
		skinName = PersonSkinNames.normalize(skinName)
		dimension = dimension.ifBlank { "minecraft:overworld" }.trim()
		if (!hasStartPosition) {
			// Older definitions predate explicit start positions. Their current
			// position becomes the initial reset point during migration.
			startDimension = dimension
			startX = x
			startY = y
			startZ = z
			startYaw = yaw
			hasStartPosition = true
		}
		startDimension = startDimension.ifBlank { dimension }.trim()
		fixedFallbackLine = fixedFallbackLine.ifBlank { "I am still gathering my thoughts. Ask me about the quest in a moment." }.trim()
		wanderRadius = wanderRadius.coerceIn(2.0, 64.0)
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

/** One ordered waypoint activated when its named quest stage is entered. */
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

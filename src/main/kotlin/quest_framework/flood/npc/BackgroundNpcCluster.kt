package quest_framework.flood.npc

import java.util.UUID

/** Generated identity/personality for one ambient NPC in a cluster. */
data class BackgroundNpcCharacter(
	val name: String,
	val personality: String,
	val role: String,
	val skinName: String = "",
)

/** Authoring definition for a crowd of ambient, shared-memory NPCs. */
class BackgroundNpcCluster {
	var clusterId: String = ""
	var questId: String = ""
	var clusterPrompt: String = "Friendly villagers and merchants going about their day in town."
	var count: Int = 5
	var entityType: String = "quest-framework:person"
	var dimension: String = "minecraft:overworld"
	var centerX: Double = 0.0
	var centerY: Double = 0.0
	var centerZ: Double = 0.0
	var radius: Double = 24.0
	var behaviorMode: String = "wander" // wander, poi, or path
	var allowedPlaces: MutableList<String> = mutableListOf()
	var forbiddenPlaces: MutableList<String> = mutableListOf()
	var cannedDialogue: MutableList<String> = mutableListOf(
		"Fine day in town, isn't it?",
		"Keep your wits about you out there.",
		"Just minding my own business today.",
		"Welcome traveler!"
	)
	var lookAtPlayer: Boolean = true
	var despawnOnQuestComplete: Boolean = true

	fun normalize(): BackgroundNpcCluster {
		clusterId = QuestNpcDefinition.sanitizeId(clusterId, "cluster")
		questId = QuestNpcDefinition.sanitizeId(questId, "global")
		clusterPrompt = clusterPrompt.ifBlank { "Friendly villagers and merchants going about their day in town." }.trim()
		count = count.coerceIn(1, 32)
		entityType = entityType.ifBlank { "quest-framework:person" }.trim().lowercase()
		dimension = dimension.ifBlank { "minecraft:overworld" }.trim()
		radius = radius.coerceIn(4.0, 128.0)
		behaviorMode = behaviorMode.ifBlank { "wander" }.trim().lowercase()
		return this
	}
}

/** Runtime binding between a generated character and its live entity. */
data class BackgroundNpcInstance(
	val entityUuid: UUID,
	val clusterId: String,
	val character: BackgroundNpcCharacter,
	val homeX: Double,
	val homeY: Double,
	val homeZ: Double,
)

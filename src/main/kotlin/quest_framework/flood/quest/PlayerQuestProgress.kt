package quest_framework.flood.quest

/** Serializable collection of every quest state belonging to one player. */
class PlayerQuestProgress {
	var schemaVersion: Int = 1
	var playerId: String = ""
	var quests: MutableMap<String, QuestProgress> = linkedMapOf()

	fun normalize(): PlayerQuestProgress {
		quests = quests.mapKeys { QuestDefinition.sanitizeId(it.key, "quest") }
			.mapValues { it.value.normalize() }
			.toMutableMap()
		return this
	}
}

/** Mutable runtime state for one player participating in one quest. */
class QuestProgress {
	var questId: String = ""
	var active: Boolean = false
	var completed: Boolean = false
	var currentStage: String = ""
	var completedObjectives: MutableSet<String> = linkedSetOf()
	var objectiveProgress: MutableMap<String, Int> = linkedMapOf()
	/** Snapshot of vanilla statistics/XP when an objective becomes active. */
	var objectiveBaselines: MutableMap<String, Int> = linkedMapOf()
	var rewardedStages: MutableSet<String> = linkedSetOf()

	fun normalize(): QuestProgress {
		questId = QuestDefinition.sanitizeId(questId, "quest")
		currentStage = QuestDefinition.sanitizeId(currentStage, "")
		completedObjectives = completedObjectives.map { QuestDefinition.sanitizeId(it, "") }.filter { it.isNotBlank() }.toMutableSet()
		objectiveProgress = objectiveProgress
			.mapKeys { QuestDefinition.sanitizeId(it.key, "") }
			.filterKeys { it.isNotBlank() }
			.mapValues { it.value.coerceAtLeast(0) }
			.toMutableMap()
		objectiveBaselines = objectiveBaselines
			.mapKeys { QuestDefinition.sanitizeId(it.key, "") }
			.filterKeys { it.isNotBlank() }
			.mapValues { it.value.coerceAtLeast(0) }
			.toMutableMap()
		rewardedStages = rewardedStages.map { QuestDefinition.sanitizeId(it, "") }.filter { it.isNotBlank() }.toMutableSet()
		return this
	}
}

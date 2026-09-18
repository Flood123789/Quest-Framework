package quest_framework.flood.quest

/** Read-only-shaped network projection used by the client quest-log screen. */
class QuestLogSnapshot {
	var activeQuests: MutableList<QuestLogActiveEntry> = mutableListOf()
	var completedQuests: MutableList<QuestLogCompletedEntry> = mutableListOf()
}

/** Player-facing summary of one active quest and its current stage. */
class QuestLogActiveEntry {
	var questId: String = ""
	var title: String = ""
	var description: String = ""
	var currentStageId: String = ""
	var currentStageSummary: String = ""
	var objectives: MutableList<QuestLogObjectiveEntry> = mutableListOf()
}

/** Display state for one objective in an active quest-log entry. */
class QuestLogObjectiveEntry {
	var id: String = ""
	var description: String = ""
	var completed: Boolean = false
	var progressText: String = ""
}

/** Minimal display record for a completed quest. */
class QuestLogCompletedEntry {
	var questId: String = ""
	var title: String = ""
	var description: String = ""
	var completionMessage: String = ""
}

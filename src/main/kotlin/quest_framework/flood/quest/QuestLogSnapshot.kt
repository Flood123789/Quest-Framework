package quest_framework.flood.quest

class QuestLogSnapshot {
	var activeQuests: MutableList<QuestLogActiveEntry> = mutableListOf()
	var completedQuests: MutableList<QuestLogCompletedEntry> = mutableListOf()
}

class QuestLogActiveEntry {
	var questId: String = ""
	var title: String = ""
	var description: String = ""
	var currentStageId: String = ""
	var currentStageSummary: String = ""
	var objectives: MutableList<QuestLogObjectiveEntry> = mutableListOf()
}

class QuestLogObjectiveEntry {
	var id: String = ""
	var description: String = ""
	var completed: Boolean = false
	var progressText: String = ""
}

class QuestLogCompletedEntry {
	var questId: String = ""
	var title: String = ""
	var description: String = ""
	var completionMessage: String = ""
}

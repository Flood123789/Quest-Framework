package quest_framework.flood.editor

import quest_framework.flood.admin.WandSelectionState
import quest_framework.flood.item.QuestItemContainerReference
import quest_framework.flood.npc.QuestNpcDefinition
import quest_framework.flood.place.PlaceDefinition
import quest_framework.flood.quest.QuestDefinition
import quest_framework.flood.quest.QuestValidationReport

class QuestEditorSnapshot {
	var quests: MutableList<QuestDefinition> = mutableListOf()
	var places: MutableList<PlaceDefinition> = mutableListOf()
	var npcs: MutableList<QuestNpcDefinition> = mutableListOf()
	var containers: MutableList<QuestItemContainerReference> = mutableListOf()
	var selection: QuestEditorWandSelection = QuestEditorWandSelection()
	var validationReports: MutableList<QuestEditorValidationReport> = mutableListOf()
	var setupTasks: MutableList<QuestEditorSetupTask> = mutableListOf()
}

class QuestEditorWandSelection {
	var mode: String = ""
	var dimension: String = ""
	var first: QuestEditorBlockPos? = null
	var second: QuestEditorBlockPos? = null
	var targetEntity: QuestEditorTargetEntity? = null

	companion object {
		fun from(state: WandSelectionState): QuestEditorWandSelection =
			QuestEditorWandSelection().apply {
				mode = state.mode.id
				dimension = state.dimension
				first = state.firstPos?.let { QuestEditorBlockPos(it.x, it.y, it.z) }
				second = state.secondPos?.let { QuestEditorBlockPos(it.x, it.y, it.z) }
				targetEntity = state.targetEntity?.let {
					QuestEditorTargetEntity().apply {
						uuid = it.uuid.toString()
						typeId = it.typeId
						displayName = it.displayName
						dimension = it.dimension
					}
				}
			}
	}
}

class QuestEditorBlockPos(
	var x: Int = 0,
	var y: Int = 0,
	var z: Int = 0,
)

class QuestEditorTargetEntity {
	var uuid: String = ""
	var typeId: String = ""
	var displayName: String = ""
	var dimension: String = ""
}

class QuestEditorValidationReport {
	var questId: String = ""
	var summary: String = ""
	var errors: Int = 0
	var warnings: Int = 0
	var valid: Boolean = true
	var issues: MutableList<QuestEditorValidationIssue> = mutableListOf()

	companion object {
		fun from(report: QuestValidationReport): QuestEditorValidationReport =
			QuestEditorValidationReport().apply {
				questId = report.questId
				summary = report.summary()
				errors = report.errors
				warnings = report.warnings
				valid = report.isValid
				issues = report.issues.map {
					QuestEditorValidationIssue().apply {
						severity = it.severity.name
						path = it.path
						message = it.message
					}
				}.toMutableList()
			}
	}
}

class QuestEditorValidationIssue {
	var severity: String = ""
	var path: String = ""
	var message: String = ""
}

class QuestEditorSetupTask {
	var questId: String = ""
	var category: String = ""
	var id: String = ""
	var detail: String = ""
}

class QuestEditorDraftRequest {
	var questId: String = ""
	var title: String = ""
	var description: String = ""
	var stageBeats: String = ""
	var npcs: String = ""
	var placesAndAnchors: String = ""
	var itemsAndRewards: String = ""
	var mobsAndChallenges: String = ""
	var tone: String = ""
}

class QuestEditorDraftPreview {
	var questId: String = ""
	var title: String = ""
	var summary: String = ""
	var description: String = ""
	var stageBeats: String = ""
	var npcs: String = ""
	var placesAndAnchors: String = ""
	var itemsAndRewards: String = ""
	var mobsAndChallenges: String = ""
	var tone: String = ""

	fun normalize(): QuestEditorDraftPreview {
		questId = QuestDefinition.sanitizeId(questId, "")
		title = title.trim()
		summary = summary.trim()
		description = description.trim()
		stageBeats = stageBeats.trim()
		npcs = npcs.trim()
		placesAndAnchors = placesAndAnchors.trim()
		itemsAndRewards = itemsAndRewards.trim()
		mobsAndChallenges = mobsAndChallenges.trim()
		tone = tone.trim()
		return this
	}
}

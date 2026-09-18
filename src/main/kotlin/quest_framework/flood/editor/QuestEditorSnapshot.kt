package quest_framework.flood.editor

import quest_framework.flood.admin.WandSelectionState
import quest_framework.flood.item.QuestItemContainerReference
import quest_framework.flood.npc.QuestNpcDefinition
import quest_framework.flood.place.PlaceDefinition
import quest_framework.flood.quest.QuestDefinition
import quest_framework.flood.quest.QuestValidationReport

/** Authoritative server snapshot sent to populate or refresh the editor UI. */
class QuestEditorSnapshot {
	var quests: MutableList<QuestDefinition> = mutableListOf()
	var places: MutableList<PlaceDefinition> = mutableListOf()
	var npcs: MutableList<QuestNpcDefinition> = mutableListOf()
	var containers: MutableList<QuestItemContainerReference> = mutableListOf()
	var selection: QuestEditorWandSelection = QuestEditorWandSelection()
	var validationReports: MutableList<QuestEditorValidationReport> = mutableListOf()
	var setupTasks: MutableList<QuestEditorSetupTask> = mutableListOf()
}

/** Network-safe projection of the server's per-player admin-wand selection. */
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

/** Integer block position used in editor packets without Minecraft codecs. */
class QuestEditorBlockPos(
	var x: Int = 0,
	var y: Int = 0,
	var z: Int = 0,
)

/** Selected entity identity shown by the editor's setup controls. */
class QuestEditorTargetEntity {
	var uuid: String = ""
	var typeId: String = ""
	var displayName: String = ""
	var dimension: String = ""
}

/** Network form of a validation report, including individual issues. */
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

/** One editor-displayable validation message and its model path. */
class QuestEditorValidationIssue {
	var severity: String = ""
	var path: String = ""
	var message: String = ""
}

/** Concrete in-world authoring step still needed for a quest definition. */
class QuestEditorSetupTask {
	var questId: String = ""
	var category: String = ""
	var id: String = ""
	var detail: String = ""
}

/** Structured author input sent to AI-assisted quest drafting. */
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
	var flowSections: MutableList<QuestEditorFlowSection> = mutableListOf()
}

/** One ordered story beat from the Flow tab's easy-mode quest builder. */
class QuestEditorFlowSection {
	var title: String = ""
	var what: String = ""
	var location: String = ""
	var who: String = ""

	fun normalize(index: Int): QuestEditorFlowSection {
		title = title.trim().ifBlank { "Section ${index + 1}" }
		what = what.trim()
		location = location.trim()
		who = who.trim()
		return this
	}
}

/** Editable planning summary produced before generating a full quest. */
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

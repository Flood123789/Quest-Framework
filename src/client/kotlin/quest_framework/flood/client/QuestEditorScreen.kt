package quest_framework.flood.client

import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import quest_framework.flood.editor.QuestEditorDraftPreview
import quest_framework.flood.editor.QuestEditorBlockPos
import quest_framework.flood.editor.QuestEditorDraftRequest
import quest_framework.flood.editor.QuestEditorFlowSection
import quest_framework.flood.editor.QuestEditorNetworking
import quest_framework.flood.editor.QuestEditorSnapshot
import quest_framework.flood.item.QuestItemContainerReference
import quest_framework.flood.item.QuestItemDefinition
import quest_framework.flood.npc.QuestNpcDefinition
import quest_framework.flood.npc.QuestNpcMovementStep
import quest_framework.flood.npc.PersonSkinNames
import quest_framework.flood.place.PlaceAnchor
import quest_framework.flood.place.PlaceBounds
import quest_framework.flood.place.PlaceDefinition
import quest_framework.flood.quest.QuestDefinition
import quest_framework.flood.quest.QuestInteractionAction
import quest_framework.flood.quest.QuestMobDrop
import quest_framework.flood.quest.QuestMobSpawn
import quest_framework.flood.quest.QuestObjective
import quest_framework.flood.quest.QuestReward
import quest_framework.flood.quest.QuestStage
import quest_framework.flood.texture.QuestTextureService

/**
 * Multi-tab in-game authoring UI over a mutable copy of [QuestEditorSnapshot].
 *
 * The screen rebuilds vanilla widgets when tabs or selections change. Helpers
 * below are grouped into layout, model selection/mutation, server operations,
 * and custom drawing sections to keep this otherwise large screen navigable.
 */
class QuestEditorScreen(
	private var snapshot: QuestEditorSnapshot,
	private var status: String,
) : Screen(Component.literal("Quest Framework Editor")) {
	private enum class Tab(val label: String) {
		DRAFT("Draft"),
		QUESTS("Quest"),
		FLOW("Flow"),
		STAGES("Stage"),
		ITEMS("Item"),
		MOBS("Mob"),
		ACTIONS("Act"),
		PLACES("Place"),
		NPCS("NPCs"),
		PATHS("Paths"),
		VALIDATE("Check"),
	}
	private enum class ObjectiveFieldFilter(val label: String) {
		ALL("All Fields"),
		KILL_MOBS("Kill Mobs"),
		COLLECT_DROPS("Collect Drops"),
		NPC("NPC / Talk"),
		LOCATION("Location"),
		QUEST_ITEM("Quest Item"),
		VANILLA_TARGET("Vanilla Target"),
		TIMED("Timed / Survive"),
	}

	private data class Label(val text: String, val x: Int, val y: Int, val color: Int = 0xFFE6E6E6.toInt())
	private data class TexturePreview(val key: String, val x: Int, val y: Int, val size: Int)
	private data class ScrollIndicator(
		val key: String,
		val x: Int,
		val y: Int,
		val h: Int,
		val total: Int,
		val rows: Int,
		val page: Int,
	)
	private data class FlowBox(
		val title: String,
		val lines: List<String>,
		val x: Int,
		val y: Int,
		val w: Int,
		val h: Int,
		val fill: Int,
		val border: Int,
	)
	private data class FlowEdge(val x1: Int, val y1: Int, val x2: Int, val y2: Int, val color: Int)
	private data class FlowSectionHitbox(val index: Int, val x: Int, val y: Int, val w: Int, val h: Int)
	private data class FlowSectionSpec(val title: String, val what: String, val location: String, val who: String)
	private data class FlowExample(
		val id: String,
		val title: String,
		val description: String,
		val tone: String,
		val sections: List<FlowSectionSpec>,
	)

	private val formRow = 52
	private val formBlock = 64

	private var tab: Tab = Tab.QUESTS
	private var selectedQuestIndex = 0
	private var selectedStageIndex = 0
	private var selectedObjectiveIndex = 0
	private var selectedItemIndex = 0
	private var selectedRewardIndex = 0
	private var selectedSpawnIndex = 0
	private var selectedDropIndex = 0
	private var selectedActionIndex = 0
	private var selectedPlaceIndex = 0
	private var selectedAnchorIndex = 0
	private var selectedNpcIndex = 0
	private var selectedMovementIndex = 0
	private var objectiveFieldFilter = ObjectiveFieldFilter.ALL
	private var containerCount = 1
	private var pendingDeleteQuestId: String? = null
	private val expandedSets = mutableSetOf<String>()
	private var editingAnchorPlaceId = ""
	private var editingAnchorOriginalKey = ""
	private var editingAnchorName = ""
	private var itemListPage = 0
	private val listPages = mutableMapOf<String, Int>()
	private var draftQuestId = ""
	private var draftTitle = ""
	private var draftDescription = ""
	private var draftStageBeats = ""
	private var draftNpcs = ""
	private var draftPlacesAndAnchors = ""
	private var draftItemsAndRewards = ""
	private var draftMobsAndChallenges = ""
	private var draftTone = ""
	private var draftPreviewSummary = ""
	private var flowEditMode = false
	private var flowEditQuestId = ""
	private var selectedFlowSectionIndex = 0
	private var draggingFlowSectionIndex = -1
	private var nextFlowExampleIndex = 0
	private val easyFlowSections = mutableListOf<QuestEditorFlowSection>()
	private var dirty = false

	private val labels = mutableListOf<Label>()
	private val overlayLabels = mutableListOf<Label>()
	private val texturePreviews = mutableListOf<TexturePreview>()
	private val scrollIndicators = mutableListOf<ScrollIndicator>()
	private val flowBoxes = mutableListOf<FlowBox>()
	private val flowEdges = mutableListOf<FlowEdge>()
	private val flowSectionHitboxes = mutableListOf<FlowSectionHitbox>()

	override fun init() {
		rebuild()
	}

	override fun isPauseScreen(): Boolean = false

	fun replaceSnapshot(next: QuestEditorSnapshot, nextStatus: String) {
		val questId = selectedQuest()?.id
		val stageId = selectedStage()?.id
		val placeId = selectedPlace()?.id
		val npcKey = selectedNpc()?.let { "${it.questId}/${it.npcId}" }
		snapshot = next
		status = nextStatus
		dirty = false
		selectedQuestIndex = snapshot.quests.indexOfFirst { it.id == questId }.takeIf { it >= 0 } ?: selectedQuestIndex
		selectedStageIndex = selectedQuest()?.stages?.indexOfFirst { it.id == stageId }?.takeIf { it >= 0 } ?: selectedStageIndex
		selectedPlaceIndex = snapshot.places.indexOfFirst { it.id == placeId }.takeIf { it >= 0 } ?: selectedPlaceIndex
		selectedNpcIndex = snapshot.npcs.indexOfFirst { "${it.questId}/${it.npcId}" == npcKey }.takeIf { it >= 0 } ?: selectedNpcIndex
		editingAnchorPlaceId = ""
		editingAnchorOriginalKey = ""
		editingAnchorName = ""
		rebuild()
	}

	fun applyDraftPreview(preview: QuestEditorDraftPreview, nextStatus: String) {
		if (preview.questId.isNotBlank()) draftQuestId = preview.questId
		if (preview.title.isNotBlank()) draftTitle = preview.title
		if (preview.description.isNotBlank()) draftDescription = preview.description
		if (preview.stageBeats.isNotBlank()) draftStageBeats = preview.stageBeats
		if (preview.npcs.isNotBlank()) draftNpcs = preview.npcs
		if (preview.placesAndAnchors.isNotBlank()) draftPlacesAndAnchors = preview.placesAndAnchors
		if (preview.itemsAndRewards.isNotBlank()) draftItemsAndRewards = preview.itemsAndRewards
		if (preview.mobsAndChallenges.isNotBlank()) draftMobsAndChallenges = preview.mobsAndChallenges
		if (preview.tone.isNotBlank()) draftTone = preview.tone
		draftPreviewSummary = preview.summary.ifBlank { preview.description }
		status = nextStatus
		tab = Tab.DRAFT
		rebuild()
	}

	// ---- Screen/widget layout ----
	private fun rebuild() {
		clearWidgets()
		labels.clear()
		overlayLabels.clear()
		texturePreviews.clear()
		scrollIndicators.clear()
		flowBoxes.clear()
		flowEdges.clear()
		flowSectionHitboxes.clear()
		clampSelections()
		buildChrome()
		when (tab) {
			Tab.DRAFT -> buildDraftTab()
			Tab.QUESTS -> buildQuestsTab()
			Tab.FLOW -> buildFlowTab()
			Tab.STAGES -> buildStagesTab()
			Tab.ITEMS -> buildItemsTab()
			Tab.MOBS -> buildMobsTab()
			Tab.ACTIONS -> buildActionsTab()
			Tab.PLACES -> buildPlacesTab()
			Tab.NPCS -> buildNpcsTab()
			Tab.PATHS -> buildPathsTab()
			Tab.VALIDATE -> buildValidateTab()
		}
	}

	private fun buildChrome() {
		var x = 8
		val tabWidth = ((width - 16) / Tab.entries.size).coerceIn(30, 68)
		Tab.entries.forEach { current ->
			val label = if (current == tab) "*${current.label}" else current.label
			button(label, x, 24, tabWidth - 2, 20) {
				tab = current
				rebuild()
			}
			x += tabWidth
		}

		val buttonY = 4
		button("Refresh", width - 318, buttonY, 62, 18) {
			QuestEditorClientNetworking.requestSync()
			status = "Refreshing editor data..."
		}
		button("Save", width - 252, buttonY, 54, 18) { saveCurrent() }
		button("Start", width - 194, buttonY, 48, 18) {
			selectedQuest()?.let { sendCommand("qf quest start ${it.id}") }
		}
		button("Status", width - 142, buttonY, 52, 18) { sendCommand("qf quest status") }
		button("Close", width - 86, buttonY, 72, 18) { onClose() }
		buildQuickAddBar()
	}

	private fun bodyY(): Int = if (width < 390) 106 else 84

	private fun buildQuickAddBar() {
		var y = 48
		var x = 8
		fun add(label: String, buttonWidth: Int = 50, onPress: () -> Unit) {
			if (x + buttonWidth > width - 8) {
				x = 8
				y += 20
			}
			button(label, x, y, buttonWidth, 18, onPress)
			x += buttonWidth + 4
		}

		add("+Stage", 56) {
			selectedQuest()?.let {
				addStage(it)
				tab = Tab.STAGES
				rebuild()
			}
		}
		add("+Obj", 50) {
			ensureStage()?.let {
				addObjective(it)
				tab = Tab.STAGES
				rebuild()
			}
		}
		add("+Item", 54) {
			selectedQuest()?.let {
				addQuestItem(it)
				tab = Tab.ITEMS
				rebuild()
			}
		}
		add("+Mob", 52) {
			ensureStage()?.let {
				addSpawn(it)
				tab = Tab.MOBS
				rebuild()
			}
		}
		add("+Interact", 72) {
			ensureStage()?.let {
				addAction(it)
				tab = Tab.ACTIONS
				rebuild()
			}
		}
		add("+NPC", 50) {
			addNpc()
			tab = Tab.NPCS
			rebuild()
		}
	}

	private fun buildDraftTab() {
		val x = 10
		var y = bodyY()
		section("AI Quest Draft", x, y - 14)
		info("Leave anything blank and the AI will fill it in. A fully blank draft creates a random quest.", x, y + 2)
		y += 26
		textField("Quest ID", draftQuestId, x, y, 150) { draftQuestId = it }
		textField("Title", draftTitle, x + 164, y, 220) { draftTitle = it }
		textField("Tone", draftTone, x + 398, y, width - x - 412) { draftTone = it }
		y += formRow
		textField("Detailed Quest Description", draftDescription, x, y, width - 20) { draftDescription = it }
		y += formRow
		textField("Stages / Beats", draftStageBeats, x, y, width - 20) { draftStageBeats = it }
		y += formRow
		textField("NPCs", draftNpcs, x, y, (width - 30) / 2) { draftNpcs = it }
		textField("Places / Anchors", draftPlacesAndAnchors, x + (width - 10) / 2, y, (width - 30) / 2) { draftPlacesAndAnchors = it }
		y += formRow
		textField("Items / Rewards", draftItemsAndRewards, x, y, (width - 30) / 2) { draftItemsAndRewards = it }
		textField("Mobs / Challenges", draftMobsAndChallenges, x + (width - 10) / 2, y, (width - 30) / 2) { draftMobsAndChallenges = it }
		y += 38
		button("Autofill Places", x, y, 104, 20) {
			draftPlacesAndAnchors = snapshot.places.joinToString("; ") { place ->
				"${place.id}: ${place.anchors.keys.joinToString(", ").ifBlank { "needs anchors" }}"
			}
			rebuild()
		}
		button("Use Quest Style", x + 112, y, 104, 20) {
			val quest = selectedQuest()
			if (quest != null) {
				draftDescription = quest.description
				draftStageBeats = quest.stages.joinToString("; ") { "${it.id}: ${it.summary}" }
				draftItemsAndRewards = quest.items.joinToString("; ") { "${it.id}: ${it.displayName}" }
				draftTitle = draftTitle.ifBlank { "${quest.title} Remix" }
				rebuild()
			}
		}
		button("Random Quest", x + 224, y, 100, 20) {
			clearDraftFields()
			previewDraftQuest()
		}
		button("Generate Quest", x + 332, y, 116, 20) {
			generateDraftQuest()
		}
		button("Clear Fields", x + 456, y, 90, 20) {
			clearDraftFields()
			rebuild()
		}
		button("AI Models", x + 554, y, 80, 20) {
			sendCommand("qf config models")
		}
		button("Premium Gen", x + 642, y, 96, 20) {
			sendCommand("qf config questgen premium")
			status = "Quest generation set to paid model."
		}
		button("Example", x + 746, y, 82, 20) {
			loadNextFlowExample(openFlowEditor = false)
			rebuild()
		}
		y += 34
		if (draftPreviewSummary.isNotBlank()) {
			section("Story Preview", x, y - 12)
			wrappedLines(draftPreviewSummary, ((width - 20) / 6).coerceAtLeast(24)).take(3).forEachIndexed { index, line ->
				info(line, x, y + index * 12)
			}
			y += formRow
		}
		info("After generation, define or adjust any places and anchors the validation tab reports as missing.", x, y)
		y += 24
		buildSetupChecklist(null, x, y, 8)
	}

	private fun buildQuestsTab() {
		val leftX = 10
		val bodyY = bodyY()
		val leftW = 168
		section("Quest Files", leftX, bodyY - 14)
		button("New Quest", leftX, bodyY, 80, 20) {
			addQuest()
			rebuild()
		}
		button("Duplicate", leftX + 88, bodyY, 80, 20) {
			duplicateQuest()
			rebuild()
		}
		val deleteTarget = selectedQuest()?.id
		button(if (pendingDeleteQuestId != null && pendingDeleteQuestId == deleteTarget) "Confirm?" else "Delete", leftX, bodyY + 22, 80, 20) {
			if (deleteTarget == null) {
				return@button
			}
			if (pendingDeleteQuestId == deleteTarget) {
				pendingDeleteQuestId = null
				QuestEditorClientNetworking.deleteQuest(deleteTarget)
				status = "Deleting quest $deleteTarget..."
			} else {
				pendingDeleteQuestId = deleteTarget
				status = "Click Delete again to permanently remove quest '$deleteTarget'."
			}
			rebuild()
		}
		pagedList("quests_main", snapshot.quests, selectedQuestIndex, leftX, bodyY + 48, leftW, 9, { it.id }) { index, _ ->
				selectedQuestIndex = index
				pendingDeleteQuestId = null
				rebuild()
		}

		val quest = selectedQuest() ?: return
		val formX = 194
		var y = bodyY
		section("Overview", formX, y - 14)
		textField("Quest ID", quest.id, formX, y, 180) { quest.id = it; markDirty() }
		textField("Title", quest.title, formX + 196, y, width - formX - 210) { quest.title = it; markDirty() }
		y += formRow
		textField("Description", quest.description, formX, y, width - formX - 14) { quest.description = it; markDirty() }
		y += formRow
		textField("Start Stage", quest.startStage, formX, y, 180) { quest.startStage = it; markDirty() }
		textField("Completion Message", quest.completionMessage, formX + 196, y, width - formX - 210) { quest.completionMessage = it; markDirty() }
		y += formRow
		info("Stages: ${quest.stages.size}    Items: ${quest.items.size}    NPC definitions in files: ${snapshot.npcs.count { it.questId == quest.id }}", formX, y)
		y += 24
		button("Save Quest", formX, y, 92, 20) { saveQuest(quest) }
		button("Validate", formX + 100, y, 80, 20) {
			sendCommand("qf quest validate ${quest.id}")
			tab = Tab.VALIDATE
			rebuild()
		}
		button("Reload Quests", formX + 188, y, 102, 20) {
			sendCommand("qf quest reload")
			QuestEditorClientNetworking.requestSync()
		}
	}

	private fun buildFlowTab() {
		val leftX = 10
		val bodyY = bodyY()
		section("Quest Flow", leftX, bodyY - 14)
		pagedList("quests_flow", snapshot.quests, selectedQuestIndex, leftX, bodyY, 168, 12, { it.id }) { index, _ ->
				selectedQuestIndex = index
				selectedStageIndex = 0
				flowEditMode = false
				draggingFlowSectionIndex = -1
				rebuild()
		}

		val quest = selectedQuest()
		val chartX = 194
		button(if (flowEditMode) "View Only" else "Edit Flow", chartX, bodyY, 82, 20) {
			if (flowEditMode) {
				flowEditMode = false
				draggingFlowSectionIndex = -1
				status = "Flow returned to view-only mode."
			} else {
				initializeEasyFlow(quest)
				flowEditMode = true
				status = "Easy Flow editing enabled. Generate Quest applies the draft through AI."
			}
			rebuild()
		}
		info(
			if (flowEditMode) "EDITING - drag sections to reorder" else "VIEW ONLY - click Edit Flow to make an AI-assisted draft",
			chartX + 92,
			bodyY + 6,
		)

		if (flowEditMode) {
			buildEasyFlowEditor(chartX, bodyY + 30)
			return
		}

		quest ?: run {
			info("Create or load a quest to see its flow.", 194, bodyY)
			return
		}
		var chartY = bodyY + 30
		section("${quest.title.ifBlank { quest.id }} Flow", chartX, chartY - 14)
		info("Start: ${quest.startStage.ifBlank { "first stage" }}    Stages: ${quest.stages.size}    Items: ${quest.items.size}    NPCs: ${snapshot.npcs.count { it.questId == quest.id }}", chartX, chartY + 2)
		chartY += 26

		if (quest.stages.isEmpty()) {
			info("No stages yet. Add stages to build a quest flow.", chartX, chartY)
			return
		}

		val availableW = (width - chartX - 14).coerceAtLeast(360)
		val gap = 14
		val stageW = 184
		val sideW = ((availableW - stageW - gap * 2) / 2).coerceAtLeast(96)
		val objectiveX = chartX + stageW + gap
		val elementX = objectiveX + sideW + gap
		val boxH = 72
		val rowGap = 22
		val maxRows = ((height - chartY - 42) / (boxH + rowGap)).coerceIn(1, 10)
		val flowKey = "flow_chart_${quest.id}"
		val flowPages = ((quest.stages.size - 1) / maxRows + 1).coerceAtLeast(1)
		val flowPage = (listPages[flowKey] ?: (selectedStageIndex / maxRows).coerceAtLeast(0)).coerceIn(0, flowPages - 1)
		listPages[flowKey] = flowPage
		val stageOffset = flowPage * maxRows
		val stages = quest.stages.drop(stageOffset).take(maxRows)
		val rowCenters = mutableMapOf<String, Pair<Int, Int>>()

		stages.forEachIndexed { index, stage ->
			val globalIndex = stageOffset + index
			val y = chartY + index * (boxH + rowGap)
			val isStart = stage.id == quest.startStage || (quest.startStage.isBlank() && globalIndex == 0)
			val stageFill = if (isStart) 0xAA283F2F.toInt() else 0xAA20252D.toInt()
			val stageBorder = if (globalIndex == selectedStageIndex) 0xFFFFD37A.toInt() else if (isStart) 0xFF8FD18F.toInt() else 0xFF7E8A96.toInt()
			rowCenters[stage.id] = chartX + stageW / 2 to y + boxH / 2

			addFlowBox(
				title = stage.id,
				lines = listOf(
					truncate(stage.summary.ifBlank { "No summary" }, 28),
					"next: ${stage.nextStage.ifBlank { "complete" }}",
				),
				x = chartX,
				y = y,
				w = stageW,
				h = boxH,
				fill = stageFill,
				border = stageBorder,
			)
			addFlowBox(
				title = "Objectives",
				lines = flowObjectiveLines(stage),
				x = objectiveX,
				y = y,
				w = sideW,
				h = boxH,
				fill = 0xAA162533.toInt(),
				border = 0xFF6CA6D9.toInt(),
			)
			addFlowBox(
				title = "Elements",
				lines = flowElementLines(quest, stage),
				x = elementX,
				y = y,
				w = sideW,
				h = boxH,
				fill = 0xAA2D2234.toInt(),
				border = 0xFFD698C8.toInt(),
			)
			flowEdges.add(FlowEdge(chartX + stageW, y + boxH / 2, objectiveX, y + boxH / 2, 0xFF6CA6D9.toInt()))
			flowEdges.add(FlowEdge(objectiveX + sideW, y + boxH / 2, elementX, y + boxH / 2, 0xFFD698C8.toInt()))
		}

		stages.forEach { stage ->
			val next = stage.nextStage.takeIf { it.isNotBlank() } ?: return@forEach
			val from = rowCenters[stage.id] ?: return@forEach
			val to = rowCenters[next] ?: return@forEach
			flowEdges.add(FlowEdge(from.first, from.second + boxH / 2 - 4, to.first, to.second - boxH / 2 + 4, 0xFFFFD37A.toInt()))
		}

		if (quest.stages.size > stages.size) {
			val controlX = chartX + availableW - 20
			button("^", controlX, chartY, 18, 18) {
				listPages[flowKey] = (flowPage - 1).coerceAtLeast(0)
				rebuild()
			}
			button("v", controlX, chartY + (stages.size - 1) * (boxH + rowGap) + boxH - 18, 18, 18) {
				listPages[flowKey] = (flowPage + 1).coerceAtMost(flowPages - 1)
				rebuild()
			}
			scrollIndicators.add(ScrollIndicator(flowKey, controlX + 7, chartY + 20, (stages.size * (boxH + rowGap) - rowGap - 40).coerceAtLeast(12), quest.stages.size, maxRows, flowPage))
			info("Showing stages ${stageOffset + 1}-${stageOffset + stages.size}/${quest.stages.size}.", chartX, chartY + stages.size * (boxH + rowGap) + 6)
		}
		info("Green border marks the start stage. Yellow border marks the currently selected stage.", chartX, height - 30)
	}

	private fun buildEasyFlowEditor(chartX: Int, topY: Int) {
		button("+ Section", chartX, topY, 78, 20) {
			if (easyFlowSections.size < 20) {
				easyFlowSections.add(QuestEditorFlowSection().normalize(easyFlowSections.size))
				selectedFlowSectionIndex = easyFlowSections.lastIndex
				status = "Added a Flow section."
				rebuild()
			}
		}
		button("Remove", chartX + 86, topY, 70, 20) {
			if (easyFlowSections.isNotEmpty()) {
				easyFlowSections.removeAt(selectedFlowSectionIndex.coerceIn(0, easyFlowSections.lastIndex))
				selectedFlowSectionIndex = selectedFlowSectionIndex.coerceAtMost((easyFlowSections.size - 1).coerceAtLeast(0))
				status = "Removed the selected Flow section."
				rebuild()
			}
		}
		button("Example", chartX + 164, topY, 72, 20) {
			loadNextFlowExample(openFlowEditor = true)
			rebuild()
		}
		button("Generate Quest", chartX + 244, topY, 116, 20) {
			syncDraftFromFlow()
			generateDraftQuest()
		}
		button("<", chartX + 368, topY, 24, 20) { moveSelectedFlowSection(-1) }
		button(">", chartX + 398, topY, 24, 20) { moveSelectedFlowSection(1) }
		info("What + where + who become ordered AI stage instructions.", chartX + 432, topY + 6)

		if (easyFlowSections.isEmpty()) {
			info("Add a section or load an example to begin.", chartX, topY + 34)
			return
		}

		selectedFlowSectionIndex = selectedFlowSectionIndex.coerceIn(0, easyFlowSections.lastIndex)
		val availableW = (width - chartX - 14).coerceAtLeast(300)
		val gap = 8
		val desiredW = 146
		val columns = (availableW / (desiredW + gap)).coerceIn(1, 5)
		val cardW = ((availableW - gap * (columns - 1)) / columns).coerceAtLeast(110)
		val cardH = 64
		val cardsY = topY + 30
		easyFlowSections.forEachIndexed { index, section ->
			section.normalize(index)
			val column = index % columns
			val row = index / columns
			val x = chartX + column * (cardW + gap)
			val y = cardsY + row * (cardH + gap)
			val selected = index == selectedFlowSectionIndex
			addFlowBox(
				title = "${index + 1}. ${section.title}",
				lines = listOf(
					"What: ${section.what.ifBlank { "not described" }}",
					"Where: ${section.location.ifBlank { "not specified" }}",
					"Who: ${section.who.ifBlank { "not specified" }}",
				),
				x = x,
				y = y,
				w = cardW,
				h = cardH,
				fill = if (selected) 0xCC283542.toInt() else 0xAA20252D.toInt(),
				border = if (selected) 0xFFFFD37A.toInt() else 0xFF7E8A96.toInt(),
			)
			flowSectionHitboxes.add(FlowSectionHitbox(index, x, y, cardW, cardH))
			if (index > 0 && column > 0) {
				flowEdges.add(FlowEdge(x - gap, y + cardH / 2, x, y + cardH / 2, 0xFF8FD18F.toInt()))
			}
		}

		val rows = ((easyFlowSections.size - 1) / columns + 1).coerceAtLeast(1)
		val detailsY = cardsY + rows * (cardH + gap) + 8
		val selectedSection = easyFlowSections[selectedFlowSectionIndex]
		section("Selected Section ${selectedFlowSectionIndex + 1}", chartX, detailsY - 12)
		textField("Section title", selectedSection.title, chartX, detailsY, availableW) { selectedSection.title = it }
		textField("What should happen?", selectedSection.what, chartX, detailsY + formRow, availableW) { selectedSection.what = it }
		val half = (availableW - 10) / 2
		textField("Where should it happen? (place / anchor / description)", selectedSection.location, chartX, detailsY + formRow * 2, half) { selectedSection.location = it }
		textField("Who is involved? (NPC / mob / player)", selectedSection.who, chartX + half + 10, detailsY + formRow * 2, half) { selectedSection.who = it }
		info("Drag a card onto another card to reorder it. The arrow buttons provide precise movement.", chartX, detailsY + formRow * 2 + 28)
	}

	private fun addFlowBox(title: String, lines: List<String>, x: Int, y: Int, w: Int, h: Int, fill: Int, border: Int) {
		flowBoxes.add(FlowBox(title, lines, x, y, w, h, fill, border))
	}

	private fun flowObjectiveLines(stage: QuestStage): List<String> {
		if (stage.objectives.isEmpty()) {
			return listOf("No objectives")
		}
		val lines = stage.objectives.take(3).map { objective ->
			truncate("${objective.type}: ${objective.description.ifBlank { objective.id }}", 34)
		}.toMutableList()
		if (stage.objectives.size > 3) {
			lines.add("+${stage.objectives.size - 3} more")
		}
		return lines
	}

	private fun flowElementLines(quest: QuestDefinition, stage: QuestStage): List<String> {
		val npcs = (stage.objectives.map { it.npc } + stage.interactions.map { it.npc })
			.filter { it.isNotBlank() }
			.distinct()
		val items = (
			stage.objectives.map { it.item } +
				stage.rewards.map { it.item } +
				stage.interactions.map { it.item } +
				stage.spawns.flatMap { spawn -> spawn.drops.map { it.item } }
			)
			.filter { it.isNotBlank() }
			.distinct()
		val lines = mutableListOf<String>()
		if (npcs.isNotEmpty()) lines.add("NPCs: ${truncate(npcs.joinToString(", "), 26)}")
		if (items.isNotEmpty()) lines.add("Items: ${truncate(items.joinToString(", "), 26)}")
		if (stage.spawns.isNotEmpty()) lines.add("Mobs: ${truncate(stage.spawns.joinToString(", ") { it.id }, 26)}")
		if (stage.rewards.isNotEmpty()) lines.add("Rewards: ${stage.rewards.size}")
		if (stage.interactions.isNotEmpty()) lines.add("Acts: ${stage.interactions.size}")
		if (lines.isEmpty()) {
			lines.add("No linked elements")
		}
		if (quest.items.isEmpty() && stage.rewards.isNotEmpty()) {
			lines.add("Missing item definitions")
		}
		return lines.take(4)
	}

	private fun buildStagesTab() {
		val quest = selectedQuest() ?: return
		val stage = selectedStage()
		val leftX = 10
		val bodyY = bodyY()
		section("Stages", leftX, bodyY - 14)
		button("Add Stage", leftX, bodyY, 80, 20) {
			addStage(quest)
			rebuild()
		}
		button("Remove", leftX + 88, bodyY, 80, 20) {
			removeStage(quest)
			rebuild()
		}
		pagedList("stages_${quest.id}", quest.stages, selectedStageIndex, leftX, bodyY + 26, 168, 8, { it.id }) { index, _ ->
				selectedStageIndex = index
				selectedObjectiveIndex = 0
				rebuild()
		}

		if (stage == null) {
			info("Add a stage to edit objectives.", 194, bodyY)
			return
		}

		val formX = 194
		var y = bodyY
		section("Stage Details", formX, y - 14)
		textField("Stage ID", stage.id, formX, y, 160) { stage.id = it; markDirty() }
		textField("Summary", stage.summary, formX + 174, y, width - formX - 188) { stage.summary = it; markDirty() }
		y += formRow
		textField("Next Stage", stage.nextStage, formX, y, 160) { stage.nextStage = it; markDirty() }
		textField("Completion Message", stage.completionMessage, formX + 174, y, width - formX - 188) { stage.completionMessage = it; markDirty() }
		y += formRow

		section("Objectives", formX, y - 12)
		pagedList("objectives_${quest.id}_${stage.id}", stage.objectives, selectedObjectiveIndex, formX, y, 150, 6, { it.id.ifBlank { "objective" } }) { index, _ ->
				selectedObjectiveIndex = index
				rebuild()
		}
		button("Add", formX, y + 138, 70, 20) {
			addObjective(stage)
			rebuild()
		}
		button("Remove", formX + 78, y + 138, 72, 20) {
			removeObjective(stage)
			rebuild()
		}

		val objective = selectedObjective() ?: return
		val ox = formX + 166
		var oy = y
		textField("Objective ID", objective.id, ox, oy, 130) { objective.id = it; markDirty() }
		textField("Type", objective.type, ox + 142, oy, 126) { objective.type = it; markDirty() }
		button("Pick", ox + 274, oy, 46, 18) {
			objective.type = nextFrom(objective.type, OBJECTIVE_TYPES)
			markDirty()
			rebuild()
		}
		button("Filter: ${objectiveFieldFilter.label}", ox + 326, oy, 114, 18) {
			objectiveFieldFilter = ObjectiveFieldFilter.entries[(objectiveFieldFilter.ordinal + 1) % ObjectiveFieldFilter.entries.size]
			status = if (objectiveFieldFilter == ObjectiveFieldFilter.ALL) {
				"Objective filter cleared; all fields are visible."
			} else {
				"Showing ${objectiveFieldFilter.label} fields only. Hidden values are preserved."
			}
			rebuild()
		}
		button("Clear", ox + 446, oy, 48, 18) {
			objectiveFieldFilter = ObjectiveFieldFilter.ALL
			status = "Objective filter cleared; all fields are visible."
			rebuild()
		}
		oy += formRow
		textField("Description", objective.description, ox, oy, width - ox - 14) { objective.description = it; markDirty() }
		oy += formRow

		val showAll = objectiveFieldFilter == ObjectiveFieldFilter.ALL
		val showNpc = showAll || objectiveFieldFilter in setOf(ObjectiveFieldFilter.NPC, ObjectiveFieldFilter.QUEST_ITEM)
		val showPlace = showAll || objectiveFieldFilter in setOf(ObjectiveFieldFilter.NPC, ObjectiveFieldFilter.LOCATION, ObjectiveFieldFilter.QUEST_ITEM, ObjectiveFieldFilter.TIMED)
		val showItem = showAll || objectiveFieldFilter in setOf(ObjectiveFieldFilter.KILL_MOBS, ObjectiveFieldFilter.COLLECT_DROPS, ObjectiveFieldFilter.QUEST_ITEM)
		val showMob = showAll || objectiveFieldFilter in setOf(ObjectiveFieldFilter.KILL_MOBS, ObjectiveFieldFilter.COLLECT_DROPS)
		val showEntity = showAll || objectiveFieldFilter in setOf(ObjectiveFieldFilter.KILL_MOBS, ObjectiveFieldFilter.COLLECT_DROPS)
		val showCount = showAll || objectiveFieldFilter in setOf(ObjectiveFieldFilter.KILL_MOBS, ObjectiveFieldFilter.COLLECT_DROPS, ObjectiveFieldFilter.QUEST_ITEM, ObjectiveFieldFilter.VANILLA_TARGET)
		val showRadius = showAll || objectiveFieldFilter in setOf(ObjectiveFieldFilter.KILL_MOBS, ObjectiveFieldFilter.LOCATION, ObjectiveFieldFilter.TIMED)
		val showTarget = showAll || objectiveFieldFilter in setOf(ObjectiveFieldFilter.QUEST_ITEM, ObjectiveFieldFilter.VANILLA_TARGET)
		val showSeconds = showAll || objectiveFieldFilter == ObjectiveFieldFilter.TIMED

		if (showNpc || showPlace) {
			var fieldX = ox
			if (showNpc) {
				textField("NPC", objective.npc, fieldX, oy, 120) { objective.npc = it; markDirty() }
				button("NPC", fieldX, oy + 20, 42, 18) {
					objective.npc = nextNpcId(objective.npc)
					markDirty()
					rebuild()
				}
				fieldX += 132
			}
			if (showPlace) {
				textField("Place", objective.place, fieldX, oy, 120) { objective.place = it; markDirty() }
				textField("Anchor", objective.anchor, fieldX + 132, oy, 120) { objective.anchor = it; markDirty() }
				button("Place", fieldX, oy + 20, 50, 18) {
					objective.place = nextPlaceId(objective.place)
					objective.anchor = nextAnchorId(objective.place, objective.anchor)
					markDirty()
					rebuild()
				}
				button("Anchor", fieldX + 132, oy + 20, 56, 18) {
					objective.anchor = nextAnchorId(objective.place, objective.anchor)
					markDirty()
					rebuild()
				}
			}
			oy += formRow
		}
		if (showItem || showMob || showEntity) {
			var fieldX = ox
			if (showItem) {
				textField("Quest Item / Drop", objective.item, fieldX, oy, 120) { objective.item = it; markDirty() }
				button("Item", fieldX, oy + 20, 44, 18) {
					objective.item = nextQuestItemId(objective.item)
					markDirty()
					rebuild()
				}
				fieldX += 132
			}
			if (showMob) {
				textField("Mob Spawn", objective.mob, fieldX, oy, 120) { objective.mob = it; markDirty() }
				button("Mob", fieldX, oy + 20, 42, 18) {
					objective.mob = nextMobSpawnId(objective.mob)
					markDirty()
					rebuild()
				}
				fieldX += 132
			}
			if (showEntity) {
				textField("Entity Type", objective.entityType, fieldX, oy, 160) { objective.entityType = it; markDirty() }
				button("Entity", fieldX, oy + 20, 54, 18) {
					objective.entityType = nextFrom(objective.entityType, COMMON_ENTITIES)
					markDirty()
					rebuild()
				}
			}
			oy += formRow
		}
		if (showCount || showRadius || showTarget || showSeconds) {
			var fieldX = ox
			if (showCount) {
				intField("Required Count", objective.count, fieldX, oy, 90) { objective.count = it; markDirty() }
				fieldX += 102
			}
			if (showRadius) {
				doubleField("Radius", objective.radius, fieldX, oy, 80) { objective.radius = it; markDirty() }
				fieldX += 92
			}
			if (showTarget) {
				textField("Vanilla Item / Block Target", objective.target, fieldX, oy, 180) { objective.target = it; markDirty() }
				fieldX += 192
			}
			if (showSeconds) {
				intField("Seconds", objective.durationSeconds, fieldX, oy, 80) { objective.durationSeconds = it; markDirty() }
			}
		}
		if (!showAll) {
			info("Filtered view only: unused fields are hidden, not cleared.", ox, height - 30)
		}
	}

	private fun buildItemsTab() {
		val quest = selectedQuest() ?: return
		val stage = selectedStage()
		val leftX = 10
		val bodyY = bodyY()
		section("Quest Items", leftX, bodyY - 14)
		button("Add Item", leftX, bodyY, 80, 20) {
			addQuestItem(quest)
			rebuild()
		}
		button("Remove", leftX + 88, bodyY, 80, 20) {
			removeQuestItem(quest)
			rebuild()
		}
		button("+Armor Set", leftX, bodyY + 22, 80, 20) {
			addItemSet(quest, ARMOR_SET_PIECES, "armor_set")
			rebuild()
		}
		button("+Tool Set", leftX + 88, bodyY + 22, 80, 20) {
			addItemSet(quest, TOOL_SET_PIECES, "tool_set")
			rebuild()
		}
		button("+Block Set", leftX, bodyY + 44, 80, 20) {
			addItemSet(quest, BLOCK_SET_PIECES, "block_set")
			rebuild()
		}
		buildItemList(quest, leftX, bodyY + 70)
		buildReusableItemLibrary(quest, leftX, bodyY + 260)

		val item = selectedItem()
		val formX = 194
		var y = bodyY
		section("Item Definition", formX, y - 14)
		if (item != null) {
			textField("Item ID", item.id, formX, y, 150) { item.id = it; markDirty() }
			textField("Display Name", item.displayName, formX + 164, y, 180) { item.displayName = it; markDirty() }
			textField("Base Minecraft Item", item.baseItem, formX + 358, y, width - formX - 372) { item.baseItem = it; markDirty() }
			y += formRow
			textField("Base Dummy Item", item.baseDummyItem, formX, y, 150) { item.baseDummyItem = it; markDirty() }
			textField("Behavior", item.behavior, formX + 164, y, 180) { item.behavior = it; markDirty() }
			textField("Cleanup", item.cleanup, formX + 358, y, width - formX - 372) { item.cleanup = it; markDirty() }
			button("Pick", formX, y + 20, 46, 18) {
				val oldDefault = QuestTextureReferenceDefaults.forItem(item)
				item.baseDummyItem = nextFrom(item.baseDummyItem, DUMMY_ITEMS)
				if (item.referenceTexture.isBlank() || item.referenceTexture == oldDefault) {
					item.referenceTexture = QuestTextureReferenceDefaults.forItem(item)
				}
				markDirty()
				rebuild()
			}
			button("Pick", formX + 164, y + 20, 46, 18) {
				item.behavior = nextFrom(item.behavior, ITEM_BEHAVIORS)
				markDirty()
				rebuild()
			}
			button("Pick", formX + 358, y + 20, 46, 18) {
				item.cleanup = nextFrom(item.cleanup, CLEANUP_MODES)
				markDirty()
				rebuild()
			}
			y += formRow
			textField("Target Place", item.targetPlace, formX, y, 150) { item.targetPlace = it; markDirty() }
			textField("Target Anchor", item.targetAnchor, formX + 164, y, 150) { item.targetAnchor = it; markDirty() }
			textField("Lore (; separated)", item.lore.joinToString("; "), formX + 328, y, width - formX - 342) {
				item.lore = splitList(it)
				markDirty()
			}
			button("Place", formX, y + 20, 50, 18) {
				item.targetPlace = nextPlaceId(item.targetPlace)
				item.targetAnchor = nextAnchorId(item.targetPlace, item.targetAnchor)
				markDirty()
				rebuild()
			}
			button("Anchor", formX + 164, y + 20, 56, 18) {
				item.targetAnchor = nextAnchorId(item.targetPlace, item.targetAnchor)
				markDirty()
				rebuild()
			}
			y += formRow
			val hasTexture = item.textureVersion > 0
			textField("Texture Prompt (optional nudge)", item.texturePrompt, formX, y, 180) { item.texturePrompt = it; markDirty() }
			doubleField("Atk Dmg", item.attackDamage, formX + 194, y, 50) { item.attackDamage = it; markDirty() }
			doubleField("Atk Spd", item.attackSpeed, formX + 250, y, 50) { item.attackSpeed = it; markDirty() }
			doubleField("Armor", item.armor, formX + 306, y, 50) { item.armor = it; markDirty() }
			doubleField("Tough", item.armorToughness, formX + 362, y, 50) { item.armorToughness = it; markDirty() }
			button(if (item.glint) "Glint: on" else "Glint: off", formX + 418, y, 62, 18) {
				item.glint = !item.glint
				markDirty()
				rebuild()
			}
			button(if (hasTexture) "Reroll Texture" else "Gen Texture", formX + 486, y, 92, 18) {
				saveQuest(quest)
				QuestEditorClientNetworking.rerollTexture(quest, item, item.texturePrompt)
				status = "Requesting texture for ${quest.id}/${item.id}..."
			}
			val textureLabel = if (hasTexture) {
				val active = item.activeTextureVersion.takeIf { it in 1..item.textureVersion } ?: item.textureVersion
				"Tex v$active/${item.textureVersion}"
			} else {
				"No texture yet"
			}
			info(textureLabel, formX + 584, y + 5)
			texturePreviews.add(
				TexturePreview(
					QuestTextureService.textureKey(quest.id, item.id),
					(width - 48).coerceAtMost(formX + 640).coerceAtLeast(formX + 584),
					y + 18,
					32,
				),
			)
			button("Pixels", formX, y + 20, 56, 18) {
				minecraft?.setScreen(TexturePixelEditorScreen(this, quest.id, item.id))
			}
			button("Give Me", formX + 64, y + 20, 60, 18) {
				saveQuest(quest)
				val playerName = minecraft?.player?.gameProfile?.name.orEmpty()
				if (playerName.isNotBlank()) {
					sendCommand("qf item give $playerName ${quest.id} ${item.id}")
					status = "Giving ${quest.id}/${item.id} for testing..."
				}
			}
			button("More...", formX + 132, y + 20, 56, 18) {
				minecraft?.setScreen(QuestItemDetailScreen(this, quest, item))
			}
			button("No Loot", formX + 196, y + 20, 64, 18) {
				removeItemLootReferences(quest, item)
				rebuild()
			}
			if (hasTexture) {
				button("< Ver", formX + 306, y + 20, 48, 18) {
					QuestEditorClientNetworking.cycleTexture(quest.id, item.id, -1)
					status = "Cycling texture version..."
				}
				button("Ver >", formX + 360, y + 20, 48, 18) {
					QuestEditorClientNetworking.cycleTexture(quest.id, item.id, 1)
					status = "Cycling texture version..."
				}
			} else {
				info("Describe the icon look above, then Gen Texture. Blank uses name + lore.", formX + 306, y + 25)
			}
			y += formRow
		} else {
			info("Add an item definition here. It will not become loot unless added below or in Mob drops.", formX, y)
			y += formRow
		}

		section("Stage Loot / Rewards", formX, y)
		y += 16
		button("< Stage", formX, y, 72, 20) {
			selectedStageIndex = (selectedStageIndex - 1).coerceAtLeast(0)
			selectedRewardIndex = 0
			rebuild()
		}
		info("Rewards for: ${stage?.id ?: "no stage"}", formX + 84, y + 6)
		button("Stage >", formX + 250, y, 72, 20) {
			selectedStageIndex = (selectedStageIndex + 1).coerceAtMost((quest.stages.size - 1).coerceAtLeast(0))
			selectedRewardIndex = 0
			rebuild()
		}
		button("Clear Loot", formX + 330, y, 76, 20) {
			clearStageLoot(stage)
			rebuild()
		}
		y += 30
		if (stage == null) {
			buildContainerPanel(quest, item, formX, height - 96)
			return
		}
		pagedList("rewards_${quest.id}_${stage.id}", stage.rewards, selectedRewardIndex, formX, y, 150, 5, { "${it.type}:${it.item}" }) { index, _ ->
				selectedRewardIndex = index
				rebuild()
		}
		button("Add Loot", formX, y + 116, 70, 20) {
			addReward(stage)
			rebuild()
		}
		button("Remove", formX + 78, y + 116, 72, 20) {
			removeReward(stage)
			rebuild()
		}
		val reward = selectedReward()
		if (reward != null) {
			val rx = formX + 166
			textField("Type", reward.type, rx, y, 140) { reward.type = it; markDirty() }
			textField("Item", reward.item, rx + 154, y, 140) { reward.item = it; markDirty() }
			intField("Count", reward.count, rx + 308, y, 70) { reward.count = it; markDirty() }
			doubleField("Percent", reward.percent, rx + 392, y, 80) { reward.percent = it; markDirty() }
			button("Pick", rx, y + 20, 46, 18) {
				reward.type = nextFrom(reward.type, REWARD_TYPES)
				markDirty()
				rebuild()
			}
			button("Item", rx + 154, y + 20, 44, 18) {
				reward.item = nextQuestItemId(reward.item)
				markDirty()
				rebuild()
			}
			textField("Message", reward.message, rx, y + formRow, width - rx - 14) { reward.message = it; markDirty() }
		}
		buildContainerPanel(quest, item, formX, height - 96)
	}

	// Left-hand item list: items sharing a textureSet collapse under one
	// header row, and long lists page 7 rows at a time.
	private fun buildItemList(quest: QuestDefinition, x: Int, top: Int) {
		data class Row(val label: String, val setId: String?, val itemIndex: Int)

		val rows = mutableListOf<Row>()
		val seenSets = mutableSetOf<String>()
		quest.items.forEachIndexed { index, item ->
			val set = item.textureSet
			if (set.isBlank()) {
				rows.add(Row(item.id, null, index))
			} else {
				if (seenSets.add(set)) {
					val count = quest.items.count { it.textureSet == set }
					val marker = if (set in expandedSets) "[-]" else "[+]"
					rows.add(Row("$marker $set ($count)", set, -1))
				}
				if (set in expandedSets) {
					rows.add(Row("  ${item.id}", null, index))
				}
			}
		}

		val perPage = 7
		val pages = ((rows.size - 1) / perPage + 1).coerceAtLeast(1)
		val key = "items_${quest.id}"
		itemListPage = (listPages[key] ?: itemListPage).coerceIn(0, pages - 1)
		listPages[key] = itemListPage
		val hasOverflow = pages > 1
		val rowW = if (hasOverflow) 146 else 168
		rows.drop(itemListPage * perPage).take(perPage).forEachIndexed { slot, row ->
			val y = top + slot * 22
			if (row.setId != null) {
				button(row.label, x, y, rowW, 20) {
					if (!expandedSets.remove(row.setId)) {
						expandedSets.add(row.setId)
					}
					rebuild()
				}
			} else {
				val item = quest.items.getOrNull(row.itemIndex)
				if (item != null) {
					itemRowButton(quest.id, item, row.label, row.itemIndex == selectedItemIndex, x, y, rowW) {
						selectedItemIndex = row.itemIndex
						rebuild()
					}
				} else {
					listButton(row.label, row.itemIndex == selectedItemIndex, x, y, rowW) {
						selectedItemIndex = row.itemIndex
						rebuild()
					}
				}
			}
		}

		if (pages > 1) {
			val controlX = x + rowW + 4
			button("^", controlX, top, 18, 18) {
				itemListPage = (itemListPage - 1).coerceAtLeast(0)
				listPages[key] = itemListPage
				rebuild()
			}
			button("v", controlX, top + (perPage - 1) * 22 + 2, 18, 18) {
				itemListPage = (itemListPage + 1).coerceAtMost(pages - 1)
				listPages[key] = itemListPage
				rebuild()
			}
			scrollIndicators.add(ScrollIndicator(key, controlX + 7, top + 20, (perPage * 22 - 40).coerceAtLeast(12), rows.size, perPage, itemListPage))
		}
	}

	private fun buildReusableItemLibrary(quest: QuestDefinition, x: Int, top: Int) {
		section("Item Library", x, top - 14)
		val entries = snapshot.quests
			.filter { it.id != quest.id }
			.flatMap { sourceQuest -> sourceQuest.items.map { sourceQuest to it } }
			.sortedWith(compareBy<Pair<QuestDefinition, QuestItemDefinition>> { it.first.id }.thenBy { it.second.id })
		if (entries.isEmpty()) {
			info("Saved quest items appear here.", x, top + 4)
			return
		}
		val key = "library_${quest.id}"
		val perPage = 5
		val pages = ((entries.size - 1) / perPage + 1).coerceAtLeast(1)
		val page = (listPages[key] ?: 0).coerceIn(0, pages - 1)
		listPages[key] = page
		val rowW = if (pages > 1) 146 else 168
		val itemButtonW = rowW - 30
		entries.drop(page * perPage).take(perPage).forEachIndexed { index, (sourceQuest, item) ->
			val y = top + index * 22
			itemRowButton(sourceQuest.id, item, "${sourceQuest.id}: ${item.id}", false, x, y, itemButtonW) {
				minecraft?.setScreen(QuestItemDetailScreen(this, sourceQuest, item))
			}
			button("+", x + itemButtonW + 2, y, 28, 20) {
				saveQuest(quest)
				QuestEditorClientNetworking.importItem(quest.id, sourceQuest.id, item.id)
				status = "Importing ${sourceQuest.id}/${item.id}..."
			}
		}
		if (pages > 1) {
			val controlX = x + rowW + 4
			button("^", controlX, top, 18, 18) {
				listPages[key] = (page - 1).coerceAtLeast(0)
				rebuild()
			}
			button("v", controlX, top + (perPage - 1) * 22 + 2, 18, 18) {
				listPages[key] = (page + 1).coerceAtMost(pages - 1)
				rebuild()
			}
			scrollIndicators.add(ScrollIndicator(key, controlX + 7, top + 20, (perPage * 22 - 40).coerceAtLeast(12), entries.size, perPage, page))
		}
	}

	private fun buildContainerPanel(quest: QuestDefinition, item: QuestItemDefinition?, x: Int, y: Int) {
		section("Quest Containers", x, y - 12)
		val containers = snapshot.containers.filter { it.questId == quest.id }.take(3)
		if (containers.isEmpty()) {
			info("No tracked containers for this quest.", x, y + 4)
		} else {
			containers.forEachIndexed { index, reference ->
				info("${reference.itemId} x${reference.count} @ ${reference.x},${reference.y},${reference.z}", x, y + 4 + index * 12)
			}
		}
		intField("Count", containerCount, x + 310, y, 74) { containerCount = it.coerceIn(0, 999); markDirty() }
		button("Track Pos1", x + 398, y, 92, 20) {
			trackContainerAtWand(quest, item)
		}
		button("Refill", x + 498, y, 70, 20) {
			sendCommand("qf item seed ${quest.id}")
		}
		button("Cleanup", x + 576, y, 78, 20) {
			sendCommand("qf item cleanup-container ${quest.id}")
		}
	}

	private fun buildMobsTab() {
		val quest = selectedQuest() ?: return
		val stage = selectedStage()
		val leftX = 10
		val bodyY = bodyY()
		section("Stage", leftX, bodyY - 14)
		pagedList("mob_stages_${quest.id}", quest.stages, selectedStageIndex, leftX, bodyY, 168, 4, { it.id }) { index, _ ->
				selectedStageIndex = index
				selectedSpawnIndex = 0
				selectedDropIndex = 0
				rebuild()
		}
		section("Mob Spawns", leftX, bodyY + 94)
		button("Add Spawn", leftX, bodyY + 108, 80, 20) {
			if (stage != null) addSpawn(stage)
			rebuild()
		}
		button("Remove", leftX + 88, bodyY + 108, 80, 20) {
			if (stage != null) removeSpawn(stage)
			rebuild()
		}
		pagedList("spawns_${quest.id}_${stage?.id.orEmpty()}", stage?.spawns.orEmpty(), selectedSpawnIndex, leftX, bodyY + 132, 168, 5, { it.id }) { index, _ ->
				selectedSpawnIndex = index
				selectedDropIndex = 0
				rebuild()
		}

		val spawn = selectedSpawn()
		val formX = 194
		var y = bodyY
		section("Spawn Details", formX, y - 14)
		if (stage == null || spawn == null) {
			info("Pick a stage, then add a mob spawn.", formX, y)
			return
		}
		textField("Spawn ID", spawn.id, formX, y, 150) { spawn.id = it; markDirty() }
		textField("Entity Type", spawn.entityType, formX + 164, y, 180) { spawn.entityType = it; markDirty() }
		textField("Display Name", spawn.displayName, formX + 358, y, width - formX - 372) { spawn.displayName = it; markDirty() }
		button("Entity", formX + 164, y + 20, 54, 18) {
			spawn.entityType = nextFrom(spawn.entityType, COMMON_ENTITIES)
			markDirty()
			rebuild()
		}
		y += formRow
		intField("Count", spawn.count, formX, y, 80) { spawn.count = it; markDirty() }
		doubleField("Radius", spawn.radius, formX + 94, y, 80) { spawn.radius = it; markDirty() }
		textField("Place", spawn.place, formX + 188, y, 140) { spawn.place = it; markDirty() }
		textField("Anchor", spawn.anchor, formX + 342, y, 140) { spawn.anchor = it; markDirty() }
		button("Place", formX + 188, y + 20, 50, 18) {
			spawn.place = nextPlaceId(spawn.place)
			spawn.anchor = nextAnchorId(spawn.place, spawn.anchor)
			markDirty()
			rebuild()
		}
		button("Anchor", formX + 342, y + 20, 56, 18) {
			spawn.anchor = nextAnchorId(spawn.place, spawn.anchor)
			markDirty()
			rebuild()
		}
		y += formRow

		section("Drops", formX, y - 12)
		pagedList("drops_${quest.id}_${stage.id}_${spawn.id}", spawn.drops, selectedDropIndex, formX, y, 150, 5, { "${it.item} x${it.count}" }) { index, _ ->
				selectedDropIndex = index
				rebuild()
		}
		button("Add", formX, y + 116, 70, 20) {
			addDrop(spawn)
			rebuild()
		}
		button("Remove", formX + 78, y + 116, 72, 20) {
			removeDrop(spawn)
			rebuild()
		}
		val drop = selectedDrop() ?: return
		val dx = formX + 166
		textField("Quest Item", drop.item, dx, y, 160) { drop.item = it; markDirty() }
		intField("Count", drop.count, dx + 174, y, 80) { drop.count = it; markDirty() }
		doubleField("Chance 0-1", drop.chance, dx + 268, y, 90) { drop.chance = it; markDirty() }
		button("Item", dx, y + 20, 44, 18) {
			drop.item = nextQuestItemId(drop.item)
			markDirty()
			rebuild()
		}
	}

	private fun buildActionsTab() {
		val quest = selectedQuest() ?: return
		val stage = selectedStage()
		val leftX = 10
		val bodyY = bodyY()
		section("Stage", leftX, bodyY - 14)
		pagedList("action_stages_${quest.id}", quest.stages, selectedStageIndex, leftX, bodyY, 168, 4, { it.id }) { index, _ ->
				selectedStageIndex = index
				selectedActionIndex = 0
				rebuild()
		}
		section("Interactions", leftX, bodyY + 94)
		button("Add Interact", leftX, bodyY + 108, 84, 20) {
			if (stage != null) addAction(stage)
			rebuild()
		}
		button("Remove", leftX + 92, bodyY + 108, 76, 20) {
			if (stage != null) removeAction(stage)
			rebuild()
		}
		pagedList("actions_${quest.id}_${stage?.id.orEmpty()}", stage?.interactions.orEmpty(), selectedActionIndex, leftX, bodyY + 132, 168, 5, { it.id }) { index, _ ->
				selectedActionIndex = index
				rebuild()
		}

		val action = selectedAction()
		val formX = 194
		var y = bodyY
		section("Interaction Details", formX, y - 14)
		if (stage == null || action == null) {
			info("Pick a stage, then add an interaction.", formX, y)
			return
		}
		textField("Action ID", action.id, formX, y, 150) { action.id = it; markDirty() }
		textField("Type", action.type, formX + 164, y, 150) { action.type = it; markDirty() }
		textField("NPC", action.npc, formX + 328, y, 120) { action.npc = it; markDirty() }
		button("Pick", formX + 164, y + 20, 46, 18) {
			action.type = nextFrom(action.type, INTERACTION_TYPES)
			markDirty()
			rebuild()
		}
		button("NPC", formX + 328, y + 20, 42, 18) {
			action.npc = nextNpcId(action.npc)
			markDirty()
			rebuild()
		}
		y += formRow
		textField("Place", action.place, formX, y, 140) { action.place = it; markDirty() }
		textField("Anchor", action.anchor, formX + 154, y, 140) { action.anchor = it; markDirty() }
		textField("Item", action.item, formX + 308, y, 150) { action.item = it; markDirty() }
		button("Place", formX, y + 20, 50, 18) {
			action.place = nextPlaceId(action.place)
			action.anchor = nextAnchorId(action.place, action.anchor)
			markDirty()
			rebuild()
		}
		button("Anchor", formX + 154, y + 20, 56, 18) {
			action.anchor = nextAnchorId(action.place, action.anchor)
			markDirty()
			rebuild()
		}
		button("Item", formX + 308, y + 20, 44, 18) {
			action.item = nextQuestItemId(action.item)
			markDirty()
			rebuild()
		}
		y += formRow
		intField("Count", action.count, formX, y, 80) { action.count = it; markDirty() }
		intField("Slot", action.slot, formX + 94, y, 80) { action.slot = it; markDirty() }
		intField("Delay Ticks", action.delayTicks, formX + 188, y, 100) { action.delayTicks = it; markDirty() }
		textField("State", action.state, formX + 302, y, 130) { action.state = it; markDirty() }
		info("Types include open_door, close_door, toggle_door, pull_lever, press_button, insert_item, furnace_input.", formX, y + formRow)
	}

	private fun buildPlacesTab() {
		val leftX = 10
		val bodyY = bodyY()
		section("Places", leftX, bodyY - 14)
		button("New Place", leftX, bodyY, 80, 20) {
			addPlace()
			rebuild()
		}
		button("Save Place", leftX + 88, bodyY, 80, 20) { selectedPlace()?.let(::savePlace) }
		pagedList("places", snapshot.places, selectedPlaceIndex, leftX, bodyY + 26, 168, 10, { it.id }) { index, _ ->
				selectedPlaceIndex = index
				selectedAnchorIndex = 0
				clearAnchorEdit()
				rebuild()
		}

		val place = selectedPlace() ?: return
		val formX = 194
		var y = bodyY
		section("Place Details", formX, y - 14)
		textField("Place ID", place.id, formX, y, 150) { place.id = it; markDirty() }
		textField("Type", place.type, formX + 164, y, 140) { place.type = it; markDirty() }
		textField("Display Name", place.displayName, formX + 318, y, width - formX - 332) { place.displayName = it; markDirty() }
		y += formRow
		textField("Dimension", place.dimension, formX, y, 190) { place.dimension = it; markDirty() }
		textField("Aliases (; separated)", place.aliases.joinToString("; "), formX + 204, y, 190) { place.aliases = splitList(it); markDirty() }
		textField("Tags (; separated)", place.tags.joinToString("; "), formX + 408, y, width - formX - 422) { place.tags = splitList(it); markDirty() }
		y += formRow
		vectorFields("Min", place.bounds.min, formX, y)
		vectorFields("Max", place.bounds.max, formX + 288, y)
		button("Use Wand Region", formX + 576, y + 10, 124, 20) {
			applyWandRegion(place)
			rebuild()
		}
		y += formBlock

		section("Anchors", formX, y - 12)
		val anchors = place.anchors.entries.toList()
		pagedList("anchors_${place.id}", anchors, selectedAnchorIndex, formX, y, 150, 6, { it.key }) { index, _ ->
				selectedAnchorIndex = index
				rebuild()
		}
		button("Add Pos1", formX, y + 138, 70, 20) {
			addAnchorFromWand(place)
			rebuild()
		}
		button("Remove", formX + 78, y + 138, 72, 20) {
			removeAnchor(place)
			rebuild()
		}

		val anchorEntry = anchors.getOrNull(selectedAnchorIndex)
		if (anchorEntry != null) {
			val ax = formX + 166
			val key = anchorEntry.key
			val anchor = anchorEntry.value
			val nameValue = anchorEditValue(place, key)
			textField("Anchor Name", nameValue, ax, y, 150) {
				editingAnchorName = it
				renameAnchor(place, key, it)
				markDirty()
			}
			intField("X", anchor.x, ax + 164, y, 70) { anchor.x = it; markDirty() }
			intField("Y", anchor.y, ax + 248, y, 70) { anchor.y = it; markDirty() }
			intField("Z", anchor.z, ax + 332, y, 70) { anchor.z = it; markDirty() }
			button("Set Pos1", ax, y + formRow, 82, 20) {
				applyWandPosToAnchor(anchor)
				rebuild()
			}
		}
	}

	private fun buildNpcsTab() {
		val leftX = 10
		val bodyY = bodyY()
		section("NPCs", leftX, bodyY - 14)
		button("New NPC", leftX, bodyY, 80, 20) {
			addNpc()
			rebuild()
		}
		button("Save NPC", leftX + 88, bodyY, 80, 20) { selectedNpc()?.let(::saveNpc) }
		pagedList("npcs", snapshot.npcs, selectedNpcIndex, leftX, bodyY + 26, 168, 10, { "${it.questId}/${it.npcId}" }) { index, _ ->
				selectedNpcIndex = index
				selectedMovementIndex = 0
				rebuild()
		}

		val npc = selectedNpc() ?: return
		val formX = 194
		var y = bodyY
		section("NPC Details", formX, y - 14)
		textField("Quest ID", npc.questId, formX, y, 130) { npc.questId = it; markDirty() }
		textField("NPC ID", npc.npcId, formX + 144, y, 130) { npc.npcId = it; markDirty() }
		textField("Display Name", npc.displayName, formX + 288, y, 170) { npc.displayName = it; markDirty() }
		textField("Role", npc.role, formX + 472, y, 100) { npc.role = it; markDirty() }
		button(if (npc.despawnOnQuestComplete) "Despawn: Yes" else "Despawn: No", formX + 586, y + 10, 96, 20) {
			npc.despawnOnQuestComplete = !npc.despawnOnQuestComplete
			markDirty()
			rebuild()
		}
		y += formRow
		textField("Entity Type", npc.entityType, formX, y, 160) { npc.entityType = it; markDirty() }
		textField("Player Skin Name", npc.skinName, formX + 174, y, 150) { npc.skinName = it; markDirty() }
		textField("Entity UUID", npc.entityUuid, formX + 382, y, width - formX - 396) { npc.entityUuid = it; markDirty() }
		button("Random Skin", formX + 174, y + 20, 78, 18) {
			npc.entityType = "quest-framework:person"
			npc.skinName = PersonSkinNames.random()
			markDirty()
			rebuild()
		}
		button("My Skin", formX + 258, y + 20, 58, 18) {
			npc.entityType = "quest-framework:person"
			npc.skinName = minecraft?.player?.gameProfile?.name.orEmpty()
			markDirty()
			rebuild()
		}
		button("Default", formX + 322, y + 20, 54, 18) {
			npc.entityType = "quest-framework:person"
			npc.skinName = ""
			markDirty()
			rebuild()
		}
		y += formRow
		textField("Personality", npc.personality, formX, y, width - formX - 14) { npc.personality = it; markDirty() }
		y += formRow
		textField("Description", npc.description, formX, y, width - formX - 14) { npc.description = it; markDirty() }
		y += formRow
		textField("Dialogue Style", npc.dialogueStyle, formX, y, width - formX - 14) { npc.dialogueStyle = it; markDirty() }
		y += formRow
		positionFields("Position", npc.dimension, npc.x, npc.y, npc.z, formX, y,
			{ npc.dimension = it; markDirty() },
			{ npc.x = it; markDirty() },
			{ npc.y = it; markDirty() },
			{ npc.z = it; markDirty() },
		)
		button("Use Entity", formX + 540, y + 10, 90, 20) {
			applyWandEntity(npc)
			rebuild()
		}
		button("Use Pos1", formX + 636, y + 10, 80, 20) {
			applyWandPosToNpc(npc, start = false)
			rebuild()
		}
		y += formBlock
		positionFields("Start", npc.startDimension, npc.startX, npc.startY, npc.startZ, formX, y,
			{ npc.startDimension = it; markDirty() },
			{ npc.startX = it; markDirty() },
			{ npc.startY = it; markDirty() },
			{ npc.startZ = it; markDirty() },
		)
		button("Set Start Pos1", formX + 540, y + 10, 110, 20) {
			applyWandPosToNpc(npc, start = true)
			rebuild()
		}
		y += formBlock

		section("Movement Nodes", formX, y - 12)
		pagedList("npc_nodes_${npc.questId}_${npc.npcId}", npc.movement, selectedMovementIndex, formX, y, 180, 5, { "${it.stage} #${it.order} ${it.name}" }) { index, _ ->
				selectedMovementIndex = index
				rebuild()
		}
		button("Add Pos1", formX, y + 116, 86, 20) {
			addMovementFromWand(npc)
			rebuild()
		}
		button("Remove", formX + 94, y + 116, 86, 20) {
			removeMovement(npc)
			rebuild()
		}
		val step = selectedMovement() ?: return
		val mx = formX + 196
		textField("Stage", step.stage, mx, y, 130) { step.stage = it; markDirty() }
		textField("Name", step.name, mx + 144, y, 130) { step.name = it; markDirty() }
		intField("Order", step.order, mx + 288, y, 70) { step.order = it; markDirty() }
		doubleField("Speed", step.speed, mx + 372, y, 70) { step.speed = it; markDirty() }
		positionFields("Node Position", step.dimension, step.x, step.y, step.z, mx, y + formRow,
			{ step.dimension = it; markDirty() },
			{ step.x = it; markDirty() },
			{ step.y = it; markDirty() },
			{ step.z = it; markDirty() },
		)
		button("Set Pos1", mx + 540, y + 54, 80, 20) {
			applyWandPosToMovement(step)
			rebuild()
		}
	}

	private fun buildPathsTab() {
		val leftX = 10
		val bodyY = bodyY()
		section("NPC Paths", leftX, bodyY - 14)
		pagedList("path_npcs", snapshot.npcs, selectedNpcIndex, leftX, bodyY, 168, 10, { "${it.questId}/${it.npcId}" }) { index, _ ->
				selectedNpcIndex = index
				selectedMovementIndex = 0
				rebuild()
		}

		val npc = selectedNpc()
		val formX = 194
		var y = bodyY
		if (npc == null) {
			info("Create or select an NPC, then add path nodes from wand Pos1.", formX, y)
			return
		}

		section("Nodes for ${npc.questId}/${npc.npcId}", formX, y - 14)
		button("Add Pos1 Node", formX, y, 106, 20) {
			addMovementFromWand(npc)
			rebuild()
		}
		button("Remove Node", formX + 114, y, 100, 20) {
			removeMovement(npc)
			rebuild()
		}
		button("Save NPC", formX + 222, y, 80, 20) { saveNpc(npc) }
		button("Use Stage", formX + 310, y, 82, 20) {
			selectedMovement()?.let {
				it.stage = selectedStage()?.id.orEmpty()
				markDirty()
				rebuild()
			}
		}
		y += 28
		pagedList("path_nodes_${npc.questId}_${npc.npcId}", npc.movement, selectedMovementIndex, formX, y, 210, 8, { "${it.stage} #${it.order} ${it.name}" }) { index, _ ->
				selectedMovementIndex = index
				rebuild()
		}
		val step = selectedMovement()
		if (step == null) {
			info("No nodes yet. Select a block with the wand, then click Add Pos1 Node.", formX + 226, y)
			return
		}
		val editX = formX + 226
		textField("Stage", step.stage, editX, y, 140) { step.stage = it; markDirty() }
		button("Pick", editX + 146, y, 46, 18) {
			step.stage = nextStageId(step.stage)
			markDirty()
			rebuild()
		}
		textField("Name", step.name, editX + 198, y, 130) { step.name = it; markDirty() }
		intField("Order", step.order, editX + 338, y, 70) { step.order = it; markDirty() }
		y += formRow
		positionFields("Node Position", step.dimension, step.x, step.y, step.z, editX, y,
			{ step.dimension = it; markDirty() },
			{ step.x = it; markDirty() },
			{ step.y = it; markDirty() },
			{ step.z = it; markDirty() },
		)
		button("Set Pos1", editX + 540, y + 10, 80, 20) {
			applyWandPosToMovement(step)
			rebuild()
		}
		y += formRow
		doubleField("Speed", step.speed, editX, y, 80) { step.speed = it; markDirty() }
		button(if (step.teleportFallback) "Fallback On" else "Fallback Off", editX + 94, y, 100, 20) {
			step.teleportFallback = !step.teleportFallback
			markDirty()
			rebuild()
		}
	}

	private fun buildValidateTab() {
		val leftX = 10
		val bodyY = bodyY()
		section("Quest Reports", leftX, bodyY - 14)
		val selectedReportIndex = snapshot.validationReports.indexOfFirst { it.questId == selectedQuest()?.id }
		pagedList("validation_reports", snapshot.validationReports, selectedReportIndex, leftX, bodyY, 168, 12, { "${if (it.valid) "OK" else "Fix"} ${it.questId}" }) { _, report ->
				selectedQuestIndex = snapshot.quests.indexOfFirst { it.id == report.questId }.takeIf { it >= 0 } ?: selectedQuestIndex
				rebuild()
		}

		val quest = selectedQuest()
		val report = snapshot.validationReports.firstOrNull { it.questId == quest?.id }
		val formX = 194
		var y = bodyY
		section("Validation", formX, y - 14)
		if (report == null) {
			info("No validation report yet. Refresh the editor.", formX, y)
			return
		}
		info(report.summary, formX, y)
		y += 22
		if (report.issues.isNotEmpty()) {
			pagedTextList(
				"validation_issues_${report.questId}",
				report.issues,
				formX,
				y,
				width - formX - 28,
				16,
				12,
				{ issue -> if (issue.severity == "ERROR") 0xFFFF7777.toInt() else 0xFFFFD966.toInt() },
				{ issue -> "[${issue.severity}] ${issue.path}: ${issue.message}" },
			)
			y += minOf(report.issues.size, 16) * 12
		}
		if (report.issues.isEmpty()) {
			info("No issues found.", formX, y)
			y += 18
		}
		y += 18
		buildSetupChecklist(quest?.id, formX, y, 10)
	}

	private fun buildSetupChecklist(questId: String?, x: Int, y: Int, limit: Int) {
		section("Setup Checklist", x, y)
		val tasks = snapshot.setupTasks
			.filter { questId == null || it.questId == questId }
		if (tasks.isEmpty()) {
			info("No in-engine setup tasks found.", x, y + 14)
			return
		}
		pagedTextList(
			"setup_${questId ?: "all"}",
			tasks,
			x,
			y + 14,
			width - x - 28,
			limit,
			12,
			{ 0xFFFFD966.toInt() },
		) { task ->
			val questPrefix = if (questId == null) "${task.questId}: " else ""
			"$questPrefix[${task.category}] ${task.id} - ${task.detail}"
		}
	}

	private fun textField(label: String, value: String, x: Int, y: Int, w: Int, setter: (String) -> Unit) {
		labels.add(Label(label, x, y - 11, 0xFFB9C7D5.toInt()))
		val box = EditBox(font, x, y, w.coerceAtLeast(40), 18, Component.literal(label))
		box.setMaxLength(4096)
		box.setValue(value)
		box.setResponder(setter)
		addRenderableWidget(box)
	}

	private fun intField(label: String, value: Int, x: Int, y: Int, w: Int, setter: (Int) -> Unit) {
		textField(label, value.toString(), x, y, w) {
			it.toIntOrNull()?.let(setter)
		}
	}

	private fun doubleField(label: String, value: Double, x: Int, y: Int, w: Int, setter: (Double) -> Unit) {
		textField(label, "%.2f".format(value), x, y, w) {
			it.toDoubleOrNull()?.let(setter)
		}
	}

	private fun vectorFields(label: String, values: MutableList<Int>, x: Int, y: Int) {
		while (values.size < 3) values.add(0)
		intField("$label X", values[0], x, y, 78) { values[0] = it; markDirty() }
		intField("$label Y", values[1], x + 92, y, 78) { values[1] = it; markDirty() }
		intField("$label Z", values[2], x + 184, y, 78) { values[2] = it; markDirty() }
	}

	private fun positionFields(
		label: String,
		dimension: String,
		xValue: Double,
		yValue: Double,
		zValue: Double,
		x: Int,
		y: Int,
		setDimension: (String) -> Unit,
		setX: (Double) -> Unit,
		setY: (Double) -> Unit,
		setZ: (Double) -> Unit,
	) {
		textField("$label Dimension", dimension, x, y, 180, setDimension)
		doubleField("X", xValue, x + 194, y, 80, setX)
		doubleField("Y", yValue, x + 288, y, 80, setY)
		doubleField("Z", zValue, x + 382, y, 80, setZ)
	}

	private fun button(label: String, x: Int, y: Int, w: Int, h: Int, onPress: () -> Unit) {
		addRenderableWidget(
			Button.builder(Component.literal(label)) { onPress() }
				.bounds(x, y, w.coerceAtLeast(20), h)
				.build(),
		)
	}

	private fun listButton(label: String, selected: Boolean, x: Int, y: Int, w: Int, onPress: () -> Unit) {
		button(if (selected) "> $label" else label, x, y, w, 20, onPress)
	}

	private fun <T> pagedList(
		key: String,
		entries: List<T>,
		selectedIndex: Int,
		x: Int,
		y: Int,
		w: Int,
		rows: Int,
		label: (T) -> String,
		onSelect: (Int, T) -> Unit,
	) {
		if (entries.isEmpty() || rows <= 0) {
			return
		}
		val pages = ((entries.size - 1) / rows + 1).coerceAtLeast(1)
		var page = (listPages[key] ?: (selectedIndex / rows).coerceAtLeast(0)).coerceIn(0, pages - 1)
		listPages[key] = page
		val hasOverflow = entries.size > rows
		val rowW = if (hasOverflow) (w - 22).coerceAtLeast(40) else w
		entries.drop(page * rows).take(rows).forEachIndexed { slot, entry ->
			val index = page * rows + slot
			listButton(label(entry), index == selectedIndex, x, y + slot * 22, rowW) {
				onSelect(index, entry)
			}
		}
		if (hasOverflow) {
			val controlX = x + rowW + 4
			button("^", controlX, y, 18, 18) {
				listPages[key] = (page - 1).coerceAtLeast(0)
				rebuild()
			}
			button("v", controlX, y + (rows - 1) * 22 + 2, 18, 18) {
				listPages[key] = (page + 1).coerceAtMost(pages - 1)
				rebuild()
			}
			scrollIndicators.add(
				ScrollIndicator(
					key = key,
					x = controlX + 7,
					y = y + 20,
					h = (rows * 22 - 40).coerceAtLeast(12),
					total = entries.size,
					rows = rows,
					page = page,
				),
			)
		}
	}

	private fun <T> pagedTextList(
		key: String,
		entries: List<T>,
		x: Int,
		y: Int,
		w: Int,
		rows: Int,
		rowHeight: Int,
		color: (T) -> Int,
		text: (T) -> String,
	) {
		if (entries.isEmpty() || rows <= 0) {
			return
		}
		val pages = ((entries.size - 1) / rows + 1).coerceAtLeast(1)
		val page = (listPages[key] ?: 0).coerceIn(0, pages - 1)
		listPages[key] = page
		val hasOverflow = entries.size > rows
		val rowW = if (hasOverflow) (w - 24).coerceAtLeast(40) else w
		entries.drop(page * rows).take(rows).forEachIndexed { slot, entry ->
			labels.add(Label(fitText(text(entry), rowW), x, y + slot * rowHeight, color(entry)))
		}
		if (hasOverflow) {
			val controlX = x + rowW + 4
			button("^", controlX, y, 18, 18) {
				listPages[key] = (page - 1).coerceAtLeast(0)
				rebuild()
			}
			button("v", controlX, y + (rows - 1) * rowHeight + 2, 18, 18) {
				listPages[key] = (page + 1).coerceAtMost(pages - 1)
				rebuild()
			}
			scrollIndicators.add(ScrollIndicator(key, controlX + 7, y + 20, (rows * rowHeight - 40).coerceAtLeast(12), entries.size, rows, page))
		}
	}

	private fun itemRowButton(
		questId: String,
		item: QuestItemDefinition,
		label: String,
		selected: Boolean,
		x: Int,
		y: Int,
		w: Int,
		onPress: () -> Unit,
	) {
		button("", x, y, w, 20, onPress)
		val markerOffset = if (selected) 10 else 0
		if (selected) {
			overlayLabels.add(Label(">", x + 5, y + 6, 0xFFFFD37A.toInt()))
		}
		val iconX = x + 6 + markerOffset
		texturePreviews.add(TexturePreview(QuestTextureService.textureKey(questId, item.id), iconX, y + 2, 16))
		val textX = x + 28 + markerOffset
		val clean = label.trim().ifBlank { item.displayName.ifBlank { item.id } }
		overlayLabels.add(Label(truncate(clean, ((w - (textX - x) - 6) / 6).coerceAtLeast(4)), textX, y + 6, if (selected) 0xFFFFD37A.toInt() else 0xFFE6E6E6.toInt()))
	}

	private fun truncate(text: String, maxChars: Int): String {
		if (text.length <= maxChars) {
			return text
		}
		if (maxChars <= 3) {
			return text.take(maxChars)
		}
		return text.take(maxChars - 3) + "..."
	}

	private fun wrappedLines(text: String, maxChars: Int): List<String> {
		val words = text.replace('\n', ' ').split(Regex("\\s+")).filter { it.isNotBlank() }
		if (words.isEmpty()) {
			return emptyList()
		}
		val lines = mutableListOf<String>()
		var line = ""
		words.forEach { word ->
			val next = if (line.isBlank()) word else "$line $word"
			if (next.length > maxChars && line.isNotBlank()) {
				lines.add(line)
				line = word
			} else {
				line = next
			}
		}
		if (line.isNotBlank()) {
			lines.add(line)
		}
		return lines
	}

	private fun section(text: String, x: Int, y: Int) {
		labels.add(Label(text, x, y, 0xFFFFD37A.toInt()))
	}

	private fun info(text: String, x: Int, y: Int) {
		labels.add(Label(text, x, y, 0xFFE6E6E6.toInt()))
	}

	private fun markDirty() {
		dirty = true
	}

	// ---- Current model selection and index safety ----
	private fun selectedQuest(): QuestDefinition? = snapshot.quests.getOrNull(selectedQuestIndex)
	private fun selectedStage(): QuestStage? = selectedQuest()?.stages?.getOrNull(selectedStageIndex)
	private fun selectedObjective(): QuestObjective? = selectedStage()?.objectives?.getOrNull(selectedObjectiveIndex)
	private fun selectedItem(): QuestItemDefinition? = selectedQuest()?.items?.getOrNull(selectedItemIndex)
	private fun selectedReward(): QuestReward? = selectedStage()?.rewards?.getOrNull(selectedRewardIndex)
	private fun selectedSpawn(): QuestMobSpawn? = selectedStage()?.spawns?.getOrNull(selectedSpawnIndex)
	private fun selectedDrop(): QuestMobDrop? = selectedSpawn()?.drops?.getOrNull(selectedDropIndex)
	private fun selectedAction(): QuestInteractionAction? = selectedStage()?.interactions?.getOrNull(selectedActionIndex)
	private fun selectedPlace(): PlaceDefinition? = snapshot.places.getOrNull(selectedPlaceIndex)
	private fun selectedNpc(): QuestNpcDefinition? = snapshot.npcs.getOrNull(selectedNpcIndex)
	private fun selectedMovement(): QuestNpcMovementStep? = selectedNpc()?.movement?.getOrNull(selectedMovementIndex)

	private fun ensureStage(): QuestStage? {
		val quest = selectedQuest() ?: return null
		if (quest.stages.isEmpty()) {
			addStage(quest)
		}
		clampSelections()
		return selectedStage()
	}

	private fun nextFrom(current: String, options: List<String>): String {
		if (options.isEmpty()) {
			return current
		}
		val index = options.indexOf(current)
		return options[(index + 1).coerceAtLeast(0) % options.size]
	}

	private fun nextPlaceId(current: String): String =
		nextFrom(current, snapshot.places.map { it.id }.ifEmpty { listOf(current.ifBlank { "place" }) })

	private fun nextAnchorId(placeId: String, current: String): String {
		val anchors = snapshot.places.firstOrNull { it.id == placeId }?.anchors?.keys?.toList().orEmpty()
		return nextFrom(current, anchors.ifEmpty { listOf(current.ifBlank { "anchor" }) })
	}

	private fun nextQuestItemId(current: String): String =
		nextFrom(current, selectedQuest()?.items?.map { it.id }.orEmpty().ifEmpty { listOf(current.ifBlank { "quest_item" }) })

	private fun nextNpcId(current: String): String {
		val questId = selectedQuest()?.id
		val ids = snapshot.npcs
			.filter { questId == null || it.questId == questId || it.questId == "shared" || it.questId == "global" }
			.map { it.npcId }
		return nextFrom(current, ids.ifEmpty { listOf(current.ifBlank { "npc" }) })
	}

	private fun nextStageId(current: String): String =
		nextFrom(current, selectedQuest()?.stages?.map { it.id }.orEmpty().ifEmpty { listOf(current.ifBlank { "stage" }) })

	private fun nextMobSpawnId(current: String): String =
		nextFrom(current, selectedStage()?.spawns?.map { it.id }.orEmpty().ifEmpty { listOf(current.ifBlank { "mob" }) })

	private fun clampSelections() {
		selectedQuestIndex = clampIndex(selectedQuestIndex, snapshot.quests.size)
		selectedStageIndex = clampIndex(selectedStageIndex, selectedQuest()?.stages?.size ?: 0)
		selectedObjectiveIndex = clampIndex(selectedObjectiveIndex, selectedStage()?.objectives?.size ?: 0)
		selectedItemIndex = clampIndex(selectedItemIndex, selectedQuest()?.items?.size ?: 0)
		selectedRewardIndex = clampIndex(selectedRewardIndex, selectedStage()?.rewards?.size ?: 0)
		selectedSpawnIndex = clampIndex(selectedSpawnIndex, selectedStage()?.spawns?.size ?: 0)
		selectedDropIndex = clampIndex(selectedDropIndex, selectedSpawn()?.drops?.size ?: 0)
		selectedActionIndex = clampIndex(selectedActionIndex, selectedStage()?.interactions?.size ?: 0)
		selectedPlaceIndex = clampIndex(selectedPlaceIndex, snapshot.places.size)
		selectedAnchorIndex = clampIndex(selectedAnchorIndex, selectedPlace()?.anchors?.size ?: 0)
		selectedNpcIndex = clampIndex(selectedNpcIndex, snapshot.npcs.size)
		selectedMovementIndex = clampIndex(selectedMovementIndex, selectedNpc()?.movement?.size ?: 0)
	}

	private fun clampIndex(index: Int, size: Int): Int =
		if (size <= 0) 0 else index.coerceIn(0, size - 1)

	// ---- Local model mutations; save methods below commit them to the server ----
	private fun addQuest() {
		val id = uniqueId("new_quest", snapshot.quests.map { it.id }.toSet())
		val quest = QuestDefinition().apply {
			this.id = id
			title = "New Quest"
			description = "Describe the quest."
			startStage = "start"
			stages = mutableListOf(
				QuestStage().apply {
					this.id = "start"
					summary = "Start the quest."
				},
			)
		}.normalize()
		snapshot.quests.add(quest)
		selectedQuestIndex = snapshot.quests.lastIndex
		selectedStageIndex = 0
		markDirty()
	}

	private fun duplicateQuest() {
		val source = selectedQuest() ?: return
		val json = QuestEditorClientNetworking.gson.toJson(source)
		val copy = QuestEditorClientNetworking.gson.fromJson(json, QuestDefinition::class.java).normalize()
		copy.id = uniqueId("${source.id}_copy", snapshot.quests.map { it.id }.toSet())
		copy.title = "${source.title} Copy"
		snapshot.quests.add(copy)
		selectedQuestIndex = snapshot.quests.lastIndex
		selectedStageIndex = 0
		markDirty()
	}

	private fun addStage(quest: QuestDefinition) {
		val id = uniqueId("stage", quest.stages.map { it.id }.toSet())
		quest.stages.add(QuestStage().apply { this.id = id; summary = "New stage." }.normalize())
		selectedStageIndex = quest.stages.lastIndex
		markDirty()
	}

	private fun removeStage(quest: QuestDefinition) {
		if (quest.stages.isEmpty()) return
		quest.stages.removeAt(selectedStageIndex)
		selectedStageIndex = clampIndex(selectedStageIndex, quest.stages.size)
		markDirty()
	}

	private fun addObjective(stage: QuestStage) {
		val id = uniqueId("objective", stage.objectives.map { it.id }.toSet())
		stage.objectives.add(
			QuestObjective().apply {
				this.id = id
				type = "talk_to_npc"
				description = "Describe the objective."
			}.normalize(),
		)
		selectedObjectiveIndex = stage.objectives.lastIndex
		markDirty()
	}

	private fun removeObjective(stage: QuestStage) {
		if (stage.objectives.isEmpty()) return
		stage.objectives.removeAt(selectedObjectiveIndex)
		selectedObjectiveIndex = clampIndex(selectedObjectiveIndex, stage.objectives.size)
		markDirty()
	}

	private fun addQuestItem(quest: QuestDefinition) {
		val id = uniqueId("quest_item", quest.items.map { it.id }.toSet())
		quest.items.add(
			QuestItemDefinition().apply {
				this.id = id
				displayName = "Quest Item"
				referenceTexture = QuestTextureReferenceDefaults.forItem(this)
			}.normalize(),
		)
		selectedItemIndex = quest.items.lastIndex
		markDirty()
	}

	// Creates a matched group of items sharing one textureSet, so Gen Texture
	// on any piece generates the whole set in a consistent style (armor pieces
	// additionally share a single worn sheet).
	private fun addItemSet(quest: QuestDefinition, pieces: List<Pair<String, String>>, baseName: String) {
		val taken = quest.items.map { it.id }.toSet() + quest.items.map { it.textureSet }.filter { it.isNotBlank() }.toSet()
		val setId = uniqueId(baseName, taken)
		pieces.forEach { (dummy, suffix) ->
			val itemId = uniqueId("${setId}_$suffix", quest.items.map { it.id }.toSet())
			quest.items.add(
				QuestItemDefinition().apply {
					id = itemId
					baseDummyItem = dummy
					displayName = suffix.replaceFirstChar { it.uppercase() }
					textureSet = setId
					referenceTexture = QuestTextureReferenceDefaults.forItem(this)
				}.normalize(),
			)
		}
		selectedItemIndex = quest.items.lastIndex
		markDirty()
		status = "Added set '$setId'. Put a Texture Prompt on one piece, then Gen Texture generates the whole set."
	}

	private fun removeQuestItem(quest: QuestDefinition) {
		if (quest.items.isEmpty()) return
		quest.items.removeAt(selectedItemIndex)
		selectedItemIndex = clampIndex(selectedItemIndex, quest.items.size)
		markDirty()
	}

	private fun removeItemLootReferences(quest: QuestDefinition, item: QuestItemDefinition) {
		var removed = 0
		quest.stages.forEach { stage ->
			val rewardCount = stage.rewards.size
			stage.rewards.removeIf { it.item == item.id && it.type in setOf("give_item", "take_item", "remove_item", "take_percent_item", "take_percentage_item") }
			removed += rewardCount - stage.rewards.size
			stage.spawns.forEach { spawn ->
				val dropCount = spawn.drops.size
				spawn.drops.removeIf { it.item == item.id }
				removed += dropCount - spawn.drops.size
			}
		}
		selectedRewardIndex = 0
		selectedDropIndex = 0
		markDirty()
		status = if (removed == 0) {
			"${item.id} is already definition-only."
		} else {
			"Removed $removed loot/drop reference(s) for ${item.id}."
		}
	}

	private fun clearStageLoot(stage: QuestStage?) {
		if (stage == null) {
			return
		}
		val rewardCount = stage.rewards.count { it.type in setOf("give_item", "take_item", "remove_item", "take_percent_item", "take_percentage_item") }
		stage.rewards.removeIf { it.type in setOf("give_item", "take_item", "remove_item", "take_percent_item", "take_percentage_item") }
		var dropCount = 0
		stage.spawns.forEach { spawn ->
			dropCount += spawn.drops.size
			spawn.drops.clear()
		}
		selectedRewardIndex = 0
		selectedDropIndex = 0
		markDirty()
		status = "Cleared ${rewardCount + dropCount} loot reward/drop(s) from ${stage.id}."
	}

	private fun addReward(stage: QuestStage) {
		stage.rewards.add(QuestReward().apply { type = "give_item" }.normalize())
		selectedRewardIndex = stage.rewards.lastIndex
		markDirty()
	}

	private fun removeReward(stage: QuestStage) {
		if (stage.rewards.isEmpty()) return
		stage.rewards.removeAt(selectedRewardIndex)
		selectedRewardIndex = clampIndex(selectedRewardIndex, stage.rewards.size)
		markDirty()
	}

	private fun addSpawn(stage: QuestStage) {
		val id = uniqueId("mob", stage.spawns.map { it.id }.toSet())
		val firstPlace = snapshot.places.firstOrNull()
		val firstAnchor = firstPlace?.anchors?.keys?.firstOrNull().orEmpty()
		stage.spawns.add(
			QuestMobSpawn().apply {
				this.id = id
				entityType = "minecraft:skeleton"
				place = firstPlace?.id.orEmpty()
				anchor = firstAnchor
			}.normalize(),
		)
		selectedSpawnIndex = stage.spawns.lastIndex
		markDirty()
	}

	private fun removeSpawn(stage: QuestStage) {
		if (stage.spawns.isEmpty()) return
		stage.spawns.removeAt(selectedSpawnIndex)
		selectedSpawnIndex = clampIndex(selectedSpawnIndex, stage.spawns.size)
		markDirty()
	}

	private fun addDrop(spawn: QuestMobSpawn) {
		spawn.drops.add(QuestMobDrop().normalize())
		selectedDropIndex = spawn.drops.lastIndex
		markDirty()
	}

	private fun removeDrop(spawn: QuestMobSpawn) {
		if (spawn.drops.isEmpty()) return
		spawn.drops.removeAt(selectedDropIndex)
		selectedDropIndex = clampIndex(selectedDropIndex, spawn.drops.size)
		markDirty()
	}

	private fun addAction(stage: QuestStage) {
		val id = uniqueId("interaction", stage.interactions.map { it.id }.toSet())
		val firstPlace = snapshot.places.firstOrNull()
		stage.interactions.add(
			QuestInteractionAction().apply {
				this.id = id
				type = "open_door"
				place = firstPlace?.id.orEmpty()
				anchor = firstPlace?.anchors?.keys?.firstOrNull().orEmpty()
			}.normalize(),
		)
		selectedActionIndex = stage.interactions.lastIndex
		markDirty()
	}

	private fun removeAction(stage: QuestStage) {
		if (stage.interactions.isEmpty()) return
		stage.interactions.removeAt(selectedActionIndex)
		selectedActionIndex = clampIndex(selectedActionIndex, stage.interactions.size)
		markDirty()
	}

	private fun addPlace() {
		val id = uniqueId("new_place", snapshot.places.map { it.id }.toSet())
		val place = PlaceDefinition().apply {
			this.id = id
			displayName = "New Place"
			applyWandRegion(this)
		}.normalize()
		snapshot.places.add(place)
		selectedPlaceIndex = snapshot.places.lastIndex
		markDirty()
	}

	private fun addAnchorFromWand(place: PlaceDefinition) {
		val pos = snapshot.selection.first ?: return
		val id = uniqueId("anchor", place.anchors.keys)
		place.anchors[id] = PlaceAnchor().apply { x = pos.x; y = pos.y; z = pos.z }
		selectedAnchorIndex = place.anchors.size - 1
		editingAnchorPlaceId = place.id
		editingAnchorOriginalKey = id
		editingAnchorName = id
		markDirty()
	}

	private fun removeAnchor(place: PlaceDefinition) {
		val key = place.anchors.keys.toList().getOrNull(selectedAnchorIndex) ?: return
		place.anchors.remove(key)
		selectedAnchorIndex = clampIndex(selectedAnchorIndex, place.anchors.size)
		clearAnchorEdit()
		markDirty()
	}

	private fun renameAnchor(place: PlaceDefinition, oldKey: String, requested: String) {
		val sourceKey = if (editingAnchorPlaceId == place.id && editingAnchorOriginalKey.isNotBlank()) {
			editingAnchorOriginalKey
		} else {
			oldKey
		}
		val sanitized = QuestDefinition.sanitizeId(requested, "")
		if (sanitized.isBlank() || sanitized == sourceKey) {
			return
		}
		val anchor = place.anchors[sourceKey] ?: return
		val targetKey = uniqueId(sanitized, place.anchors.keys.filter { it != sourceKey }.toSet())
		place.anchors.remove(sourceKey)
		place.anchors[targetKey] = anchor
		editingAnchorPlaceId = place.id
		editingAnchorOriginalKey = targetKey
		editingAnchorName = requested
		selectedAnchorIndex = place.anchors.keys.indexOf(targetKey).takeIf { it >= 0 } ?: selectedAnchorIndex
	}

	private fun anchorEditValue(place: PlaceDefinition, key: String): String {
		if (editingAnchorPlaceId != place.id || editingAnchorOriginalKey != key) {
			editingAnchorPlaceId = place.id
			editingAnchorOriginalKey = key
			editingAnchorName = key
		}
		return editingAnchorName.ifBlank { key }
	}

	private fun clearAnchorEdit() {
		editingAnchorPlaceId = ""
		editingAnchorOriginalKey = ""
		editingAnchorName = ""
	}

	private fun addNpc() {
		val questId = selectedQuest()?.id ?: "shared"
		val id = uniqueId("npc", snapshot.npcs.filter { it.questId == questId }.map { it.npcId }.toSet())
		val npc = QuestNpcDefinition().apply {
			this.questId = questId
			npcId = id
			displayName = "New NPC"
			applyWandEntity(this)
			applyWandPosToNpc(this, start = false)
			applyWandPosToNpc(this, start = true)
		}.normalize()
		snapshot.npcs.add(npc)
		selectedNpcIndex = snapshot.npcs.lastIndex
		markDirty()
	}

	private fun addMovementFromWand(npc: QuestNpcDefinition) {
		val pos = snapshot.selection.first ?: return
		npc.movement.add(
			QuestNpcMovementStep().apply {
				stage = selectedStage()?.id ?: "stage"
				name = uniqueId("node", npc.movement.map { it.name }.toSet())
				dimension = snapshot.selection.dimension.ifBlank { "minecraft:overworld" }
				x = pos.x + 0.5
				y = pos.y + 1.0
				z = pos.z + 0.5
				order = npc.movement.size
			}.normalize(),
		)
		selectedMovementIndex = npc.movement.lastIndex
		markDirty()
	}

	private fun removeMovement(npc: QuestNpcDefinition) {
		if (npc.movement.isEmpty()) return
		npc.movement.removeAt(selectedMovementIndex)
		selectedMovementIndex = clampIndex(selectedMovementIndex, npc.movement.size)
		markDirty()
	}

	private fun applyWandRegion(place: PlaceDefinition) {
		val first = snapshot.selection.first ?: return
		val second = snapshot.selection.second ?: first
		place.dimension = snapshot.selection.dimension.ifBlank { place.dimension }
		place.bounds = PlaceBounds().apply {
			min = mutableListOf(minOf(first.x, second.x), minOf(first.y, second.y), minOf(first.z, second.z))
			max = mutableListOf(maxOf(first.x, second.x), maxOf(first.y, second.y), maxOf(first.z, second.z))
		}
		markDirty()
	}

	private fun applyWandPosToAnchor(anchor: PlaceAnchor) {
		val pos = snapshot.selection.first ?: return
		anchor.x = pos.x
		anchor.y = pos.y
		anchor.z = pos.z
		markDirty()
	}

	private fun applyWandEntity(npc: QuestNpcDefinition) {
		val entity = snapshot.selection.targetEntity ?: return
		npc.entityUuid = entity.uuid
		npc.entityType = entity.typeId
		npc.displayName = npc.displayName.ifBlank { entity.displayName }
		npc.dimension = entity.dimension
		markDirty()
	}

	private fun applyWandPosToNpc(npc: QuestNpcDefinition, start: Boolean) {
		val pos = snapshot.selection.first ?: return
		val dimension = snapshot.selection.dimension.ifBlank { "minecraft:overworld" }
		if (start) {
			npc.hasStartPosition = true
			npc.startDimension = dimension
			npc.startX = pos.x + 0.5
			npc.startY = pos.y.toDouble()
			npc.startZ = pos.z + 0.5
		} else {
			npc.dimension = dimension
			npc.x = pos.x + 0.5
			npc.y = pos.y.toDouble()
			npc.z = pos.z + 0.5
		}
		markDirty()
	}

	private fun applyWandPosToMovement(step: QuestNpcMovementStep) {
		val pos = snapshot.selection.first ?: return
		step.dimension = snapshot.selection.dimension.ifBlank { step.dimension }
		step.x = pos.x + 0.5
		step.y = pos.y + 1.0
		step.z = pos.z + 0.5
		markDirty()
	}

	private fun trackContainerAtWand(quest: QuestDefinition, item: QuestItemDefinition?) {
		val pos = snapshot.selection.first ?: return
		val itemId = item?.id ?: return
		val reference = QuestItemContainerReference().apply {
			questId = quest.id
			this.itemId = itemId
			count = containerCount
			dimension = snapshot.selection.dimension.ifBlank { "minecraft:overworld" }
			x = pos.x
			y = pos.y
			z = pos.z
		}.normalize()
		QuestEditorClientNetworking.save(
			QuestEditorNetworking.SAVE_KIND_CONTAINER,
			QuestEditorClientNetworking.gson.toJson(reference),
		)
		status = "Tracking container ${quest.id}/$itemId..."
	}

	private fun generateDraftQuest() {
		val request = draftRequest()
		QuestEditorClientNetworking.generateQuest(QuestEditorClientNetworking.gson.toJson(request))
		status = "Sending AI quest draft request..."
	}

	private fun previewDraftQuest() {
		val request = draftRequest()
		QuestEditorClientNetworking.previewQuest(QuestEditorClientNetworking.gson.toJson(request))
		draftPreviewSummary = ""
		status = "Requesting random quest idea..."
		rebuild()
	}

	private fun draftRequest(): QuestEditorDraftRequest =
		QuestEditorDraftRequest().apply {
			questId = draftQuestId
			title = draftTitle
			description = draftDescription
			stageBeats = draftStageBeats
			npcs = draftNpcs
			placesAndAnchors = draftPlacesAndAnchors
			itemsAndRewards = draftItemsAndRewards
			mobsAndChallenges = draftMobsAndChallenges
			tone = draftTone
			flowSections = easyFlowSections.mapIndexed { index, section ->
				QuestEditorFlowSection().apply {
					title = section.title
					what = section.what
					location = section.location
					who = section.who
				}.normalize(index)
			}.toMutableList()
		}

	private fun initializeEasyFlow(quest: QuestDefinition?) {
		if (easyFlowSections.isNotEmpty() && flowEditQuestId == (quest?.id ?: "")) {
			return
		}
		easyFlowSections.clear()
		flowEditQuestId = quest?.id ?: ""
		if (quest != null) {
			draftQuestId = quest.id
			draftTitle = quest.title
			draftDescription = quest.description
			draftTone = draftTone.ifBlank { "Match the existing quest's style" }
			quest.stages.forEachIndexed { index, stage ->
				val objectiveText = stage.objectives.joinToString("; ") { objective ->
					objective.description.ifBlank { "${objective.type}: ${objective.id}" }
				}
				val locations = (stage.objectives.flatMap { listOf(it.place, it.anchor) } +
					stage.spawns.flatMap { listOf(it.place, it.anchor) } +
					stage.interactions.flatMap { listOf(it.place, it.anchor) })
					.filter { it.isNotBlank() }
					.distinct()
				val people = (stage.objectives.map { it.npc } + stage.interactions.map { it.npc } + stage.spawns.map { it.displayName.ifBlank { it.entityType } })
					.filter { it.isNotBlank() }
					.distinct()
				easyFlowSections.add(
					QuestEditorFlowSection().apply {
						title = stage.id.ifBlank { "Section ${index + 1}" }
						what = listOf(stage.summary, objectiveText).filter { it.isNotBlank() }.joinToString("; ")
						location = locations.joinToString(", ")
						who = people.joinToString(", ")
					}.normalize(index),
				)
			}
		}
		if (easyFlowSections.isEmpty()) {
			easyFlowSections.add(QuestEditorFlowSection().normalize(0))
		}
		selectedFlowSectionIndex = 0
	}

	private fun syncDraftFromFlow() {
		easyFlowSections.forEachIndexed { index, section -> section.normalize(index) }
		draftStageBeats = easyFlowSections.mapIndexed { index, section ->
			"${index + 1}. ${section.title}: ${section.what.ifBlank { "AI decides the action" }}"
		}.joinToString("; ")
		draftPlacesAndAnchors = easyFlowSections.map { it.location }.filter { it.isNotBlank() }.distinct().joinToString("; ")
		draftNpcs = easyFlowSections.map { it.who }.filter { it.isNotBlank() }.distinct().joinToString("; ")
	}

	private fun moveSelectedFlowSection(direction: Int) {
		if (easyFlowSections.size < 2) return
		val from = selectedFlowSectionIndex.coerceIn(0, easyFlowSections.lastIndex)
		val to = (from + direction).coerceIn(0, easyFlowSections.lastIndex)
		if (from == to) return
		val moved = easyFlowSections.removeAt(from)
		easyFlowSections.add(to, moved)
		selectedFlowSectionIndex = to
		status = "Moved Flow section to position ${to + 1}."
		rebuild()
	}

	private fun loadNextFlowExample(openFlowEditor: Boolean) {
		val example = FLOW_EXAMPLES[nextFlowExampleIndex % FLOW_EXAMPLES.size]
		nextFlowExampleIndex = (nextFlowExampleIndex + 1) % FLOW_EXAMPLES.size
		draftQuestId = uniqueId(example.id, snapshot.quests.map { it.id }.toSet())
		draftTitle = example.title
		draftDescription = example.description
		draftTone = example.tone
		draftItemsAndRewards = "Let the AI create fitting quest items and a useful final reward."
		draftMobsAndChallenges = "Use the challenges described by each section; keep combat fair for a small party."
		easyFlowSections.clear()
		example.sections.forEachIndexed { index, spec ->
			easyFlowSections.add(
				QuestEditorFlowSection().apply {
					title = spec.title
					what = spec.what
					location = spec.location
					who = spec.who
				}.normalize(index),
			)
		}
		flowEditQuestId = "example:${example.id}"
		selectedFlowSectionIndex = 0
		syncDraftFromFlow()
		flowEditMode = openFlowEditor
		if (openFlowEditor) tab = Tab.FLOW
		status = "Loaded example '${example.title}'. Click Example again for another setup."
	}

	private fun clearDraftFields() {
		draftQuestId = ""
		draftTitle = ""
		draftDescription = ""
		draftStageBeats = ""
		draftNpcs = ""
		draftPlacesAndAnchors = ""
		draftItemsAndRewards = ""
		draftMobsAndChallenges = ""
		draftTone = ""
		draftPreviewSummary = ""
		easyFlowSections.clear()
		flowEditQuestId = ""
		selectedFlowSectionIndex = 0
	}

	// ---- Server operations ----
	private fun saveCurrent() {
		when (tab) {
			// Save must never trigger AI generation; the Draft tab has its own
			// explicit Generate Quest button.
			Tab.DRAFT -> status = "Nothing to save on the Draft tab. Use the Generate Quest button instead."
			Tab.PLACES -> selectedPlace()?.let(::savePlace)
			Tab.NPCS -> selectedNpc()?.let(::saveNpc)
			else -> selectedQuest()?.let(::saveQuest)
		}
	}

	private fun saveQuest(quest: QuestDefinition) {
		QuestEditorClientNetworking.save(
			QuestEditorNetworking.SAVE_KIND_QUEST,
			QuestEditorClientNetworking.gson.toJson(quest.normalize()),
		)
		status = "Saving quest ${quest.id}..."
	}

	private fun savePlace(place: PlaceDefinition) {
		QuestEditorClientNetworking.save(
			QuestEditorNetworking.SAVE_KIND_PLACE,
			QuestEditorClientNetworking.gson.toJson(place.normalize()),
		)
		status = "Saving place ${place.id}..."
	}

	private fun saveNpc(npc: QuestNpcDefinition) {
		QuestEditorClientNetworking.save(
			QuestEditorNetworking.SAVE_KIND_NPC,
			QuestEditorClientNetworking.gson.toJson(npc.normalize()),
		)
		status = "Saving NPC ${npc.questId}/${npc.npcId}..."
	}

	private fun sendCommand(command: String) {
		minecraft?.player?.connection?.sendCommand(command.removePrefix("/"))
	}

	private fun splitList(value: String): MutableList<String> =
		value.split(';', '|')
			.map { it.trim() }
			.filter { it.isNotBlank() }
			.toMutableList()

	private fun uniqueId(base: String, existing: Set<String>): String {
		val normalized = QuestDefinition.sanitizeId(base, "entry")
		if (normalized !in existing) return normalized
		var index = 2
		while ("${normalized}_$index" in existing) {
			index += 1
		}
		return "${normalized}_$index"
	}

	// ---- Custom drawing and scrolling layered around vanilla widgets ----
	override fun render(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
		renderBackground(guiGraphics)
		val headerBottom = bodyY() - 8
		guiGraphics.fill(0, 0, width, headerBottom, 0xCC10151D.toInt())
		guiGraphics.fill(0, headerBottom, 188, height, 0x9920252D.toInt())
		drawFlowchart(guiGraphics)
		labels.forEach { label ->
			guiGraphics.drawString(font, label.text, label.x, label.y, label.color, false)
		}
		drawScrollIndicators(guiGraphics)
		guiGraphics.drawString(font, "Quest Framework Editor", 10, 9, 0xFFFFFFFF.toInt(), false)
		val state = if (dirty) "Unsaved changes" else "Synced"
		guiGraphics.drawString(font, "$state - $status", 194, height - 14, if (dirty) 0xFFFFD966.toInt() else 0xFFB8E986.toInt(), false)
		val selection = snapshot.selection
		val pos = selection.first?.format() ?: "no wand pos1"
		guiGraphics.drawString(font, "Wand: ${selection.mode.ifBlank { "select" }} / $pos", 10, height - 14, 0xFFB9C7D5.toInt(), false)
		super.render(guiGraphics, mouseX, mouseY, partialTick)
		drawTexturePreviews(guiGraphics)
		overlayLabels.forEach { label ->
			guiGraphics.drawString(font, label.text, label.x, label.y, label.color, false)
		}
	}

	override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
		if (tab == Tab.FLOW && flowEditMode && button == 0) {
			val hit = flowSectionHitboxes.firstOrNull { box ->
				mouseX.toInt() in box.x..(box.x + box.w) && mouseY.toInt() in box.y..(box.y + box.h)
			}
			if (hit != null) {
				selectedFlowSectionIndex = hit.index
				draggingFlowSectionIndex = hit.index
				status = "Selected Flow section ${hit.index + 1}; drag it onto another section to reorder."
				rebuild()
				return true
			}
		}
		return super.mouseClicked(mouseX, mouseY, button)
	}

	override fun mouseDragged(mouseX: Double, mouseY: Double, button: Int, dragX: Double, dragY: Double): Boolean {
		if (tab == Tab.FLOW && flowEditMode && button == 0 && draggingFlowSectionIndex >= 0) {
			val target = flowSectionHitboxes.firstOrNull { box ->
				mouseX.toInt() in box.x..(box.x + box.w) && mouseY.toInt() in box.y..(box.y + box.h)
			}?.index
			if (target != null && target != draggingFlowSectionIndex && target in easyFlowSections.indices) {
				val moved = easyFlowSections.removeAt(draggingFlowSectionIndex)
				easyFlowSections.add(target, moved)
				draggingFlowSectionIndex = target
				selectedFlowSectionIndex = target
				status = "Reordered Flow sections."
				rebuild()
			}
			return true
		}
		return super.mouseDragged(mouseX, mouseY, button, dragX, dragY)
	}

	override fun mouseReleased(mouseX: Double, mouseY: Double, button: Int): Boolean {
		if (draggingFlowSectionIndex >= 0 && button == 0) {
			draggingFlowSectionIndex = -1
			return true
		}
		return super.mouseReleased(mouseX, mouseY, button)
	}

	override fun mouseScrolled(mouseX: Double, mouseY: Double, delta: Double): Boolean {
		scrollIndicators.firstOrNull { indicator ->
			mouseX.toInt() in (indicator.x - 10)..(indicator.x + 12) &&
				mouseY.toInt() in indicator.y..(indicator.y + indicator.h)
		}?.let { indicator ->
			val pages = ((indicator.total - 1) / indicator.rows + 1).coerceAtLeast(1)
			val current = (listPages[indicator.key] ?: indicator.page).coerceIn(0, pages - 1)
			val next = (current + if (delta < 0.0) 1 else -1).coerceIn(0, pages - 1)
			if (next != current) {
				listPages[indicator.key] = next
				rebuild()
				return true
			}
		}
		return super.mouseScrolled(mouseX, mouseY, delta)
	}

	private fun drawScrollIndicators(guiGraphics: GuiGraphics) {
		scrollIndicators.forEach { indicator ->
			val pages = ((indicator.total - 1) / indicator.rows + 1).coerceAtLeast(1)
			val trackX = indicator.x
			val top = indicator.y
			val bottom = indicator.y + indicator.h
			guiGraphics.fill(trackX, top, trackX + 3, bottom, 0xAA56616E.toInt())
			val thumbH = ((indicator.h * indicator.rows.toDouble()) / indicator.total)
				.toInt()
				.coerceIn(10, indicator.h)
			val thumbY = if (pages <= 1) {
				top
			} else {
				top + ((indicator.h - thumbH) * indicator.page) / (pages - 1)
			}
			guiGraphics.fill(trackX - 1, thumbY, trackX + 4, thumbY + thumbH, 0xFFE6E6E6.toInt())
		}
	}

	private fun drawFlowchart(guiGraphics: GuiGraphics) {
		if (flowBoxes.isEmpty() && flowEdges.isEmpty()) {
			return
		}
		flowEdges.forEach { edge ->
			drawFlowEdge(guiGraphics, edge)
		}
		flowBoxes.forEach { box ->
			guiGraphics.fill(box.x, box.y, box.x + box.w, box.y + box.h, box.fill)
			drawBorder(guiGraphics, box.x, box.y, box.w, box.h, box.border)
			guiGraphics.drawString(font, fitText(box.title, box.w - 12), box.x + 6, box.y + 6, 0xFFFFD37A.toInt(), false)
			box.lines.take(4).forEachIndexed { index, line ->
				guiGraphics.drawString(font, fitText(line, box.w - 12), box.x + 6, box.y + 20 + index * 11, 0xFFE6E6E6.toInt(), false)
			}
		}
	}

	private fun drawFlowEdge(guiGraphics: GuiGraphics, edge: FlowEdge) {
		if (edge.x1 == edge.x2) {
			val top = minOf(edge.y1, edge.y2)
			val bottom = maxOf(edge.y1, edge.y2)
			guiGraphics.fill(edge.x1 - 1, top, edge.x1 + 1, bottom, edge.color)
			drawArrowDown(guiGraphics, edge.x2, edge.y2, edge.color)
			return
		}
		if (edge.y1 == edge.y2) {
			val left = minOf(edge.x1, edge.x2)
			val right = maxOf(edge.x1, edge.x2)
			guiGraphics.fill(left, edge.y1 - 1, right, edge.y1 + 1, edge.color)
			drawArrowRight(guiGraphics, edge.x2, edge.y2, edge.color)
			return
		}
		val midY = (edge.y1 + edge.y2) / 2
		guiGraphics.fill(edge.x1 - 1, minOf(edge.y1, midY), edge.x1 + 1, maxOf(edge.y1, midY), edge.color)
		guiGraphics.fill(minOf(edge.x1, edge.x2), midY - 1, maxOf(edge.x1, edge.x2), midY + 1, edge.color)
		guiGraphics.fill(edge.x2 - 1, minOf(midY, edge.y2), edge.x2 + 1, maxOf(midY, edge.y2), edge.color)
		drawArrowDown(guiGraphics, edge.x2, edge.y2, edge.color)
	}

	private fun drawArrowRight(guiGraphics: GuiGraphics, x: Int, y: Int, color: Int) {
		guiGraphics.fill(x - 4, y - 3, x, y + 4, color)
		guiGraphics.fill(x - 7, y - 2, x - 4, y + 3, color)
	}

	private fun drawArrowDown(guiGraphics: GuiGraphics, x: Int, y: Int, color: Int) {
		guiGraphics.fill(x - 3, y - 4, x + 4, y, color)
		guiGraphics.fill(x - 2, y - 7, x + 3, y - 4, color)
	}

	private fun drawBorder(guiGraphics: GuiGraphics, x: Int, y: Int, w: Int, h: Int, color: Int) {
		guiGraphics.fill(x, y, x + w, y + 1, color)
		guiGraphics.fill(x, y + h - 1, x + w, y + h, color)
		guiGraphics.fill(x, y, x + 1, y + h, color)
		guiGraphics.fill(x + w - 1, y, x + w, y + h, color)
	}

	private fun fitText(text: String, maxWidth: Int): String {
		if (font.width(text) <= maxWidth) {
			return text
		}
		var candidate = text
		while (candidate.length > 3 && font.width("$candidate...") > maxWidth) {
			candidate = candidate.dropLast(1)
		}
		return if (candidate.length <= 3) candidate else "$candidate..."
	}

	private fun drawTexturePreviews(guiGraphics: GuiGraphics) {
		texturePreviews.forEach { preview ->
			drawChecker(guiGraphics, preview.x, preview.y, preview.size, preview.size)
			guiGraphics.fill(preview.x - 1, preview.y - 1, preview.x + preview.size + 1, preview.y, 0xFFB9C7D5.toInt())
			guiGraphics.fill(preview.x - 1, preview.y + preview.size, preview.x + preview.size + 1, preview.y + preview.size + 1, 0xFFB9C7D5.toInt())
			guiGraphics.fill(preview.x - 1, preview.y, preview.x, preview.y + preview.size, 0xFFB9C7D5.toInt())
			guiGraphics.fill(preview.x + preview.size, preview.y, preview.x + preview.size + 1, preview.y + preview.size, 0xFFB9C7D5.toInt())
			val location = QuestTextureClientCache.location(preview.key)
			if (location == null) {
				guiGraphics.drawString(font, "?", preview.x + preview.size / 2 - 2, preview.y + preview.size / 2 - 4, 0xFFFFD966.toInt(), false)
				return@forEach
			}
			val (textureWidth, textureHeight) = QuestTextureClientCache.size(preview.key)
			guiGraphics.blit(location, preview.x, preview.y, preview.size, preview.size, 0f, 0f, textureWidth, textureHeight, textureWidth, textureHeight)
		}
	}

	private fun drawChecker(guiGraphics: GuiGraphics, x: Int, y: Int, w: Int, h: Int) {
		val cell = 4
		var yy = y
		while (yy < y + h) {
			var xx = x
			while (xx < x + w) {
				val even = ((xx - x) / cell + (yy - y) / cell) % 2 == 0
				guiGraphics.fill(xx, yy, (xx + cell).coerceAtMost(x + w), (yy + cell).coerceAtMost(y + h), if (even) 0xFF606060.toInt() else 0xFF424242.toInt())
				xx += cell
			}
			yy += cell
		}
	}

	companion object {
		private val FLOW_EXAMPLES = listOf(
			FlowExample(
				id = "missing_shipment_example",
				title = "The Missing Shipment",
				description = "A practical fetch-and-delivery quest that starts with an NPC, sends the player to recover supplies, and ends with a hand-in.",
				tone = "grounded village adventure",
				sections = listOf(
					FlowSectionSpec("Get the Job", "Talk to Quartermaster Elian and accept the search for a missing medicine shipment.", "village_storehouse / counter", "quartermaster_elian"),
					FlowSectionSpec("Follow the Trail", "Visit the overturned cart and inspect the scene.", "forest_road / broken_cart", "player; optional wounded_guard"),
					FlowSectionSpec("Recover Supplies", "Defeat the thieves and collect three medicine crates.", "bandit_camp / supply_tent", "bandits; bandit_leader"),
					FlowSectionSpec("Deliver the Medicine", "Deliver all recovered crates to Healer Mira.", "village_clinic / medicine_table", "healer_mira"),
				),
			),
			FlowExample(
				id = "crypt_of_ash_example",
				title = "Crypt of Ash",
				description = "A dungeon-style hunt with exploration, combat, a relic objective, and a return to the quest giver.",
				tone = "dark heroic fantasy",
				sections = listOf(
					FlowSectionSpec("A Scholar's Warning", "Speak with Scholar Veyra about undead activity and receive an ash lantern.", "town_library / map_table", "scholar_veyra"),
					FlowSectionSpec("Enter the Crypt", "Travel to the old crypt and use the ash lantern at the sealed door.", "ash_crypt / sealed_door", "player"),
					FlowSectionSpec("Clear the Burial Hall", "Defeat eight ash skeletons while surviving inside the burial hall.", "ash_crypt / burial_hall", "ash_skeletons"),
					FlowSectionSpec("Claim the Relic", "Defeat the crypt warden and obtain the ember reliquary.", "ash_crypt / reliquary", "crypt_warden"),
					FlowSectionSpec("Report Back", "Return the relic to Scholar Veyra and receive a reward.", "town_library / map_table", "scholar_veyra"),
				),
			),
			FlowExample(
				id = "hold_the_gate_example",
				title = "Hold the Gate",
				description = "An MMO-style escort and defense quest combining travel, preparation, waves of enemies, and timed survival.",
				tone = "urgent cooperative defense",
				sections = listOf(
					FlowSectionSpec("Meet the Scout", "Talk to Scout Ryn and agree to escort them to the frontier gate.", "riverside_outpost / scout_post", "scout_ryn"),
					FlowSectionSpec("Escort to the Gate", "Keep Scout Ryn close and alive while travelling to the frontier gate.", "frontier_trail to frontier_gate", "scout_ryn; roaming raiders"),
					FlowSectionSpec("Prepare Defenses", "Place two barricades at marked anchors and deliver arrows to Captain Tor.", "frontier_gate / west_slot and east_slot", "captain_tor"),
					FlowSectionSpec("Repel the Raid", "Defeat three waves of pillagers and survive for ninety seconds.", "frontier_gate / defense_zone", "captain_tor; scout_ryn; pillager waves"),
					FlowSectionSpec("Collect Payment", "Speak with Captain Tor after the gate is secure.", "frontier_gate / command_post", "captain_tor"),
				),
			),
		)
		private val OBJECTIVE_TYPES = listOf(
			"talk_to_npc",
			"return_to_npc",
			"use_item",
			"kill_mob",
			"kill_mobs",
			"enter_place",
			"visit_anchor",
			"obtain_item",
			"npc_follow_player",
			"escort_npc",
			"follow_npc",
			"deliver_item",
			"deliver_items",
			"collect_item",
			"craft_item",
			"mine_block",
			"break_block",
			"place_block",
			"place_block_at_anchor",
			"use_vanilla_item",
			"interact_entity",
			"breed_animals",
			"catch_fish",
			"trade_with_villager",
			"reach_level",
			"gain_experience",
			"survive",
			"wait",
		)
		private val REWARD_TYPES = listOf("give_item", "take_item", "remove_item", "take_percent_item", "take_percentage_item")
		private val INTERACTION_TYPES = listOf(
			"swing",
			"swing_hand",
			"fake_interact",
			"open_door",
			"close_door",
			"toggle_door",
			"pull_lever",
			"toggle_lever",
			"lever_on",
			"lever_off",
			"press_button",
			"button_press",
			"insert_item",
			"put_item",
			"container_insert",
			"furnace_input",
			"furnace_fuel",
		)
		private val ITEM_BEHAVIORS = listOf("", "advance_stage_on_use", "complete_objective_on_use", "unlock_anchor")
		private val CLEANUP_MODES = listOf("remove_on_complete", "strip_tags_on_complete", "keep_as_reward", "keep", "keep_with_tags")
		private val DUMMY_ITEMS = listOf(
			"dummy_item", "dummy_key", "dummy_tool", "dummy_weapon", "dummy_food", "dummy_drink", "dummy_block_item",
			"dummy_torch", "dummy_stairs", "dummy_wall", "dummy_fence", "dummy_door", "dummy_slab", "dummy_carpet",
			"dummy_helmet", "dummy_chestplate", "dummy_leggings", "dummy_boots",
		)
		private val ARMOR_SET_PIECES = listOf(
			"dummy_helmet" to "helmet",
			"dummy_chestplate" to "chestplate",
			"dummy_leggings" to "leggings",
			"dummy_boots" to "boots",
		)
		private val TOOL_SET_PIECES = listOf(
			"dummy_weapon" to "sword",
			"dummy_tool" to "pickaxe",
			"dummy_tool" to "axe",
			"dummy_tool" to "shovel",
			"dummy_tool" to "hoe",
		)
		private val BLOCK_SET_PIECES = listOf(
			"dummy_block_item" to "block",
			"dummy_block_item" to "bricks",
			"dummy_block_item" to "tiles",
			"dummy_block_item" to "pillar",
			"dummy_block_item" to "chiseled",
			"dummy_block_item" to "polished",
		)
		private val COMMON_ENTITIES = listOf(
			"quest-framework:person",
			"minecraft:zombie",
			"minecraft:skeleton",
			"minecraft:spider",
			"minecraft:creeper",
			"minecraft:pillager",
			"minecraft:villager",
			"minecraft:cow",
			"minecraft:sheep",
		)
	}

	private fun QuestEditorBlockPos.format(): String = "$x,$y,$z"
}

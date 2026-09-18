package quest_framework.flood.client

import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import quest_framework.flood.quest.QuestLogActiveEntry
import quest_framework.flood.quest.QuestLogCompletedEntry
import quest_framework.flood.quest.QuestLogSnapshot

/** Read-only quest journal rendered from a server-authoritative snapshot. */
class QuestLogScreen(
	private val snapshot: QuestLogSnapshot,
) : Screen(Component.literal("Quest Log")) {

	private var selectedActive: QuestLogActiveEntry? = snapshot.activeQuests.firstOrNull()
	private var selectedCompleted: QuestLogCompletedEntry? = if (selectedActive == null) snapshot.completedQuests.firstOrNull() else null

	override fun init() {
		clearWidgets()
		addRenderableWidget(
			Button.builder(Component.literal("Close")) { onClose() }
				.bounds(width / 2 - 50, height - 28, 100, 20)
				.build()
		)
	}

	override fun isPauseScreen(): Boolean = false

	override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
		if (button == 0) {
			val leftWidth = 140
			val topY = 35
			var currentY = topY
			val itemHeight = 18

			if (mouseX in 14.0..leftWidth.toDouble()) {
				snapshot.activeQuests.forEach { entry ->
					if (mouseY >= currentY && mouseY < currentY + itemHeight) {
						selectedActive = entry
						selectedCompleted = null
						return true
					}
					currentY += itemHeight
				}
				snapshot.completedQuests.forEach { entry ->
					if (mouseY >= currentY && mouseY < currentY + itemHeight) {
						selectedActive = null
						selectedCompleted = entry
						return true
					}
					currentY += itemHeight
				}
			}
		}
		return super.mouseClicked(mouseX, mouseY, button)
	}

	override fun render(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
		renderBackground(graphics)

		val leftWidth = 140
		val panelX = leftWidth + 14
		val panelWidth = width - panelX - 14

		// Left sidebar background
		graphics.fill(10, 25, leftWidth, height - 35, 0xAA000000.toInt())
		// Right detail panel background
		graphics.fill(panelX, 25, width - 10, height - 35, 0xAA000000.toInt())

		// Title
		graphics.drawCenteredString(font, title, width / 2, 10, 0xFFFFAA)

		var listY = 35
		val itemHeight = 18

		if (snapshot.activeQuests.isEmpty() && snapshot.completedQuests.isEmpty()) {
			graphics.drawString(font, "No quests in log.", 18, listY, 0xAAAAAA)
		} else {
			snapshot.activeQuests.forEach { entry ->
				val isSelected = selectedActive?.questId == entry.questId
				val color = if (isSelected) 0xFFFFAA else 0xFFFFFF
				if (isSelected) {
					graphics.fill(12, listY - 2, leftWidth - 2, listY + itemHeight - 4, 0x44FFFFFF)
				}
				val label = font.plainSubstrByWidth(entry.title, leftWidth - 20)
				graphics.drawString(font, "! $label", 16, listY, color)
				listY += itemHeight
			}

			snapshot.completedQuests.forEach { entry ->
				val isSelected = selectedCompleted?.questId == entry.questId
				val color = if (isSelected) 0x55FF55 else 0xAAAAAA
				if (isSelected) {
					graphics.fill(12, listY - 2, leftWidth - 2, listY + itemHeight - 4, 0x44FFFFFF)
				}
				val label = font.plainSubstrByWidth(entry.title, leftWidth - 20)
				graphics.drawString(font, "v $label", 16, listY, color)
				listY += itemHeight
			}
		}

		// Detail Panel
		var detailY = 35
		val active = selectedActive
		val completed = selectedCompleted
		if (active != null) {
			graphics.drawString(font, active.title, panelX + 10, detailY, 0xFFFFAA)
			detailY += 14
			graphics.drawString(font, "[ IN PROGRESS ]", panelX + 10, detailY, 0xFFFF55)
			detailY += 16

			if (active.description.isNotBlank()) {
				val descLines = font.split(Component.literal(active.description), panelWidth - 20)
				descLines.forEach { line ->
					graphics.drawString(font, line, panelX + 10, detailY, 0xDDDDDD)
					detailY += 12
				}
				detailY += 6
			}

			if (active.currentStageSummary.isNotBlank()) {
				graphics.drawString(font, "Current Beat: ${active.currentStageSummary}", panelX + 10, detailY, 0xFFAA00)
				detailY += 16
			}

			graphics.drawString(font, "Objectives:", panelX + 10, detailY, 0xFFFFAA)
			detailY += 14
			active.objectives.forEach { obj ->
				val checkbox = if (obj.completed) "[x]" else "[ ]"
				val color = if (obj.completed) 0x55FF55 else 0xFFFFFF
				val lineText = "$checkbox ${obj.description}${obj.progressText}"
				val lines = font.split(Component.literal(lineText), panelWidth - 30)
				lines.forEach { line ->
					graphics.drawString(font, line, panelX + 16, detailY, color)
					detailY += 12
				}
			}
		} else if (completed != null) {
			graphics.drawString(font, completed.title, panelX + 10, detailY, 0x55FF55)
			detailY += 14
			graphics.drawString(font, "[ COMPLETED ]", panelX + 10, detailY, 0x55FF55)
			detailY += 16

			if (completed.description.isNotBlank()) {
				val descLines = font.split(Component.literal(completed.description), panelWidth - 20)
				descLines.forEach { line ->
					graphics.drawString(font, line, panelX + 10, detailY, 0xDDDDDD)
					detailY += 12
				}
				detailY += 10
			}

			if (completed.completionMessage.isNotBlank()) {
				val msgLines = font.split(Component.literal(completed.completionMessage), panelWidth - 20)
				msgLines.forEach { line ->
					graphics.drawString(font, line, panelX + 10, detailY, 0xAAAAFF)
					detailY += 12
				}
			}
		} else {
			graphics.drawString(font, "Select a quest on the left to inspect.", panelX + 10, detailY, 0xAAAAAA)
		}

		super.render(graphics, mouseX, mouseY, partialTick)
	}
}

package quest_framework.flood.quest

import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket
import net.minecraft.server.level.ServerPlayer

/** Centralizes player-facing titles, action bars, and quest chat formatting. */
object QuestNotificationService {
	fun questStarted(player: ServerPlayer, quest: QuestDefinition, progress: QuestProgress) {
		val stage = quest.stage(progress.currentStage)
		sendTitle(
			player,
			Component.literal(quest.title).withStyle(ChatFormatting.GOLD),
			Component.literal("Quest Started").withStyle(ChatFormatting.YELLOW),
			stay = 60,
		)
		sendObjectiveActionBar(player, stage, progress)
		sendQuestChatBlock(player, "Quest Started", quest.title, stage, progress)
	}

	fun objectiveComplete(player: ServerPlayer, objectiveId: String) {
		player.connection.send(
			ClientboundSetActionBarTextPacket(
				Component.literal("Objective complete: $objectiveId").withStyle(ChatFormatting.GREEN),
			),
		)
		player.sendSystemMessage(
			Component.literal("[Quest] ")
				.withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD)
				.append(Component.literal("Objective complete: $objectiveId").withStyle(ChatFormatting.GREEN)),
		)
	}

	fun objectiveProgress(player: ServerPlayer, objective: QuestObjective, current: Int, target: Int) {
		val label = objective.description.ifBlank { objective.id }
		player.connection.send(
			ClientboundSetActionBarTextPacket(
				Component.literal("$label: $current/$target").withStyle(ChatFormatting.AQUA),
			),
		)
		player.sendSystemMessage(
			Component.literal("[Quest] ")
				.withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD)
				.append(Component.literal("$label: $current/$target").withStyle(ChatFormatting.AQUA)),
		)
	}

	fun questUpdated(player: ServerPlayer, quest: QuestDefinition, progress: QuestProgress, message: String) {
		val stage = quest.stage(progress.currentStage)
		sendTitle(
			player,
			Component.literal("Quest Updated").withStyle(ChatFormatting.GOLD),
			Component.literal(stage?.summary?.ifBlank { message } ?: message).withStyle(ChatFormatting.YELLOW),
			stay = 50,
		)
		sendObjectiveActionBar(player, stage, progress)
		sendQuestChatBlock(player, "Quest Updated", message, stage, progress)
	}

	fun questCompleted(player: ServerPlayer, quest: QuestDefinition) {
		sendTitle(
			player,
			Component.literal(quest.title).withStyle(ChatFormatting.GOLD),
			Component.literal("Quest Complete").withStyle(ChatFormatting.GREEN),
			stay = 70,
		)
		player.sendSystemMessage(Component.literal(""))
		player.sendSystemMessage(
			Component.literal("[Quest Complete] ")
				.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
				.append(Component.literal(quest.title).withStyle(ChatFormatting.GOLD)),
		)
		player.sendSystemMessage(Component.literal(quest.completionMessage).withStyle(ChatFormatting.GRAY))
	}

	fun itemReceived(player: ServerPlayer, displayName: String) {
		player.connection.send(
			ClientboundSetActionBarTextPacket(
				Component.literal("Received quest item: $displayName").withStyle(ChatFormatting.GOLD),
			),
		)
		player.sendSystemMessage(
			Component.literal("[Quest Item] ")
				.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
				.append(Component.literal(displayName).withStyle(ChatFormatting.GOLD)),
		)
	}

	private fun sendTitle(
		player: ServerPlayer,
		title: Component,
		subtitle: Component,
		stay: Int,
	) {
		player.connection.send(ClientboundSetTitlesAnimationPacket(10, stay, 20))
		player.connection.send(ClientboundSetSubtitleTextPacket(subtitle))
		player.connection.send(ClientboundSetTitleTextPacket(title))
	}

	private fun sendObjectiveActionBar(player: ServerPlayer, stage: QuestStage?, progress: QuestProgress) {
		val objectiveText = activeObjectiveText(stage, progress)
		if (objectiveText.isBlank()) {
			return
		}

		player.connection.send(
			ClientboundSetActionBarTextPacket(
				Component.literal(objectiveText).withStyle(ChatFormatting.AQUA),
			),
		)
	}

	fun itemTaken(player: ServerPlayer, displayName: String, count: Int, reason: String = "") {
		val reasonText = reason.ifBlank { "quest handoff" }
		player.connection.send(
			ClientboundSetActionBarTextPacket(
				Component.literal("Turned in $count x $displayName").withStyle(ChatFormatting.GOLD),
			),
		)
		player.sendSystemMessage(
			Component.literal("[Quest Item] ")
				.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
				.append(Component.literal("Turned in $count x $displayName").withStyle(ChatFormatting.GOLD))
				.append(Component.literal(" ($reasonText)").withStyle(ChatFormatting.GRAY)),
		)
	}

	private fun sendQuestChatBlock(
		player: ServerPlayer,
		header: String,
		body: String,
		stage: QuestStage?,
		progress: QuestProgress,
	) {
		player.sendSystemMessage(Component.literal(""))
		player.sendSystemMessage(
			Component.literal("[Quest] ")
				.withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD)
				.append(Component.literal(header).withStyle(ChatFormatting.GOLD))
				.append(Component.literal(": ").withStyle(ChatFormatting.GRAY))
				.append(Component.literal(body).withStyle(ChatFormatting.WHITE)),
		)
		val objectiveText = activeObjectiveText(stage, progress)
		if (objectiveText.isNotBlank()) {
			player.sendSystemMessage(
				Component.literal("  Objective: ").withStyle(ChatFormatting.GRAY)
					.append(Component.literal(objectiveText).withStyle(ChatFormatting.AQUA)),
			)
		}
	}

	private fun activeObjectiveText(stage: QuestStage?, progress: QuestProgress): String =
		stage
			?.objectives
			?.filter { it.id !in progress.completedObjectives }
			?.joinToString(" | ") { objective ->
				val label = objective.description.ifBlank { objective.id }
				if (objective.count > 1) {
					"$label (${progress.objectiveProgress[objective.id] ?: 0}/${objective.count})"
				} else {
					label
				}
			}
			.orEmpty()
}

package quest_framework.flood.quest

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import quest_framework.flood.QuestFramework

/** Builds quest-log snapshots from authoritative progress and opens the UI. */
object QuestLogService {
	val OPEN_QUEST_LOG: ResourceLocation = QuestFramework.id("open_quest_log")
	private const val MAX_PACKET_CHARS = 1_048_576

	private val gson: Gson = GsonBuilder()
		.setPrettyPrinting()
		.disableHtmlEscaping()
		.create()

	fun snapshot(player: ServerPlayer): QuestLogSnapshot {
		val playerProgress = QuestProgressStore.get(player.server, player.uuid)
		val snapshot = QuestLogSnapshot()

		playerProgress.quests.values
			.filter { it.active && !it.completed }
			.forEach { progress ->
				val quest = QuestRegistry.find(progress.questId) ?: return@forEach
				val stage = quest.stage(progress.currentStage)
				val entry = QuestLogActiveEntry().apply {
					questId = quest.id
					title = quest.title.ifBlank { quest.id }
					description = quest.description
					currentStageId = progress.currentStage
					currentStageSummary = stage?.summary.orEmpty()
				}
				stage?.objectives?.forEach { objective ->
					val done = objective.id in progress.completedObjectives
					val progressCount = progress.objectiveProgress[objective.id] ?: 0
					val required = objective.requiredProgress()
					val suffix = if (objective.type == "survive" || objective.type == "wait") "s" else ""
					val countText = if (required > 1) " ($progressCount/$required$suffix)" else ""
					entry.objectives.add(
						QuestLogObjectiveEntry().apply {
							id = objective.id
							description = objective.description.ifBlank { objective.id }
							completed = done
							progressText = countText
						}
					)
				}
				snapshot.activeQuests.add(entry)
			}

		playerProgress.quests.values
			.filter { it.completed }
			.forEach { progress ->
				val quest = QuestRegistry.find(progress.questId) ?: return@forEach
				snapshot.completedQuests.add(
					QuestLogCompletedEntry().apply {
						questId = quest.id
						title = quest.title.ifBlank { quest.id }
						description = quest.description
						completionMessage = quest.completionMessage
					}
				)
			}

		return snapshot
	}

	fun openQuestLog(player: ServerPlayer) {
		val snapshot = snapshot(player)

		if (ServerPlayNetworking.canSend(player, OPEN_QUEST_LOG)) {
			val payload = gson.toJson(snapshot)
			val buf = PacketByteBufs.create()
			buf.writeUtf(payload, MAX_PACKET_CHARS)
			ServerPlayNetworking.send(player, OPEN_QUEST_LOG, buf)
		}

		printChatSummary(player, snapshot)
	}

	private fun printChatSummary(player: ServerPlayer, snapshot: QuestLogSnapshot) {
		player.sendSystemMessage(Component.literal("=== Quest Log ===").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD))
		if (snapshot.activeQuests.isEmpty() && snapshot.completedQuests.isEmpty()) {
			player.sendSystemMessage(Component.literal("No quests started yet.").withStyle(ChatFormatting.GRAY))
			return
		}

		if (snapshot.activeQuests.isNotEmpty()) {
			player.sendSystemMessage(Component.literal("Active Quests:").withStyle(ChatFormatting.YELLOW))
			snapshot.activeQuests.forEach { active ->
				player.sendSystemMessage(Component.literal("  [!] ${active.title}").withStyle(ChatFormatting.WHITE, ChatFormatting.BOLD))
				if (active.currentStageSummary.isNotBlank()) {
					player.sendSystemMessage(Component.literal("      ${active.currentStageSummary}").withStyle(ChatFormatting.GRAY))
				}
				active.objectives.forEach { obj ->
					val checkbox = if (obj.completed) "[x]" else "[ ]"
					val style = if (obj.completed) ChatFormatting.GREEN else ChatFormatting.WHITE
					player.sendSystemMessage(Component.literal("      $checkbox ${obj.description}${obj.progressText}").withStyle(style))
				}
			}
		}

		if (snapshot.completedQuests.isNotEmpty()) {
			player.sendSystemMessage(Component.literal("Completed Quests:").withStyle(ChatFormatting.DARK_GREEN))
			snapshot.completedQuests.forEach { comp ->
				player.sendSystemMessage(Component.literal("  [x] ${comp.title}").withStyle(ChatFormatting.GRAY))
			}
		}
	}
}

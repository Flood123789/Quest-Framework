package quest_framework.flood.dialogue

import net.fabricmc.fabric.api.message.v1.ServerMessageEvents
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import quest_framework.flood.config.ModConfig
import quest_framework.flood.npc.QuestNpcDefinition
import quest_framework.flood.npc.QuestNpcRegistry
import quest_framework.flood.quest.QuestEngine
import java.util.UUID

/** Temporary chat focus; it is intentionally not persisted across restarts. */
private data class ActiveNpcConversation(
	val questId: String,
	val npcId: String,
	val entityUuid: String,
	var focusedAtTick: Long,
	var expiresAtTick: Long,
)

/**
 * Routes ordinary player chat to the most recently focused nearby quest NPC.
 * Returning `false` from Fabric's allow-chat callback consumes NPC-directed
 * chat; the configured escape prefix deliberately bypasses that interception.
 */
object QuestNpcConversationManager {
	private val activeConversations = mutableMapOf<UUID, ActiveNpcConversation>()
	private val goodbyePattern = Regex(
		"^\\s*(?:bye|goodbye|farewell|that(?:'s| is) all|never mind|stop talking|cancel)\\s*[.!?]*\\s*$",
		RegexOption.IGNORE_CASE,
	)

	fun register() {
		ServerMessageEvents.ALLOW_CHAT_MESSAGE.register { message, sender, _ ->
			!handleChat(sender, message.signedContent())
		}
	}

	fun focus(player: ServerPlayer, npc: QuestNpcDefinition) {
		val now = player.serverLevel().gameTime
		val contextQuestId = QuestEngine.activeQuestForNpc(player, npc.npcId) ?: npc.questId
		val existing = activeConversations[player.uuid]
		if (
			existing != null &&
			existing.questId == contextQuestId &&
			existing.npcId == npc.npcId &&
			now - existing.focusedAtTick <= 10L
		) {
			existing.expiresAtTick = now + ModConfig.current.runtime.npcConversationTimeoutSeconds * 20L
			return
		}

		activeConversations[player.uuid] = ActiveNpcConversation(
			questId = contextQuestId,
			npcId = npc.npcId,
			entityUuid = npc.entityUuid,
			focusedAtTick = now,
			expiresAtTick = now + ModConfig.current.runtime.npcConversationTimeoutSeconds * 20L,
		)

		player.sendSystemMessage(
			Component.literal("Now talking to ${npc.displayName}. Type normally to speak, or ${ModConfig.current.runtime.npcChatEscapePrefix} first to chat globally.")
				.withStyle(ChatFormatting.GRAY),
		)
		QuestEngine.onNpcTalk(player, contextQuestId, npc.npcId)
		NpcDialogueService.reply(npc, player, "I am ready for the next quest step.", contextQuestId)
			.thenAccept { reply ->
				player.server.execute {
					val currentPlayer = player.server.playerList.getPlayer(player.uuid) ?: return@execute
					sendNpcLine(currentPlayer, npc, reply)
				}
			}
	}

	private fun handleChat(sender: ServerPlayer, rawText: String): Boolean {
		val focus = activeConversations[sender.uuid] ?: return false
		val text = rawText.trim()
		if (text.isBlank()) {
			return true
		}

		val config = ModConfig.current.runtime
		if (text.startsWith(config.npcChatEscapePrefix)) {
			return false
		}

		val now = sender.serverLevel().gameTime
		if (now > focus.expiresAtTick) {
			activeConversations.remove(sender.uuid)
			sender.sendSystemMessage(Component.literal("Your NPC conversation has faded. Right-click the NPC to talk again.").withStyle(ChatFormatting.GRAY))
			return false
		}

		val npc = QuestNpcRegistry.find(focus.questId, focus.npcId)
		if (npc == null) {
			activeConversations.remove(sender.uuid)
			sender.sendSystemMessage(Component.literal("That NPC is no longer configured.").withStyle(ChatFormatting.GRAY))
			return true
		}

		if (!isNearNpc(sender, npc)) {
			activeConversations.remove(sender.uuid)
			sender.sendSystemMessage(Component.literal("${npc.displayName} is too far away to hear you.").withStyle(ChatFormatting.GRAY))
			return false
		}

		if (goodbyePattern.matches(text)) {
			activeConversations.remove(sender.uuid)
			sendNpcLine(sender, npc, "${npc.displayName}: Until next time.")
			return true
		}

		focus.expiresAtTick = now + config.npcConversationTimeoutSeconds * 20L
		sendPlayerTurn(sender, npc, text)
		NpcDialogueService.reply(npc, sender, text, focus.questId)
			.thenAccept { reply ->
				sender.server.execute {
					val currentPlayer = sender.server.playerList.getPlayer(sender.uuid) ?: return@execute
					sendNpcLine(currentPlayer, npc, reply)
					QuestEngine.onNpcTalk(currentPlayer, focus.questId, npc.npcId)
				}
			}
		return true
	}

	private fun isNearNpc(player: ServerPlayer, npc: QuestNpcDefinition): Boolean {
		val entity = QuestNpcRegistry.findEntity(player.server, npc) ?: return false
		if (entity.level() !== player.level()) {
			return false
		}

		val radius = ModConfig.current.runtime.npcConversationRadiusBlocks
		return player.distanceToSqr(entity) <= radius * radius
	}

	private fun sendPlayerTurn(player: ServerPlayer, npc: QuestNpcDefinition, text: String) {
		sendNearNpc(
			player,
			npc,
			Component.literal("${player.scoreboardName}: ")
				.withStyle(ChatFormatting.YELLOW, ChatFormatting.BOLD)
				.append(Component.literal(text).withStyle(ChatFormatting.YELLOW)),
		)
	}

	private fun sendNpcLine(player: ServerPlayer, npc: QuestNpcDefinition, text: String) {
		val formatted = if (text.startsWith("${npc.displayName}:")) text else "${npc.displayName}: $text"
		sendNearNpc(
			player,
			npc,
			Component.literal(formatted)
				.withStyle(ChatFormatting.AQUA),
		)
	}

	private fun sendNearNpc(player: ServerPlayer, npc: QuestNpcDefinition, message: Component) {
		val entity = QuestNpcRegistry.findEntity(player.server, npc)
		val radius = ModConfig.current.runtime.npcConversationRadiusBlocks
		val recipients = if (entity != null) {
			player.server.playerList.players.filter { recipient ->
				recipient.level() === entity.level() && recipient.distanceToSqr(entity) <= radius * radius
			}
		} else {
			listOf(player)
		}

		recipients.forEach { it.sendSystemMessage(message) }
	}
}

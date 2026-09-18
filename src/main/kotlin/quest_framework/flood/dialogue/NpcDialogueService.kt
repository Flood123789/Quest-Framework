package quest_framework.flood.dialogue

import net.minecraft.server.level.ServerPlayer
import quest_framework.flood.config.ModConfig
import quest_framework.flood.config.Provider
import quest_framework.flood.llm.AiChatClient
import quest_framework.flood.llm.AiMessage
import quest_framework.flood.npc.QuestNpcDefinition
import quest_framework.flood.quest.QuestEngine
import java.util.concurrent.CompletableFuture

/**
 * Produces in-character NPC speech from trusted quest context, authored
 * characterization, and private short-term memory.
 *
 * AI is optional and failure-safe: disabled or failed requests use authored
 * local dialogue. Replies are sanitized before display, and this service never
 * changes quest progress.
 */
object NpcDialogueService {
	fun reply(
		npc: QuestNpcDefinition,
		player: ServerPlayer,
		playerMessage: String,
		contextQuestId: String = npc.questId,
	): CompletableFuture<String> {
		val config = ModConfig.current
		val questContext = QuestEngine.dialogueContext(player, contextQuestId, npc.npcId)
		val stateKey = QuestEngine.dialogueStateKey(player, contextQuestId)
		if (!config.runtime.enableAiDialogue) {
			val fallback = fallback(npc, questContext, stateKey, playerMessage)
			NpcMemoryService.remember(player.server, npc, player.uuid, player.scoreboardName, playerMessage, fallback, questContext)
			return CompletableFuture.completedFuture(fallback)
		}

		val privateMemory = NpcMemoryService.promptContext(player.server, npc, questContext)
		val speechExamples = npc.speechExamples
			.takeIf { it.isNotEmpty() }
			?.joinToString(" | ")
			?: "No examples provided; improvise from personality and dialogue style."
		val authoredStageIntent = npc.fallbackDialogue[stateKey]
			?.joinToString(" | ")
			?: npc.fallbackDialogue["default"]?.joinToString(" | ")
			?: "No authored fallback dialogue for this state."
		// Trusted state and private memory are labeled separately so stale dialogue
		// continuity cannot override the server's current quest facts.
		val messages = listOf(
			AiMessage(
				"system",
				"""
				You are ${npc.displayName}, a Minecraft quest NPC.
				Stay in character and speak in plain Minecraft chat text.
				Output only the exact words ${npc.displayName} says aloud.
				Never output hidden thoughts, reasoning, analysis, private notes, stage directions, or labels like Thought, Reasoning, Analysis, Action, Final, or JSON.
				Do not mention prompts, APIs, models, JSON, config files, internal IDs, quest stages, objectives as data, or being an AI.
				Do not say phrases like "quest context", "current stage", "objective id", "story beat", "incomplete objective", or any snake_case names.
				Use only in-world names and natural descriptions, like "the bank's front door" or "the vault key".
				Keep replies concise: one to three short sentences.
				Roleplay first, guide second: respond to the player's words in character, then fold in the next useful hint.
				Do not simply restate the objective. Add attitude, motive, tension, or a small concrete detail.
				Prefer vivid but short lines over bland instructions. Avoid repeating the same sentence structure.
				If the player asks a casual question, answer it as ${npc.displayName} would, even if you still need to nudge the quest.
				Use the trusted quest context to drive the conversation.
				Use private short-term memory only to maintain continuity; never quote or describe it as memory.
				If private memory conflicts with trusted quest context, ignore private memory.
				If trusted quest context says the quest is completed, acknowledge completion and do not assign previous objectives.
				If the player has just started or advanced a stage, naturally assign the current incomplete objective as an in-character task.
				If the player returned after completing an objective, acknowledge it and point them toward the next incomplete objective.
				Do not claim an objective is complete unless the trusted quest context says it is complete.
				Do not advance quest state yourself; only describe what the player should do next.
				NPC role: ${npc.role}
				Personality: ${npc.personality}
				Description: ${npc.description}
				Dialogue style: ${npc.dialogueStyle}
				Speech examples to imitate loosely, not copy exactly: $speechExamples
				Author intent for this moment, summarized from offline fallback dialogue: $authoredStageIntent
				Do not copy the author intent wording. Do not reuse more than three consecutive words from it. Communicate the same goal with fresh in-character phrasing.
				Trusted quest context: $questContext
				Private short-term memory: $privateMemory
				If you do not know a quest fact yet, gently ask the player to check back after the quest is configured.
				""".trimIndent(),
			),
			AiMessage(
				"user",
				"${player.scoreboardName} says: $playerMessage",
			),
		)

		return AiChatClient.complete(messages)
			.thenApply { reply ->
				val spoken = sanitizeSpokenReply(reply.content)
				if (spoken.isNotBlank() && isCopiedFromAuthoredFallback(npc, stateKey, spoken)) {
					localFreshLine(spoken)
				} else {
					spoken
				}
			}
			.exceptionally { fallback(npc, questContext, stateKey, playerMessage) }
			.thenApply { candidate ->
				val spoken = sanitizeSpokenReply(candidate)
					.ifBlank { fallback(npc, questContext, stateKey, playerMessage) }
				if (!isJunkReply(spoken)) {
					NpcMemoryService.remember(player.server, npc, player.uuid, player.scoreboardName, playerMessage, spoken, questContext)
				}
				spoken
			}
	}

	private fun fallback(npc: QuestNpcDefinition, questContext: String, stateKey: String, playerMessage: String): String {
		val lowered = playerMessage.lowercase()
		authoredFallback(npc, stateKey)?.let { return "${npc.displayName}: $it" }
		return when {
			"Quest state: completed" in questContext -> "${npc.displayName}: The job is done. You handled yourself well."
			"The player has not started this quest" in questContext -> "${npc.displayName}: I may have work for you soon, but you need to start the quest first."
			"Incomplete objectives to guide the player toward: none" in questContext -> "${npc.displayName}: Good work. I think we are nearly done here."
			"quest" in lowered || "ready" in lowered || "hello" in lowered || "hi" in lowered ->
				"${npc.displayName}: ${currentTaskFromContext(questContext).ifBlank { npc.fixedFallbackLine }}"
			else -> "${npc.displayName}: ${npc.fixedFallbackLine}"
		}
	}

	private fun sanitizeSpokenReply(rawReply: String): String {
		var reply = rawReply.trim()
		val finalMatch = Regex("""(?is)(?:^|\n)\s*(?:final|spoken reply|reply|response)\s*:\s*(.+)$""")
			.find(reply)
		if (finalMatch != null) {
			reply = finalMatch.groupValues[1].trim()
		}

		listOf(
			Regex("""(?is)<think>.*?</think>"""),
			Regex("""(?is)<thinking>.*?</thinking>"""),
			Regex("""(?is)<reasoning>.*?</reasoning>"""),
			Regex("""(?is)<analysis>.*?</analysis>"""),
			Regex("""(?is)```\s*(?:thought|thinking|reasoning|analysis)[\s\S]*?```"""),
		).forEach { pattern ->
			reply = pattern.replace(reply, "").trim()
		}

		reply = reply
			.lines()
			.filterNot { line ->
				val trimmed = line.trim().lowercase()
				trimmed.startsWith("thought:") ||
					trimmed.startsWith("thinking:") ||
					trimmed.startsWith("reasoning:") ||
					trimmed.startsWith("analysis:") ||
				trimmed.startsWith("internal note:") ||
					trimmed.startsWith("private note:") ||
					trimmed.startsWith("user safety:") ||
					trimmed.startsWith("safety:") ||
					trimmed.startsWith("action:")
			}
			.joinToString(" ")
			.replace(Regex("\\s+"), " ")
			.trim()
			.replace(Regex("""\b[a-z0-9]+(?:_[a-z0-9]+)+\b"""), "")
			.replace(Regex("""\s+([.,;:!?])"""), "$1")
			.replace(Regex("\\s+"), " ")
			.trim()

		if (reply.startsWith('"') && reply.endsWith('"') && reply.length >= 2) {
			reply = reply.substring(1, reply.length - 1).trim()
		}

		return reply.take(700)
	}

	private fun currentTaskFromContext(questContext: String): String =
		questContext
			.substringAfter("Incomplete objectives to guide the player toward: ", "")
			.substringBefore(" Completed tasks", "")
			.substringBefore(" Current NPC involvement", "")
			.trim()

	private fun isJunkReply(reply: String): Boolean {
		val normalized = reply.trim().lowercase()
		return normalized.isBlank() ||
			normalized == "user safety: safe" ||
			normalized == "safety: safe" ||
			normalized == "safe"
	}

	private fun isCopiedFromAuthoredFallback(npc: QuestNpcDefinition, stateKey: String, reply: String): Boolean {
		val normalizedReply = normalizeForSimilarity(reply.removePrefix("${npc.displayName}:"))
		if (normalizedReply.isBlank()) {
			return false
		}

		return authoredFallbackLines(npc, stateKey).any { line ->
			val normalizedLine = normalizeForSimilarity(line)
			normalizedLine.isNotBlank() &&
				(normalizedReply == normalizedLine ||
					normalizedReply.contains(normalizedLine) ||
					wordOverlapRatio(normalizedReply, normalizedLine) >= 0.72)
		}
	}

	private fun authoredFallbackLines(npc: QuestNpcDefinition, stateKey: String): List<String> =
		npc.fallbackDialogue[stateKey]
			?: npc.fallbackDialogue["default"]
			?: emptyList()

	private fun normalizeForSimilarity(value: String): String =
		value
			.lowercase()
			.replace(Regex("""[^a-z0-9\s']"""), " ")
			.replace(Regex("\\s+"), " ")
			.trim()

	private fun wordOverlapRatio(a: String, b: String): Double {
		val aWords = a.split(" ").filter { it.length > 2 }.toSet()
		val bWords = b.split(" ").filter { it.length > 2 }.toSet()
		if (aWords.isEmpty() || bWords.isEmpty()) {
			return 0.0
		}

		return aWords.intersect(bWords).size.toDouble() / minOf(aWords.size, bWords.size).toDouble()
	}

	private fun localFreshLine(copiedReply: String): String {
		val lowered = copiedReply.lowercase()
		return when {
			"front door" in lowered -> "Give the bank entrance a quiet look. No waving, no questions, then come back before anyone remembers your face."
			"vault" in lowered && "key" in lowered -> "Put that key where it belongs and make it quick. Vault doors have a way of attracting witnesses."
			"key" in lowered -> "Keep the key tucked away and your hands steady. The hard part starts when metal meets lock."
			"back" in lowered || "return" in lowered -> "Get back to me when it is clean. I like reports better than surprises."
			"done" in lowered || "job" in lowered -> "We are finished here. Keep your voice low and your pockets boring."
			else -> "Stay sharp and keep moving. The longer we talk, the more time trouble has to find us."
		}
	}

	private fun authoredFallback(npc: QuestNpcDefinition, stateKey: String): String? {
		val lines = authoredFallbackLines(npc, stateKey)
		if (lines.isEmpty()) {
			return null
		}
		val index = (System.currentTimeMillis() % lines.size).toInt()
		return lines[index]
	}
}

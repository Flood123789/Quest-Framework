package quest_framework.flood.dialogue

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import net.minecraft.server.MinecraftServer
import net.minecraft.world.level.storage.LevelResource
import quest_framework.flood.QuestFramework
import quest_framework.flood.config.ModConfig
import quest_framework.flood.npc.QuestNpcDefinition
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.UUID

/** Loads, trims, and persists per-player NPC conversation continuity. */
object NpcMemoryService {
	private val gson: Gson = GsonBuilder()
		.setPrettyPrinting()
		.disableHtmlEscaping()
		.create()

	@Synchronized
	fun promptContext(server: MinecraftServer, npc: QuestNpcDefinition, currentQuestContext: String): String {
		if (!shouldRemember(npc)) {
			return "Private NPC memory is disabled for this NPC."
		}

		val memory = load(server, npc)
		if (memory.lastQuestContext != currentQuestContext) {
			return "No private short-term memory for the current quest state."
		}
		if (memory.recentTurns.isEmpty()) {
			return "No private short-term memory yet."
		}

		return memory.recentTurns
			.takeLast(ModConfig.current.runtime.npcShortTermMemoryTurns)
			.joinToString(" | ") { turn ->
				"${turn.playerName}: ${turn.playerMessage} / ${npc.displayName}: ${turn.npcReply}"
			}
			.take(2500)
	}

	@Synchronized
	fun remember(
		server: MinecraftServer,
		npc: QuestNpcDefinition,
		playerId: UUID,
		playerName: String,
		playerMessage: String,
		npcReply: String,
		questContext: String,
	) {
		if (!shouldRemember(npc)) {
			return
		}

		val limit = ModConfig.current.runtime.npcShortTermMemoryTurns
		if (limit <= 0) {
			return
		}

		val memory = load(server, npc)
		memory.questId = npc.questId
		memory.npcId = npc.npcId
		memory.displayName = npc.displayName
		memory.lastQuestContext = questContext
		memory.recentTurns.add(
			NpcMemoryTurn().apply {
				timestampEpochMillis = Instant.now().toEpochMilli()
				this.playerId = playerId.toString()
				this.playerName = playerName
				this.playerMessage = playerMessage
				this.npcReply = npcReply
			},
		)
		save(server, npc, memory.normalize(limit))
	}

	private fun shouldRemember(npc: QuestNpcDefinition): Boolean =
		ModConfig.current.runtime.enableNpcMemory && npc.role.equals("main", ignoreCase = true)

	private fun load(server: MinecraftServer, npc: QuestNpcDefinition): NpcShortTermMemory {
		val path = path(server, npc)
		if (Files.notExists(path)) {
			return NpcShortTermMemory().apply {
				questId = npc.questId
				npcId = npc.npcId
				displayName = npc.displayName
			}
		}

		return try {
			Files.newBufferedReader(path, StandardCharsets.UTF_8).use { reader ->
				(gson.fromJson(reader, NpcShortTermMemory::class.java) ?: NpcShortTermMemory()).normalize(
					ModConfig.current.runtime.npcShortTermMemoryTurns,
				)
			}
		} catch (exception: Exception) {
			QuestFramework.LOGGER.warn("Failed to load NPC memory at $path", exception)
			NpcShortTermMemory().apply {
				questId = npc.questId
				npcId = npc.npcId
				displayName = npc.displayName
			}
		}
	}

	private fun save(server: MinecraftServer, npc: QuestNpcDefinition, memory: NpcShortTermMemory) {
		val path = path(server, npc)
		Files.createDirectories(path.parent)
		Files.newBufferedWriter(path, StandardCharsets.UTF_8).use { writer ->
			gson.toJson(memory, writer)
			writer.write(System.lineSeparator())
		}
	}

	private fun path(server: MinecraftServer, npc: QuestNpcDefinition): Path =
		server.getWorldPath(LevelResource.ROOT)
			.resolve("quest-framework")
			.resolve("npc-memory")
			.resolve(npc.questId)
			.resolve("${npc.npcId}.json")
}

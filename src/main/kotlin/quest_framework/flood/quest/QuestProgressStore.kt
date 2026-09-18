package quest_framework.flood.quest

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import net.minecraft.server.MinecraftServer
import net.minecraft.world.level.storage.LevelResource
import quest_framework.flood.QuestFramework
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

/** Disk-backed, per-player quest progress cache scoped to the active world. */
object QuestProgressStore {
	private val gson: Gson = GsonBuilder()
		.setPrettyPrinting()
		.disableHtmlEscaping()
		.create()

	private val cache = mutableMapOf<UUID, PlayerQuestProgress>()

	fun get(server: MinecraftServer, playerId: UUID): PlayerQuestProgress {
		return cache.getOrPut(playerId) { load(server, playerId) }
	}

	fun save(server: MinecraftServer, progress: PlayerQuestProgress) {
		val playerId = UUID.fromString(progress.playerId)
		val path = path(server, playerId)
		Files.createDirectories(path.parent)
		Files.newBufferedWriter(path, StandardCharsets.UTF_8).use { writer ->
			gson.toJson(progress.normalize(), writer)
			writer.write(System.lineSeparator())
		}
		cache[playerId] = progress
	}

	fun reset(server: MinecraftServer, playerId: UUID, questId: String) {
		val progress = get(server, playerId)
		progress.quests.remove(QuestDefinition.sanitizeId(questId, "quest"))
		save(server, progress)
	}

	private fun load(server: MinecraftServer, playerId: UUID): PlayerQuestProgress {
		val path = path(server, playerId)
		if (Files.notExists(path)) {
			return PlayerQuestProgress().apply { this.playerId = playerId.toString() }
		}

		return try {
			Files.newBufferedReader(path, StandardCharsets.UTF_8).use { reader ->
				(gson.fromJson(reader, PlayerQuestProgress::class.java) ?: PlayerQuestProgress()).apply {
					this.playerId = playerId.toString()
				}.normalize()
			}
		} catch (exception: Exception) {
			QuestFramework.LOGGER.warn("Failed to load quest progress at $path", exception)
			PlayerQuestProgress().apply { this.playerId = playerId.toString() }
		}
	}

	private fun path(server: MinecraftServer, playerId: UUID): Path =
		server.getWorldPath(LevelResource.ROOT)
			.resolve("quest-framework")
			.resolve("player-progress")
			.resolve("$playerId.json")
}

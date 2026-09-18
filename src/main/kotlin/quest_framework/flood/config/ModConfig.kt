package quest_framework.flood.config

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import net.fabricmc.loader.api.FabricLoader
import org.slf4j.Logger
import quest_framework.flood.QuestFramework
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

/**
 * Owns the live configuration and all paths rooted below
 * `config/quest-framework`.
 *
 * Callers should use these path helpers rather than duplicating directory
 * layout assumptions. [current] is replaced as one normalized unit on reload or
 * update so services never intentionally observe a half-applied edit.
 */
object ModConfig {
	private val gson: Gson = GsonBuilder()
		.setPrettyPrinting()
		.disableHtmlEscaping()
		.create()

	private lateinit var logger: Logger

	val configDirectory: Path = FabricLoader.getInstance().configDir.resolve(QuestFramework.MOD_ID)
	val configPath: Path = configDirectory.resolve("quest-framework.json")

	var current: QuestFrameworkConfig = QuestFrameworkConfig()
		private set

	fun initialize(logger: Logger) {
		this.logger = logger
		current = loadOrCreate()
		logger.info("Loaded Quest Framework config from $configPath")
	}

	fun reload(): QuestFrameworkConfig {
		current = loadOrCreate()
		return current
	}

	fun update(mutator: (QuestFrameworkConfig) -> Unit): QuestFrameworkConfig {
		// Reload first so an administrator's manual disk edits are not overwritten
		// by a command that changes one unrelated setting.
		val next = loadOrCreate()
		mutator(next)
		current = next.normalize()
		write(current)
		createContentDirectories(current)
		return current
	}

	fun summary(): String {
		val config = current
		val provider = Provider.fromId(config.ai.provider)
		val model = config.ai.selectedModel()
		val questProvider = config.ai.questGeneration.selectedProvider(config.ai.provider)
		val questModel = config.ai.questGeneration.selectedModel(model)
		val keyState = when (provider) {
			Provider.OPEN_ROUTER -> if (config.ai.openRouter.hasApiKey()) "configured" else "missing"
			Provider.LOCAL -> if (config.ai.local.resolvedApiKey().isNotBlank()) "configured" else "not required or missing"
			Provider.DISABLED -> "not used"
		}
		val questKeyState = when (Provider.fromId(questProvider)) {
			Provider.OPEN_ROUTER -> if (config.ai.openRouter.hasApiKey()) "configured" else "missing"
			Provider.LOCAL -> if (config.ai.local.resolvedApiKey().isNotBlank()) "configured" else "not required or missing"
			Provider.DISABLED -> "not used"
		}

		return "provider=${provider.id}, model=$model, apiKey=$keyState, questGen=$questProvider/$questModel, questKey=$questKeyState, aiDialogue=${config.runtime.enableAiDialogue}"
	}

	fun questDirectory(questId: String): Path {
		val safeQuestId = questId.trim()
			.lowercase()
			.replace(Regex("[^a-z0-9_.-]"), "_")
			.ifBlank { "unnamed_quest" }

		return configDirectory.resolve(current.storage.questsDirectory).resolve(safeQuestId)
	}

	fun questDefinitionPath(questId: String): Path {
		val storage = current.storage
		val safeQuestId = questId.trim()
			.lowercase()
			.replace(Regex("[^a-z0-9_.-]"), "_")
			.ifBlank { "unnamed_quest" }

		return if (storage.usePerQuestFolders) {
			questDirectory(safeQuestId).resolve(storage.questDefinitionFileName)
		} else {
			configDirectory.resolve(storage.questsDirectory).resolve("$safeQuestId.json")
		}
	}

	private fun loadOrCreate(): QuestFrameworkConfig {
		Files.createDirectories(configDirectory)

		if (Files.notExists(configPath)) {
			val defaultConfig = QuestFrameworkConfig().normalize()
			write(defaultConfig)
			createContentDirectories(defaultConfig)
			return defaultConfig
		}

		return try {
			Files.newBufferedReader(configPath, StandardCharsets.UTF_8).use { reader ->
				(gson.fromJson(reader, QuestFrameworkConfig::class.java) ?: QuestFrameworkConfig()).normalize()
			}.also {
				write(it)
				createContentDirectories(it)
			}
		} catch (exception: Exception) {
			throw IOException("Failed to load Quest Framework config at $configPath", exception)
		}
	}

	private fun write(config: QuestFrameworkConfig) {
		Files.createDirectories(configDirectory)
		Files.newBufferedWriter(configPath, StandardCharsets.UTF_8).use { writer ->
			gson.toJson(config, writer)
			writer.write(System.lineSeparator())
		}
	}

	private fun createContentDirectories(config: QuestFrameworkConfig) {
		Files.createDirectories(configDirectory.resolve(config.storage.questsDirectory))
		Files.createDirectories(configDirectory.resolve(config.storage.placesDirectory))
		Files.createDirectories(configDirectory.resolve(config.storage.archetypesDirectory))
		Files.createDirectories(configDirectory.resolve(config.storage.generatedDirectory))
		Files.createDirectories(configDirectory.resolve(config.storage.draftsDirectory))
		Files.createDirectories(configDirectory.resolve(config.storage.texturesDirectory))
	}
}

package quest_framework.flood.quest

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import quest_framework.flood.QuestFramework
import quest_framework.flood.config.ModConfig
import quest_framework.flood.item.QuestItemDefinition
import quest_framework.flood.npc.QuestNpcRegistry
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

/**
 * Authoritative in-memory index and JSON persistence boundary for quest
 * definitions. Stored documents are normalized on both read and write.
 */
object QuestRegistry {
	private val gson: Gson = GsonBuilder()
		.setPrettyPrinting()
		.disableHtmlEscaping()
		.create()

	private val quests: MutableMap<String, QuestDefinition> = linkedMapOf()

	fun initialize() {
		createSampleQuestIfMissing()
		reload()
	}

	fun reload() {
		quests.clear()
		val root = ModConfig.configDirectory.resolve(ModConfig.current.storage.questsDirectory)
		Files.createDirectories(root)
		// The current storage layout is one folder per quest. Files outside that
		// shape are intentionally ignored rather than treated as quest documents.
		Files.list(root).use { questDirs ->
			questDirs
				.filter { Files.isDirectory(it) }
				.map { it.resolve(ModConfig.current.storage.questDefinitionFileName) }
				.filter { Files.isRegularFile(it) }
				.forEach(::loadQuest)
		}
	}

	fun all(): List<QuestDefinition> =
		quests.values.sortedBy { it.id }

	fun find(id: String): QuestDefinition? =
		quests[QuestDefinition.sanitizeId(id, "quest")]

	fun delete(questId: String): Boolean {
		val id = QuestDefinition.sanitizeId(questId, "")
		if (id.isBlank()) {
			return false
		}
		val existed = quests.remove(id) != null
		val path = ModConfig.questDefinitionPath(id)
		val deletedFile = runCatching { Files.deleteIfExists(path) }.getOrDefault(false)
		if (ModConfig.current.storage.usePerQuestFolders) {
			runCatching {
				val directory = path.parent
				if (Files.isDirectory(directory)) {
					Files.list(directory).use { entries ->
						if (!entries.findAny().isPresent) {
							Files.delete(directory)
						}
					}
				}
			}
		}
		return existed || deletedFile
	}

	fun save(quest: QuestDefinition): QuestDefinition {
		val normalized = quest.normalize()
		val path = ModConfig.questDefinitionPath(normalized.id)
		Files.createDirectories(path.parent)
		Files.newBufferedWriter(path, StandardCharsets.UTF_8).use { writer ->
			gson.toJson(normalized, writer)
			writer.write(System.lineSeparator())
		}
		quests[normalized.id] = normalized
		return normalized
	}

	private fun loadQuest(path: Path) {
		try {
			Files.newBufferedReader(path, StandardCharsets.UTF_8).use { reader ->
				val quest = (gson.fromJson(reader, QuestDefinition::class.java) ?: QuestDefinition()).normalize()
				quests[quest.id] = quest
			}
		} catch (exception: Exception) {
			QuestFramework.LOGGER.warn("Failed to load quest definition at $path", exception)
		}
	}

	private fun createSampleQuestIfMissing() {
		val path = ModConfig.questDefinitionPath("bank_heist_test")
		if (Files.exists(path)) {
			return
		}

		val quest = QuestDefinition().apply {
			id = "bank_heist_test"
			title = "Bank Heist Test"
			description = "A tiny vertical slice quest for testing NPC dialogue, places, anchors, and dummy quest items."
			startStage = "talk_to_mara"
			completionMessage = "Mara nods. The vault job is done."
			items = mutableListOf(
				QuestItemDefinition().apply {
					id = "vault_key"
					baseDummyItem = "dummy_key"
					displayName = "Vault Key"
					lore = mutableListOf("A temporary quest key for the town bank vault.")
					behavior = "unlock_anchor"
					targetPlace = "bank"
					targetAnchor = "vault"
				},
				QuestItemDefinition().apply {
					id = "gold_bars"
					baseItem = "minecraft:gold_ingot"
					displayName = "Bank Gold Bar"
					lore = mutableListOf("Stamped with the town bank seal.")
					cleanup = "strip_tags_on_complete"
				},
			)
			stages = mutableListOf(
				QuestStage().apply {
					id = "talk_to_mara"
					summary = "Talk to Mara to begin the job."
					objectives = mutableListOf(
						QuestObjective().apply {
							id = "talk_to_mara"
							type = "talk_to_npc"
							npc = "mara"
							description = "Talk to Mara."
						},
					)
					nextStage = "visit_bank"
				},
				QuestStage().apply {
					id = "visit_bank"
					summary = "Find the bank front door."
					objectives = mutableListOf(
						QuestObjective().apply {
							id = "visit_bank_front_door"
							type = "visit_anchor"
							place = "bank"
							anchor = "front_door"
							description = "Visit the bank front door."
						},
					)
					nextStage = "return_for_key"
				},
				QuestStage().apply {
					id = "return_for_key"
					summary = "Return to Mara for the vault key."
					objectives = mutableListOf(
						QuestObjective().apply {
							id = "return_to_mara_for_key"
							type = "return_to_npc"
							npc = "mara"
							description = "Return to Mara."
						},
					)
					rewards = mutableListOf(
						QuestReward().apply {
							type = "give_item"
							item = "vault_key"
						},
					)
					nextStage = "unlock_vault"
				},
				QuestStage().apply {
					id = "unlock_vault"
					summary = "Use the vault key at the vault door."
					objectives = mutableListOf(
						QuestObjective().apply {
							id = "use_vault_key"
							type = "use_item"
							item = "vault_key"
							place = "bank"
							anchor = "vault"
							description = "Use the Vault Key at the vault."
						},
					)
					nextStage = "loot_gold"
				},
				QuestStage().apply {
					id = "loot_gold"
					summary = "Take the bank gold from the vault."
					objectives = mutableListOf(
						QuestObjective().apply {
							id = "steal_bank_gold"
							type = "obtain_item"
							item = "gold_bars"
							count = 10
							description = "Take at least 10 bank gold bars from the vault."
						},
					)
					interactions = mutableListOf(
						QuestInteractionAction().apply {
							id = "vault_door_opens"
							type = "open_door"
							npc = "mara"
							place = "bank"
							anchor = "vault"
							delayTicks = 10
							state = "open"
						},
					)
					nextStage = "finish_with_mara"
				},
				QuestStage().apply {
					id = "finish_with_mara"
					summary = "Return to Mara to finish the quest."
					objectives = mutableListOf(
						QuestObjective().apply {
							id = "finish_with_mara"
							type = "return_to_npc"
							npc = "mara"
							description = "Return to Mara."
						},
					)
					rewards = mutableListOf(
						QuestReward().apply {
							type = "take_percent_item"
							item = "gold_bars"
							percent = 40.0
							message = "Mara's cut"
						},
					)
				},
			)
		}

		save(quest)
		QuestNpcRegistry.ensureQuestNpcDefinition(
			questId = "bank_heist_test",
			npcId = "mara",
			displayName = "Mara Voss",
			personality = "Sharp, cautious, impatient, but protective of the player.",
			description = "Mara is a careful fixer planning a quiet bank job. She is protective, impatient, and allergic to sloppy work.",
		)
	}
}

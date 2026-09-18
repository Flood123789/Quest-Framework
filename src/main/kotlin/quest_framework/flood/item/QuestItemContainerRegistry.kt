package quest_framework.flood.item

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import net.minecraft.core.BlockPos
import net.minecraft.server.MinecraftServer
import net.minecraft.world.Container
import net.minecraft.world.level.storage.LevelResource
import quest_framework.flood.QuestFramework
import quest_framework.flood.quest.QuestDefinition
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

/** JSON root for all tracked quest-loot containers. */
class QuestItemContainerStore {
	var schemaVersion: Int = 1
	var containers: MutableList<QuestItemContainerReference> = mutableListOf()

	fun normalize(): QuestItemContainerStore {
		if (schemaVersion < 1) {
			schemaVersion = 1
		}
		containers = containers
			.map { it.normalize() }
			.filter { it.questId.isNotBlank() && it.dimension.isNotBlank() }
			.distinctBy { "${it.questId}:${it.dimension}:${it.x},${it.y},${it.z}" }
			.toMutableList()
		return this
	}
}

/** Persistent position and refill recipe for one tracked world container. */
class QuestItemContainerReference {
	var questId: String = ""
	var itemId: String = ""
	var count: Int = 0
	var dimension: String = ""
	var x: Int = 0
	var y: Int = 0
	var z: Int = 0

	fun normalize(): QuestItemContainerReference {
		questId = QuestDefinition.sanitizeId(questId, "")
		itemId = QuestDefinition.sanitizeId(itemId, "")
		count = count.coerceAtLeast(0)
		dimension = dimension.trim()
		return this
	}

	fun pos(): BlockPos = BlockPos(x, y, z)
}

/**
 * Persists chests/containers that should receive quest items and refills them
 * when a quest is started or reset.
 */
object QuestItemContainerRegistry {
	private val gson: Gson = GsonBuilder()
		.setPrettyPrinting()
		.disableHtmlEscaping()
		.create()

	@Synchronized
	fun all(server: MinecraftServer): List<QuestItemContainerReference> =
		load(server).containers.map { it.normalize() }

	@Synchronized
	fun track(server: MinecraftServer, questId: String, itemId: String, count: Int, dimension: String, pos: BlockPos) {
		val normalizedQuest = QuestDefinition.sanitizeId(questId, "quest")
		val normalizedItem = QuestDefinition.sanitizeId(itemId, "item")
		val store = load(server)
		store.containers.removeIf {
			it.questId == normalizedQuest &&
				it.dimension == dimension &&
				it.x == pos.x &&
				it.y == pos.y &&
				it.z == pos.z
		}
		store.containers.add(
			QuestItemContainerReference().apply {
				this.questId = normalizedQuest
				this.itemId = normalizedItem
				this.count = count
				this.dimension = dimension
				this.x = pos.x
				this.y = pos.y
				this.z = pos.z
			},
		)
		save(server, store.normalize())
	}

	@Synchronized
	fun refillTrackedContainers(server: MinecraftServer, questId: String): Int {
		val normalizedQuest = QuestDefinition.sanitizeId(questId, "quest")
		val quest = quest_framework.flood.quest.QuestRegistry.find(normalizedQuest) ?: return 0
		val store = load(server)
		var inserted = 0
		store.containers
			.filter { it.questId == normalizedQuest && it.itemId.isNotBlank() && it.count > 0 }
			.forEach { reference ->
				val level = server.allLevels.firstOrNull {
					it.dimension().location().toString() == reference.dimension
				} ?: return@forEach
				if (!level.isLoaded(reference.pos())) {
					return@forEach
				}
				val container = level.getBlockEntity(reference.pos()) as? Container ?: return@forEach
				QuestItemService.removeAllQuestItems(container, normalizedQuest)
				val item = quest.item(reference.itemId) ?: return@forEach
				inserted += QuestItemService.insertQuestItem(container, normalizedQuest, item, reference.count)
			}
		return inserted
	}

	@Synchronized
	fun cleanupTrackedContainers(server: MinecraftServer, questId: String): Int {
		val normalizedQuest = QuestDefinition.sanitizeId(questId, "quest")
		val store = load(server)
		var cleaned = 0
		store.containers.forEach { reference ->
			if (reference.questId != normalizedQuest) {
				return@forEach
			}

			val level = server.allLevels.firstOrNull {
				it.dimension().location().toString() == reference.dimension
			}
			if (level == null || !level.isLoaded(reference.pos())) {
				return@forEach
			}

			val container = level.getBlockEntity(reference.pos()) as? Container
			if (container == null) {
				return@forEach
			}

			cleaned += QuestItemService.removeAllQuestItems(container, normalizedQuest)
		}

		save(server, store.normalize())
		return cleaned
	}

	private fun load(server: MinecraftServer): QuestItemContainerStore {
		val path = path(server)
		if (Files.notExists(path)) {
			return QuestItemContainerStore()
		}

		return try {
			Files.newBufferedReader(path, StandardCharsets.UTF_8).use { reader ->
				(gson.fromJson(reader, QuestItemContainerStore::class.java) ?: QuestItemContainerStore()).normalize()
			}
		} catch (exception: Exception) {
			QuestFramework.LOGGER.warn("Failed to load quest item containers at $path", exception)
			QuestItemContainerStore()
		}
	}

	private fun save(server: MinecraftServer, store: QuestItemContainerStore) {
		val path = path(server)
		Files.createDirectories(path.parent)
		Files.newBufferedWriter(path, StandardCharsets.UTF_8).use { writer ->
			gson.toJson(store.normalize(), writer)
			writer.write(System.lineSeparator())
		}
	}

	private fun path(server: MinecraftServer): Path =
		server.getWorldPath(LevelResource.ROOT)
			.resolve("quest-framework")
			.resolve("quest-item-containers.json")
}

package quest_framework.flood.place

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerPlayer
import quest_framework.flood.QuestFramework
import quest_framework.flood.config.ModConfig
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

/** Resolved anchor including its owning dimension. */
data class PlaceAnchorPosition(
	val dimension: String,
	val x: Int,
	val y: Int,
	val z: Int,
)

/** Loads, saves, and answers spatial queries for authored places and anchors. */
object PlaceRegistry {
	private val gson: Gson = GsonBuilder()
		.setPrettyPrinting()
		.disableHtmlEscaping()
		.create()

	private val places: MutableMap<String, PlaceDefinition> = linkedMapOf()

	fun initialize() {
		reload()
	}

	fun reload() {
		places.clear()
		val root = rootPath()
		Files.createDirectories(root)
		Files.list(root).use { paths ->
			paths
				.filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".json") }
				.forEach(::load)
		}
	}

	fun all(): List<PlaceDefinition> =
		places.values.sortedBy { it.id }

	fun find(id: String): PlaceDefinition? =
		places[PlaceDefinition.sanitizeId(id, "place")]

	fun save(place: PlaceDefinition): PlaceDefinition {
		val normalized = place.normalize()
		Files.createDirectories(rootPath())
		Files.newBufferedWriter(pathFor(normalized.id), StandardCharsets.UTF_8).use { writer ->
			gson.toJson(normalized, writer)
			writer.write(System.lineSeparator())
		}
		places[normalized.id] = normalized
		return normalized
	}

	fun addAnchor(placeId: String, anchorId: String, pos: BlockPos): PlaceDefinition? {
		val place = find(placeId) ?: return null
		place.anchors[PlaceDefinition.sanitizeId(anchorId, "anchor")] = PlaceAnchor().apply {
			x = pos.x
			y = pos.y
			z = pos.z
		}
		return save(place)
	}

	fun contains(player: ServerPlayer, placeId: String): Boolean {
		return contains(player.level().dimension().location().toString(), player.blockPosition(), placeId)
	}

	fun contains(dimension: String, pos: BlockPos, placeId: String): Boolean {
		val place = find(placeId) ?: return false
		if (place.dimension != dimension) {
			return false
		}

		val bounds = place.bounds.normalize()
		return pos.x in bounds.min[0]..bounds.max[0] &&
			pos.y in bounds.min[1]..bounds.max[1] &&
			pos.z in bounds.min[2]..bounds.max[2]
	}

	/**
	 * Like [contains], but expands the horizontal edge slightly for forgiving combat/objective checks.
	 * The authored place remains the destination for movement; this is deliberately only a scoring grace.
	 */
	fun containsWithMargin(dimension: String, pos: BlockPos, placeId: String, horizontalMargin: Int): Boolean {
		val place = find(placeId) ?: return false
		if (place.dimension != dimension) return false
		val bounds = place.bounds.normalize()
		val margin = horizontalMargin.coerceIn(0, 16)
		return pos.x in (bounds.min[0] - margin)..(bounds.max[0] + margin) &&
			pos.y in (bounds.min[1] - 3)..(bounds.max[1] + 3) &&
			pos.z in (bounds.min[2] - margin)..(bounds.max[2] + margin)
	}

	fun nearAnchor(player: ServerPlayer, placeId: String, anchorId: String, radiusBlocks: Double = 3.0): Boolean {
		return nearAnchor(
			player.level().dimension().location().toString(),
			player.x,
			player.y,
			player.z,
			placeId,
			anchorId,
			radiusBlocks,
		)
	}

	fun nearAnchor(
		dimension: String,
		x: Double,
		y: Double,
		z: Double,
		placeId: String,
		anchorId: String,
		radiusBlocks: Double = 3.0,
	): Boolean {
		val place = find(placeId) ?: return false
		if (place.dimension != dimension) {
			return false
		}

		val anchor = place.anchors[PlaceDefinition.sanitizeId(anchorId, "anchor")] ?: return false
		val dx = x - (anchor.x + 0.5)
		val dy = y - anchor.y
		val dz = z - (anchor.z + 0.5)
		return dx * dx + dy * dy + dz * dz <= radiusBlocks * radiusBlocks
	}

	fun anchorPosition(placeId: String, anchorId: String): PlaceAnchorPosition? {
		val place = find(placeId) ?: return null
		val anchor = place.anchors[PlaceDefinition.sanitizeId(anchorId, "anchor")] ?: return null
		return PlaceAnchorPosition(place.dimension, anchor.x, anchor.y, anchor.z)
	}

	private fun load(path: Path) {
		try {
			Files.newBufferedReader(path, StandardCharsets.UTF_8).use { reader ->
				val place = (gson.fromJson(reader, PlaceDefinition::class.java) ?: PlaceDefinition()).normalize()
				places[place.id] = place
			}
		} catch (exception: Exception) {
			QuestFramework.LOGGER.warn("Failed to load place definition at $path", exception)
		}
	}

	private fun rootPath(): Path =
		ModConfig.configDirectory.resolve(ModConfig.current.storage.placesDirectory)

	private fun pathFor(id: String): Path =
		rootPath().resolve("${PlaceDefinition.sanitizeId(id, "place")}.json")
}

package quest_framework.flood.place

/** Named world region containing reusable, semantically named anchor points. */
class PlaceDefinition {
	var schemaVersion: Int = 1
	var id: String = ""
	var type: String = "place"
	var displayName: String = ""
	var dimension: String = "minecraft:overworld"
	var bounds: PlaceBounds = PlaceBounds()
	var aliases: MutableList<String> = mutableListOf()
	var tags: MutableList<String> = mutableListOf()
	var anchors: MutableMap<String, PlaceAnchor> = linkedMapOf()

	fun normalize(): PlaceDefinition {
		id = sanitizeId(id, "place")
		type = sanitizeId(type, "place")
		displayName = displayName.ifBlank { id }.trim()
		dimension = dimension.ifBlank { "minecraft:overworld" }.trim()
		bounds = bounds.normalize()
		aliases = aliases.map { sanitizeId(it, "") }.filter { it.isNotBlank() }.distinct().toMutableList()
		tags = tags.map { sanitizeId(it, "") }.filter { it.isNotBlank() }.distinct().toMutableList()
		anchors = anchors
			.mapKeys { sanitizeId(it.key, "anchor") }
			.mapValues { it.value.normalize() }
			.toMutableMap()
		return this
	}

	companion object {
		fun sanitizeId(value: String, fallback: String): String {
			val sanitized = value.trim()
				.lowercase()
				.replace(Regex("[^a-z0-9_.-]"), "_")
				.trim('_')
			return sanitized.ifBlank { fallback }
		}
	}
}

/** Inclusive axis-aligned block bounds; normalization orders both corners. */
class PlaceBounds {
	var min: MutableList<Int> = mutableListOf(0, 0, 0)
	var max: MutableList<Int> = mutableListOf(0, 0, 0)

	fun normalize(): PlaceBounds {
		min = normalizeVector(min)
		max = normalizeVector(max)
		val minX = minOf(min[0], max[0])
		val minY = minOf(min[1], max[1])
		val minZ = minOf(min[2], max[2])
		val maxX = maxOf(min[0], max[0])
		val maxY = maxOf(min[1], max[1])
		val maxZ = maxOf(min[2], max[2])
		min = mutableListOf(minX, minY, minZ)
		max = mutableListOf(maxX, maxY, maxZ)
		return this
	}

	private fun normalizeVector(value: MutableList<Int>): MutableList<Int> {
		val fixed = value.take(3).toMutableList()
		while (fixed.size < 3) {
			fixed.add(0)
		}
		return fixed
	}
}

/** Exact block position within (or associated with) a [PlaceDefinition]. */
class PlaceAnchor {
	var x: Int = 0
	var y: Int = 0
	var z: Int = 0

	fun normalize(): PlaceAnchor = this
}

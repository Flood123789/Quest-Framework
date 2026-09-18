package quest_framework.flood.admin

/** Determines which kind of world selection the admin wand records. */
enum class WandMode(
	val id: String,
	val label: String,
	val description: String,
) {
	SELECT("select", "Select", "General point, region, and entity selection."),
	NPC("npc", "NPC", "Target or place quest NPCs."),
	PLACE("place", "Place", "Select named points and regions."),
	BUILDING("building", "Building", "Select building bounds and anchors."),
	WAYPOINT("waypoint", "Waypoint", "Mark NPC movement targets."),
	ITEM("item", "Item", "Prepare quest item targets."),
	STAGE("stage", "Stage", "Prepare quest stage triggers."),
	TEST("test", "Test", "Inspect what the wand is pointing at.");

	fun next(): WandMode {
		val values = entries
		return values[(ordinal + 1) % values.size]
	}

	companion object {
		fun byId(id: String?): WandMode? {
			val normalized = id.orEmpty().trim().lowercase()
			return entries.firstOrNull { it.id == normalized }
		}
	}
}

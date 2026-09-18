package quest_framework.flood.npc

import kotlin.random.Random

/** Known public player names used by the NPC editor's random-skin option. */
object PersonSkinNames {
	private val names = listOf(
		"Alex", "Steve", "Notch", "jeb_", "Dinnerbone", "Technoblade",
		"Grian", "MumboJumbo", "GoodTimeWithScar", "CaptainSparklez",
		"DanTDM", "Dream", "TommyInnit", "Philza", "Purpled", "Tubbo",
	)

	fun random(): String = names[Random.nextInt(names.size)]

	fun normalize(value: String): String =
		value.trim().take(16).takeIf { it.matches(Regex("[A-Za-z0-9_]+")) }.orEmpty()
}

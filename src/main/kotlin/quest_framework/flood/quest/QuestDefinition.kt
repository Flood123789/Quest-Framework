package quest_framework.flood.quest

import quest_framework.flood.item.QuestItemDefinition
import quest_framework.flood.npc.QuestNpcDefinition

/**
 * Complete authored quest document stored by [QuestRegistry].
 *
 * These models deliberately use mutable properties and no-argument
 * constructors: Gson, the editor, and network snapshots all operate on the
 * same shape. Call [normalize] whenever data crosses one of those boundaries.
 */
class QuestDefinition {
	var schemaVersion: Int = 1
	var id: String = ""
	var title: String = ""
	var description: String = ""
	var startStage: String = ""
	var completionMessage: String = "Quest complete."
	var npcs: MutableList<QuestNpcDefinition> = mutableListOf()
	var items: MutableList<QuestItemDefinition> = mutableListOf()
	var stages: MutableList<QuestStage> = mutableListOf()

	fun normalize(): QuestDefinition {
		// Normalization makes individual values safe and predictable. Referential
		// integrity between stages/items/NPCs/places belongs to QuestValidator.
		id = sanitizeId(id, "quest")
		title = title.ifBlank { id }.trim()
		description = description.trim()
		stages = stages.map { it.normalize() }.filter { it.id.isNotBlank() }.toMutableList()
		startStage = sanitizeId(startStage.ifBlank { stages.firstOrNull()?.id.orEmpty() }, stages.firstOrNull()?.id ?: "")
		completionMessage = completionMessage.ifBlank { "Quest complete." }.trim()
		npcs = npcs.map { it.normalize() }.toMutableList()
		items = items.map { it.normalize() }.toMutableList()
		return this
	}

	fun stage(id: String): QuestStage? =
		stages.firstOrNull { it.id == sanitizeId(id, "") }

	fun item(id: String): QuestItemDefinition? =
		items.firstOrNull { it.id == sanitizeId(id, "") }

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

/** One state in a quest's directed stage graph. A blank [nextStage] ends it. */
class QuestStage {
	var id: String = ""
	var summary: String = ""
	var objectives: MutableList<QuestObjective> = mutableListOf()
	var spawns: MutableList<QuestMobSpawn> = mutableListOf()
	var interactions: MutableList<QuestInteractionAction> = mutableListOf()
	var rewards: MutableList<QuestReward> = mutableListOf()
	var nextStage: String = ""
	var completionMessage: String = ""

	fun normalize(): QuestStage {
		id = QuestDefinition.sanitizeId(id, "stage")
		summary = summary.trim()
		objectives = objectives.map { it.normalize() }.filter { it.id.isNotBlank() }.toMutableList()
		spawns = spawns.map { it.normalize() }.filter { it.id.isNotBlank() }.toMutableList()
		interactions = interactions.map { it.normalize() }.filter { it.id.isNotBlank() }.toMutableList()
		rewards = rewards.map { it.normalize() }.toMutableList()
		nextStage = QuestDefinition.sanitizeId(nextStage, "")
		completionMessage = completionMessage.trim()
		return this
	}
}

/** A condition watched by [QuestEngine] while its containing stage is active. */
class QuestObjective {
	var id: String = ""
	var type: String = ""
	var description: String = ""
	var npc: String = ""
	var place: String = ""
	var anchor: String = ""
	var item: String = ""
	var mob: String = ""
	var entityType: String = ""
	/** Vanilla registry id used by item/block objectives (for example minecraft:iron_ingot). */
	var target: String = ""
	var count: Int = 1
	var radius: Double = 6.0
	/** Duration for timed/survival objectives. */
	var durationSeconds: Int = 60

	fun normalize(): QuestObjective {
		id = QuestDefinition.sanitizeId(id, "objective")
		type = QuestDefinition.sanitizeId(type, "")
		description = description.trim()
		npc = QuestDefinition.sanitizeId(npc, "")
		place = QuestDefinition.sanitizeId(place, "")
		anchor = QuestDefinition.sanitizeId(anchor, "")
		item = QuestDefinition.sanitizeId(item, "")
		mob = QuestDefinition.sanitizeId(mob, "")
		entityType = entityType.trim().lowercase()
		target = target.trim().lowercase()
		count = count.coerceIn(1, 999)
		radius = radius.coerceIn(1.0, 64.0)
		durationSeconds = durationSeconds.coerceIn(1, 86_400)
		return this
	}

	fun requiredProgress(): Int = if (type == "survive" || type == "wait") durationSeconds else count
}

/** Delayed NPC or world action scheduled when a stage is entered. */
class QuestInteractionAction {
	var id: String = ""
	var type: String = ""
	var npc: String = ""
	var place: String = ""
	var anchor: String = ""
	var item: String = ""
	var count: Int = 1
	var slot: Int = -1
	var delayTicks: Int = 0
	var state: String = ""

	fun normalize(): QuestInteractionAction {
		id = QuestDefinition.sanitizeId(id, "interaction")
		type = QuestDefinition.sanitizeId(type, "")
		npc = QuestDefinition.sanitizeId(npc, "")
		place = QuestDefinition.sanitizeId(place, "")
		anchor = QuestDefinition.sanitizeId(anchor, "")
		item = item.trim().lowercase()
		count = count.coerceIn(1, 64)
		slot = slot.coerceIn(-1, 255)
		delayTicks = delayTicks.coerceIn(0, 20 * 60 * 10)
		state = state.trim().lowercase()
		return this
	}
}

/** Mob group spawned for a stage, including its quest-specific loot table. */
class QuestMobSpawn {
	var id: String = ""
	var entityType: String = "minecraft:skeleton"
	var displayName: String = ""
	var count: Int = 1
	var place: String = ""
	var anchor: String = ""
	var radius: Double = 2.0
	var drops: MutableList<QuestMobDrop> = mutableListOf()

	fun normalize(): QuestMobSpawn {
		id = QuestDefinition.sanitizeId(id, "mob")
		entityType = entityType.ifBlank { "minecraft:skeleton" }.trim().lowercase()
		displayName = displayName.trim()
		count = count.coerceIn(1, 64)
		place = QuestDefinition.sanitizeId(place, "")
		anchor = QuestDefinition.sanitizeId(anchor, "")
		radius = radius.coerceIn(0.0, 32.0)
		drops = drops.map { it.normalize() }.filter { it.item.isNotBlank() }.toMutableList()
		return this
	}
}

/** Chance and quantity for one authored quest-item drop. */
class QuestMobDrop {
	var item: String = ""
	var count: Int = 1
	var chance: Double = 1.0

	fun normalize(): QuestMobDrop {
		item = QuestDefinition.sanitizeId(item, "")
		count = count.coerceIn(1, 64)
		chance = chance.coerceIn(0.0, 1.0)
		return this
	}
}

/** Effect granted when all objectives in a stage have completed. */
class QuestReward {
	var type: String = ""
	var item: String = ""
	var count: Int = 1
	var percent: Double = 0.0
	var message: String = ""

	fun normalize(): QuestReward {
		type = QuestDefinition.sanitizeId(type, "")
		item = QuestDefinition.sanitizeId(item, "")
		count = count.coerceIn(1, 64)
		percent = percent.coerceIn(0.0, 100.0)
		message = message.trim()
		return this
	}
}

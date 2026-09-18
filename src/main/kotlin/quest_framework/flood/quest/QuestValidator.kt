package quest_framework.flood.quest

import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.Items
import quest_framework.flood.npc.QuestNpcRegistry
import quest_framework.flood.place.PlaceRegistry

/** Severity shown in authoring tools; only errors make a report invalid. */
enum class QuestValidationSeverity {
	ERROR,
	WARNING,
}

/** One validation finding and the model path an author should inspect. */
data class QuestValidationIssue(
	val severity: QuestValidationSeverity,
	val path: String,
	val message: String,
)

/** Aggregated cross-reference and value validation for one quest. */
data class QuestValidationReport(
	val questId: String,
	val issues: List<QuestValidationIssue>,
) {
	val errors: Int = issues.count { it.severity == QuestValidationSeverity.ERROR }
	val warnings: Int = issues.count { it.severity == QuestValidationSeverity.WARNING }
	val isValid: Boolean = errors == 0

	fun summary(): String =
		if (issues.isEmpty()) {
			"$questId passed validation."
		} else {
			"$questId validation: $errors error(s), $warnings warning(s)."
		}
}

/**
 * Performs semantic checks that individual `normalize()` methods cannot, such
 * as duplicate IDs, missing stage links, and references to unknown content.
 */
object QuestValidator {
	private val objectiveTypes = setOf(
		"talk_to_npc",
		"return_to_npc",
		"use_item",
		"kill_mob",
		"kill_mobs",
		"enter_place",
		"visit_anchor",
		"obtain_item",
		"npc_follow_player",
		"escort_npc",
		"follow_npc",
		"deliver_item",
		"deliver_items",
		"collect_item",
		"craft_item",
		"mine_block",
		"break_block",
		"place_block",
		"place_block_at_anchor",
		"use_vanilla_item",
		"interact_entity",
		"breed_animals",
		"catch_fish",
		"trade_with_villager",
		"reach_level",
		"gain_experience",
		"survive",
		"wait",
	)
	private val rewardTypes = setOf(
		"give_item",
		"take_item",
		"remove_item",
		"take_percent_item",
		"take_percentage_item",
	)
	private val interactionTypes = setOf(
		"swing",
		"swing_hand",
		"fake_interact",
		"open_door",
		"close_door",
		"toggle_door",
		"pull_lever",
		"toggle_lever",
		"lever_on",
		"lever_off",
		"press_button",
		"button_press",
		"insert_item",
		"put_item",
		"container_insert",
		"furnace_input",
		"furnace_fuel",
	)
	private val itemBehaviors = setOf(
		"",
		"advance_stage_on_use",
		"complete_objective_on_use",
		"unlock_anchor",
	)
	private val cleanupModes = setOf(
		"remove_on_complete",
		"strip_tags_on_complete",
		"strip_quest_tags",
		"keep_as_reward",
		"keep",
		"keep_with_tags",
	)
	private val dummyItems = setOf(
		"dummy_item",
		"dummy_key",
		"dummy_tool",
		"dummy_weapon",
		"dummy_food",
		"dummy_drink",
		"dummy_block_item",
		"dummy_torch",
		"dummy_stairs",
		"dummy_wall",
		"dummy_fence",
		"dummy_door",
		"dummy_slab",
		"dummy_carpet",
		"dummy_helmet",
		"dummy_chestplate",
		"dummy_leggings",
		"dummy_boots",
	)

	fun validate(quest: QuestDefinition): QuestValidationReport {
		val issues = mutableListOf<QuestValidationIssue>()
		val stageIds = quest.stages.map { it.id }.toSet()
		val itemIds = quest.items.map { it.id }.toSet()

		if (quest.stages.isEmpty()) {
			issues.error("stages", "Quest has no stages.")
		}
		if (quest.startStage.isBlank()) {
			issues.error("startStage", "Quest has no start stage.")
		} else if (quest.startStage !in stageIds) {
			issues.error("startStage", "Start stage '${quest.startStage}' does not exist.")
		}

		issues.duplicates("items", quest.items.map { it.id }, "item id")
		issues.duplicates("stages", quest.stages.map { it.id }, "stage id")

		quest.items.forEach { item ->
			val path = "items.${item.id}"
			if (item.baseItem.isNotBlank() && !knownItem(item.baseItem)) {
				issues.error("$path.baseItem", "Unknown Minecraft item '${item.baseItem}'.")
			}
			if (item.baseDummyItem !in dummyItems) {
				issues.warning("$path.baseDummyItem", "Unknown dummy item '${item.baseDummyItem}' falls back to dummy_item.")
			}
			if (item.behavior !in itemBehaviors) {
				issues.warning("$path.behavior", "Unknown item behavior '${item.behavior}' will do nothing on use.")
			}
			if (item.cleanup !in cleanupModes) {
				issues.warning("$path.cleanup", "Unknown cleanup mode '${item.cleanup}' removes the item on completion.")
			}
			if (item.effect.isNotBlank()) {
				val effectId = ResourceLocation.tryParse(item.effect)
				if (effectId == null || BuiltInRegistries.MOB_EFFECT.getOptional(effectId).isEmpty) {
					issues.error("$path.effect", "Unknown status effect '${item.effect}'.")
				}
			}
			validatePlaceAnchor(issues, item.targetPlace, item.targetAnchor, "$path.target", anchorRequired = item.targetPlace.isNotBlank())
		}

		quest.stages.forEach { stage ->
			validateStage(issues, quest, stage, stageIds, itemIds)
		}

		return QuestValidationReport(quest.id, issues)
	}

	private fun validateStage(
		issues: MutableList<QuestValidationIssue>,
		quest: QuestDefinition,
		stage: QuestStage,
		stageIds: Set<String>,
		itemIds: Set<String>,
	) {
		val stagePath = "stages.${stage.id}"
		if (stage.objectives.isEmpty()) {
			issues.warning("$stagePath.objectives", "Stage has no objectives and will complete immediately.")
		}
		issues.duplicates("$stagePath.objectives", stage.objectives.map { it.id }, "objective id")
		issues.duplicates("$stagePath.spawns", stage.spawns.map { it.id }, "mob spawn id")
		issues.duplicates("$stagePath.interactions", stage.interactions.map { it.id }, "interaction id")

		if (stage.nextStage.isNotBlank() && stage.nextStage !in stageIds) {
			issues.error("$stagePath.nextStage", "Next stage '${stage.nextStage}' does not exist.")
		}

		stage.objectives.forEach { objective ->
			val path = "$stagePath.objectives.${objective.id}"
			if (objective.type !in objectiveTypes) {
				issues.error("$path.type", "Unsupported objective type '${objective.type}'.")
			}
			validateNpc(issues, quest.id, objective.npc, "$path.npc")
			validateQuestItem(issues, itemIds, objective.item, "$path.item")
			validatePlaceAnchor(issues, objective.place, objective.anchor, "$path.location", anchorRequired = objective.anchor.isNotBlank())
			if (objective.entityType.isNotBlank() && !knownEntityType(objective.entityType)) {
				issues.error("$path.entityType", "Unknown entity type '${objective.entityType}'.")
			}
			when (objective.type) {
				"talk_to_npc", "return_to_npc", "npc_follow_player", "escort_npc", "follow_npc" -> if (objective.npc.isBlank()) {
					issues.error("$path.npc", "Objective requires an NPC.")
				}
				"use_item", "obtain_item" -> if (objective.item.isBlank()) {
					issues.error("$path.item", "Objective requires a quest item.")
				}
				"kill_mob", "kill_mobs" -> if (objective.mob.isBlank() && objective.entityType.isBlank()) {
					issues.error("$path.mob", "Kill objective requires a stage mob spawn or entity type.")
				}
				"enter_place" -> if (objective.place.isBlank()) {
					issues.error("$path.location", "Enter-place objective requires a place.")
				}
				"visit_anchor", "place_block_at_anchor" -> if (objective.place.isBlank() || objective.anchor.isBlank()) {
					issues.error("$path.location", "Objective requires both a place and anchor.")
				}
				"collect_item", "craft_item", "place_block", "use_vanilla_item" -> if (!knownItem(objective.target)) {
					issues.error("$path.target", "Objective requires a valid vanilla item target.")
				}
				"mine_block", "break_block", "place_block_at_anchor" -> if (!knownBlock(objective.target)) {
					issues.error("$path.target", "Objective requires a valid vanilla block target.")
				}
				"deliver_item", "deliver_items" -> if (objective.item.isBlank() && !knownItem(objective.target)) {
					issues.error("$path.item", "Delivery requires a quest item or valid vanilla item target.")
				}
				"interact_entity" -> if (objective.entityType.isBlank()) {
					issues.error("$path.entityType", "Entity interaction requires an entity type.")
				}
			}
			if (objective.mob.isNotBlank() && stage.spawns.none { it.id == objective.mob }) {
				issues.error("$path.mob", "Mob '${objective.mob}' is not spawned by this stage.")
			}
		}

		stage.spawns.forEach { spawn ->
			val path = "$stagePath.spawns.${spawn.id}"
			if (!knownEntityType(spawn.entityType)) {
				issues.error("$path.entityType", "Unknown entity type '${spawn.entityType}'.")
			}
			validatePlaceAnchor(issues, spawn.place, spawn.anchor, "$path.location", anchorRequired = true)
			spawn.drops.forEachIndexed { index, drop ->
				validateQuestItem(issues, itemIds, drop.item, "$path.drops[$index].item")
			}
		}

		stage.interactions.forEach { action ->
			val path = "$stagePath.interactions.${action.id}"
			if (action.type !in interactionTypes) {
				issues.error("$path.type", "Unsupported interaction type '${action.type}'.")
			}
			validateNpc(issues, quest.id, action.npc, "$path.npc")
			validatePlaceAnchor(issues, action.place, action.anchor, "$path.location", anchorRequired = action.type != "swing" && action.type != "swing_hand" && action.type != "fake_interact")
			if (action.item.isNotBlank() && action.item !in itemIds && !knownItem(action.item)) {
				issues.error("$path.item", "Unknown quest or Minecraft item '${action.item}'.")
			}
		}

		stage.rewards.forEachIndexed { index, reward ->
			val path = "$stagePath.rewards[$index]"
			if (reward.type !in rewardTypes) {
				issues.error("$path.type", "Unsupported reward type '${reward.type}'.")
			}
			validateQuestItem(issues, itemIds, reward.item, "$path.item")
			if ((reward.type == "take_percent_item" || reward.type == "take_percentage_item") && reward.percent <= 0.0) {
				issues.warning("$path.percent", "Percentage reward has a percent of 0.")
			}
		}
	}

	private fun validateNpc(
		issues: MutableList<QuestValidationIssue>,
		questId: String,
		npcId: String,
		path: String,
	) {
		if (npcId.isBlank()) {
			return
		}
		if (QuestNpcRegistry.find(questId, npcId) == null) {
			issues.error(path, "Unknown NPC '$npcId'.")
		}
	}

	private fun validateQuestItem(
		issues: MutableList<QuestValidationIssue>,
		itemIds: Set<String>,
		itemId: String,
		path: String,
	) {
		if (itemId.isNotBlank() && itemId !in itemIds) {
			issues.error(path, "Unknown quest item '$itemId'.")
		}
	}

	private fun validatePlaceAnchor(
		issues: MutableList<QuestValidationIssue>,
		placeId: String,
		anchorId: String,
		path: String,
		anchorRequired: Boolean,
	) {
		if (placeId.isBlank()) {
			if (anchorRequired) {
				issues.error(path, "Missing place.")
			}
			return
		}

		val place = PlaceRegistry.find(placeId)
		if (place == null) {
			issues.error(path, "Unknown place '$placeId'.")
			return
		}
		if (anchorRequired && anchorId.isBlank()) {
			issues.error(path, "Missing anchor for place '$placeId'.")
			return
		}
		if (anchorId.isNotBlank() && anchorId !in place.anchors) {
			issues.error(path, "Unknown anchor '$placeId.$anchorId'.")
		}
	}

	private fun knownEntityType(id: String): Boolean {
		val location = ResourceLocation.tryParse(id) ?: return false
		return BuiltInRegistries.ENTITY_TYPE.getOptional(location).isPresent
	}

	private fun knownItem(id: String): Boolean {
		val location = ResourceLocation.tryParse(id) ?: return false
		return BuiltInRegistries.ITEM.getOptional(location).orElse(Items.AIR) != Items.AIR
	}

	private fun knownBlock(id: String): Boolean {
		val location = ResourceLocation.tryParse(id) ?: return false
		return BuiltInRegistries.BLOCK.getOptional(location).isPresent
	}

	private fun MutableList<QuestValidationIssue>.error(path: String, message: String) {
		add(QuestValidationIssue(QuestValidationSeverity.ERROR, path, message))
	}

	private fun MutableList<QuestValidationIssue>.warning(path: String, message: String) {
		add(QuestValidationIssue(QuestValidationSeverity.WARNING, path, message))
	}

	private fun MutableList<QuestValidationIssue>.duplicates(path: String, values: List<String>, label: String) {
		values
			.groupingBy { it }
			.eachCount()
			.filterValues { it > 1 }
			.keys
			.forEach { duplicate ->
				error(path, "Duplicate $label '$duplicate'.")
			}
	}
}

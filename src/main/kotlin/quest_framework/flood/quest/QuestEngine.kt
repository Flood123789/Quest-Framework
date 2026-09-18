package quest_framework.flood.quest

import net.fabricmc.fabric.api.entity.event.v1.ServerEntityCombatEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.fabricmc.fabric.api.event.player.UseBlockCallback
import net.fabricmc.fabric.api.event.player.UseEntityCallback
import net.minecraft.ChatFormatting
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.stats.Stats
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.Mob
import net.minecraft.world.item.Item
import net.minecraft.world.level.block.Block
import quest_framework.flood.item.QuestItemContainerRegistry
import quest_framework.flood.item.DummyConsumableQuestItem
import quest_framework.flood.item.QuestItemService
import quest_framework.flood.npc.BackgroundNpcService
import quest_framework.flood.npc.QuestNpcFollowService
import quest_framework.flood.npc.QuestNpcMovementService
import quest_framework.flood.npc.QuestNpcRegistry
import quest_framework.flood.place.PlaceRegistry
import java.util.UUID
import kotlin.math.ceil

/**
 * Server-authoritative quest state machine.
 *
 * Fabric events are translated into objective progress here. This object owns
 * stage advancement and completion; NPC dialogue, items, mobs, and UI services
 * may report events or read summaries, but they do not advance state directly.
 */
object QuestEngine {
	fun register() {
		// Location/inventory/proximity objectives do not have a direct Minecraft
		// event, so they are evaluated once per second rather than every tick.
		ServerTickEvents.END_SERVER_TICK.register { server ->
			if (server.tickCount % 20 == 0) {
				server.playerList.players.forEach(::tickPlayer)
				QuestMobService.tick(server)
			}
		}
		ServerEntityCombatEvents.AFTER_KILLED_OTHER_ENTITY.register { _, entity, killedEntity ->
			val player = entity as? ServerPlayer
			val mob = killedEntity as? Mob
			if (player != null && mob != null) {
				onMobKilled(player, mob)
			}
		}
		UseBlockCallback.EVENT.register { player, world, hand, _ ->
			if (world.isClientSide || player !is ServerPlayer) {
				return@register InteractionResult.PASS
			}
			val stack = player.getItemInHand(hand)
			if (!QuestItemService.isQuestItem(stack)) {
				return@register InteractionResult.PASS
			}
			// Food and drink must be allowed to begin their normal hold-to-consume use,
			// even while the crosshair is pointing at a block.
			if (stack.item is DummyConsumableQuestItem) {
				return@register InteractionResult.PASS
			}
			QuestItemService.handleUse(player, stack)
			InteractionResult.CONSUME
		}
		UseEntityCallback.EVENT.register { player, world, hand, entity, _ ->
			if (!world.isClientSide && player is ServerPlayer) {
				onEntityInteracted(player, entity)
			}
			InteractionResult.PASS
		}
	}

	fun start(player: ServerPlayer, questId: String, allowInvalid: Boolean = false): Boolean {
		val quest = QuestRegistry.find(questId) ?: return false
		val validation = QuestValidator.validate(quest)
		if (!allowInvalid && !validation.isValid) {
			player.sendSystemMessage(
				Component.literal("This quest is currently unavailable because its setup is incomplete.")
					.withStyle(ChatFormatting.RED),
			)
			validation.issues
				.filter { it.severity == QuestValidationSeverity.ERROR }
				.take(3)
				.forEach { issue ->
					player.sendSystemMessage(Component.literal("- ${issue.message}").withStyle(ChatFormatting.GRAY))
				}
			return false
		}
		QuestNpcRegistry.returnQuestNpcsToStart(player.server, quest.id)
		QuestItemContainerRegistry.refillTrackedContainers(player.server, quest.id)
		val playerProgress = QuestProgressStore.get(player.server, player.uuid)
		// Starting is a clean run: world actors and containers are reset before the
		// new player progress record enters its first stage.
		val progress = QuestProgress().apply {
			this.questId = quest.id
			this.active = true
			this.completed = false
			this.currentStage = quest.startStage
		}
		playerProgress.quests[quest.id] = progress
		QuestProgressStore.save(player.server, playerProgress)
		QuestNotificationService.questStarted(player, quest, progress)
		BackgroundNpcService.onQuestStart(player.server, quest.id)
		onStageEntered(player, quest, progress)
		tickPlayer(player)
		return true
	}

	fun reset(server: MinecraftServer, playerId: UUID, questId: String) {
		QuestNpcInteractionService.stop(playerId, questId)
		QuestMobService.despawnQuestMobs(server, questId, playerId)
		QuestProgressStore.reset(server, playerId, questId)
		QuestNpcRegistry.returnQuestNpcsToStart(server, questId)
		QuestItemContainerRegistry.refillTrackedContainers(server, questId)
	}

	fun onNpcTalk(player: ServerPlayer, questId: String, npcId: String) {
		val quest = QuestRegistry.find(questId) ?: return
		val progress = activeProgress(player, quest.id) ?: return
		val stage = quest.stage(progress.currentStage) ?: return
		stage.objectives
			.filter { it.type == "talk_to_npc" || it.type == "return_to_npc" }
			.filter { it.npc.isBlank() || it.npc == npcId }
			.forEach { completeObjective(player, quest, progress, it.id) }
		stage.objectives
			.filter { it.type == "deliver_item" || it.type == "deliver_items" }
			.filter { it.npc.isBlank() || it.npc == npcId }
			.filter { it.id !in progress.completedObjectives }
			.forEach { objective ->
				val delivered = when {
					objective.item.isNotBlank() && QuestItemService.countQuestItem(player, quest.id, objective.item) >= objective.count -> {
						QuestItemService.removeQuestItem(player, quest.id, objective.item, objective.count)
					}
					objective.target.isNotBlank() && countVanillaItem(player, objective.target) >= objective.count ->
						removeVanillaItem(player, objective.target, objective.count)
					else -> 0
				}
				if (delivered >= objective.count) {
					progress.objectiveProgress[objective.id] = delivered
					completeObjective(player, quest, progress, objective.id)
				} else {
					player.sendSystemMessage(Component.literal("You do not have the required delivery yet.").withStyle(ChatFormatting.GRAY))
				}
			}
	}

	private fun onEntityInteracted(player: ServerPlayer, entity: Entity) {
		val entityType = BuiltInRegistries.ENTITY_TYPE.getKey(entity.type).toString()
		forEachActiveObjective(player) { quest, progress, objective ->
			if (objective.type == "interact_entity" &&
				(objective.entityType.isBlank() || objective.entityType == entityType) &&
				matchesObjectiveLocation(entity, objective)
			) {
				incrementObjective(player, quest, progress, objective)
			}
		}
	}

	fun onItemUsed(player: ServerPlayer, questId: String, itemId: String): Boolean {
		val quest = QuestRegistry.find(questId) ?: return false
		val progress = activeProgress(player, quest.id) ?: return false
		val stage = quest.stage(progress.currentStage) ?: return false
		val objectives = stage.objectives
			.filter { it.type == "use_item" }
			.filter { it.item.isBlank() || it.item == itemId }

		if (objectives.isEmpty()) {
			return false
		}

		var completedAny = false
		objectives.forEach { objective ->
			val placeOk = objective.place.isBlank() || objective.anchor.isBlank() ||
				PlaceRegistry.nearAnchor(player, objective.place, objective.anchor, objective.radius.takeIf { it > 0.0 } ?: 6.0)
			if (placeOk) {
				completeObjective(player, quest, progress, objective.id)
				completedAny = true
			}
		}

		if (!completedAny) {
			player.sendSystemMessage(Component.literal("You are not close enough to the required quest location.").withStyle(ChatFormatting.GRAY))
		}
		return true
	}

	fun onMobKilled(player: ServerPlayer, killed: Mob) {
		val playerProgress = QuestProgressStore.get(player.server, player.uuid)
		val activeQuestIds = playerProgress.quests.values
			.filter { it.active && !it.completed }
			.map { it.questId }
		val killedEntityType = BuiltInRegistries.ENTITY_TYPE.getKey(killed.type).toString()
		var changed = false

		activeQuestIds.forEach { questId ->
			val quest = QuestRegistry.find(questId) ?: return@forEach
			val progress = playerProgress.quests[quest.id] ?: return@forEach
			val stage = quest.stage(progress.currentStage) ?: return@forEach

			QuestMobService.dropQuestMobLoot(player, killed, quest, stage)

			stage.objectives
				.filter { it.type == "kill_mob" || it.type == "kill_mobs" }
				.filter { it.id !in progress.completedObjectives }
				.filter { matchesKilledMob(player, killed, killedEntityType, quest, it) }
				.forEach { objective ->
					val next = ((progress.objectiveProgress[objective.id] ?: 0) + 1).coerceAtMost(objective.count)
					progress.objectiveProgress[objective.id] = next
					QuestNotificationService.objectiveProgress(player, objective, next, objective.count)
					changed = true
					if (next >= objective.count) {
						completeObjective(player, quest, progress, objective.id)
					}
				}
		}

		if (changed) {
			QuestProgressStore.save(player.server, playerProgress)
		}
	}

	fun statusSummary(player: ServerPlayer): String {
		val progress = QuestProgressStore.get(player.server, player.uuid)
		val active = progress.quests.values.filter { it.active && !it.completed }
		if (active.isEmpty()) {
			return "No active quests."
		}

		return active.joinToString("\n") { questProgress ->
			val quest = QuestRegistry.find(questProgress.questId)
			val stage = quest?.stage(questProgress.currentStage)
			val objectiveText = stage?.objectives
				?.joinToString(", ") { objective ->
					val done = if (objective.id in questProgress.completedObjectives) "done" else "todo"
					val counted = if (objective.count > 1) {
						" ${questProgress.objectiveProgress[objective.id] ?: 0}/${objective.count}"
					} else {
						""
					}
					"${objective.id}=$done$counted"
				}
				.orEmpty()
			"${quest?.title ?: questProgress.questId}: stage=${questProgress.currentStage}; $objectiveText"
		}
	}

	fun debugSummary(questId: String): String {
		val quest = QuestRegistry.find(questId) ?: return "Unknown quest."
		val stages = quest.stages.joinToString("; ") { stage ->
			"${stage.id} -> ${stage.nextStage.ifBlank { "complete" }} [${stage.objectives.joinToString(", ") { "${it.id}:${it.type}" }}]"
		}
		val items = quest.items.joinToString(", ") { "${it.id}:${it.behavior}" }.ifBlank { "none" }
		return "${quest.id}: ${quest.title}; items=$items; stages=$stages"
	}

	fun dialogueContext(player: ServerPlayer, questId: String, npcId: String = ""): String {
		val quest = QuestRegistry.find(questId) ?: return ""
		val savedProgress = QuestProgressStore.get(player.server, player.uuid).quests[quest.id]
			?: return "The player has not started this quest."
		if (savedProgress.completed) {
			return """
				Quest title: ${quest.title}
				Quest state: completed.
				Completion message: ${quest.completionMessage}
				The player has already completed this quest. Do not assign old objectives again.
			""".trimIndent().replace('\n', ' ')
		}
		val progress = savedProgress.takeIf { it.active } ?: return "The player has not started this quest."
		val stage = quest.stage(progress.currentStage) ?: return "The quest stage is missing."
		val objectives = stage.objectives.joinToString("; ") { objective ->
			val done = if (objective.id in progress.completedObjectives) "complete" else "incomplete"
			val counted = if (objective.count > 1) {
				", progress ${progress.objectiveProgress[objective.id] ?: 0} of ${objective.count}"
			} else {
				""
			}
			"${objective.description.ifBlank { "Continue the task." }} ($done$counted)"
		}
		val incompleteObjectives = stage.objectives
			.filter { it.id !in progress.completedObjectives }
			.joinToString("; ") { objective -> objective.description.ifBlank { "Continue the task." } }
			.ifBlank { "none" }
		val completedObjectives = progress.completedObjectives
			.mapNotNull { completed -> stage.objectives.firstOrNull { it.id == completed }?.description }
			.joinToString("; ")
			.ifBlank { "none" }
		val npcObjective = if (npcId.isBlank()) {
			"Unknown current NPC."
		} else {
			val normalizedNpc = QuestDefinition.sanitizeId(npcId, "")
			val relevant = stage.objectives.filter { it.npc.isNotBlank() && it.npc == normalizedNpc }
			if (relevant.isEmpty()) {
				"This NPC is not the explicit target of the current objective, but can still give in-character guidance."
			} else {
				"This NPC is directly involved in: ${relevant.joinToString("; ") { it.description.ifBlank { it.id } }}."
			}
		}
		val nextStage = quest.stage(stage.nextStage)
		val nextPreview = if (nextStage == null) {
			"This is the final stage if all current objectives are complete."
		} else {
			val nextObjectives = nextStage.objectives.joinToString("; ") { it.description.ifBlank { "Continue the task." } }
			"Possible next topic after this: ${nextStage.summary.ifBlank { "The job continues." }}. Possible next tasks: $nextObjectives."
		}
		return """
			Quest title: ${quest.title}
			Quest description: ${quest.description.ifBlank { "No description provided." }}
			Current story beat: ${stage.summary.ifBlank { "The job continues." }}
			All current objectives: $objectives
			Incomplete objectives to guide the player toward: $incompleteObjectives
			Completed tasks in this story beat: $completedObjectives
			Current NPC involvement: $npcObjective
			$nextPreview
		""".trimIndent().replace('\n', ' ')
	}

	fun dialogueStateKey(player: ServerPlayer, questId: String): String {
		val quest = QuestRegistry.find(questId) ?: return "unknown"
		val savedProgress = QuestProgressStore.get(player.server, player.uuid).quests[quest.id] ?: return "not_started"
		if (savedProgress.completed) {
			return "completed"
		}
		return savedProgress.takeIf { it.active }?.currentStage?.ifBlank { "not_started" } ?: "not_started"
	}

	fun activeQuestForNpc(player: ServerPlayer, npcId: String): String? {
		val normalizedNpc = QuestDefinition.sanitizeId(npcId, "")
		val progress = QuestProgressStore.get(player.server, player.uuid)
		return progress.quests.values
			.filter { it.active && !it.completed }
			.mapNotNull { questProgress ->
				val quest = QuestRegistry.find(questProgress.questId) ?: return@mapNotNull null
				val stage = quest.stage(questProgress.currentStage)
				if (stage?.objectives?.any { it.npc == normalizedNpc } == true) {
					quest.id
				} else {
					null
				}
			}
			.firstOrNull()
	}

	private fun tickPlayer(player: ServerPlayer) {
		val playerProgress = QuestProgressStore.get(player.server, player.uuid)
		val activeQuestIds = playerProgress.quests.values
			.filter { it.active && !it.completed }
			.map { it.questId }

		activeQuestIds.forEach { questId ->
			val quest = QuestRegistry.find(questId) ?: return@forEach
			val progress = playerProgress.quests[quest.id] ?: return@forEach
			val stage = quest.stage(progress.currentStage) ?: return@forEach
			stage.objectives.forEach { objective ->
				if (objective.id in progress.completedObjectives) {
					return@forEach
				}
				when (objective.type) {
					"enter_place" -> if (PlaceRegistry.contains(player, objective.place)) {
						completeObjective(player, quest, progress, objective.id)
					}
					"visit_anchor" -> if (PlaceRegistry.nearAnchor(player, objective.place, objective.anchor, objective.radius.takeIf { it > 0.0 } ?: 6.0)) {
						completeObjective(player, quest, progress, objective.id)
					}
					"obtain_item" -> if (QuestItemService.countQuestItem(player, quest.id, objective.item) >= objective.count) {
						completeObjective(player, quest, progress, objective.id)
					}
					"collect_item" -> updateInventoryObjective(player, quest, progress, objective)
					"craft_item", "mine_block", "break_block", "place_block", "use_vanilla_item",
					"breed_animals", "catch_fish", "trade_with_villager" ->
						updateStatisticObjective(player, quest, progress, objective)
					"reach_level" -> updateAbsoluteProgress(player, quest, progress, objective, player.experienceLevel)
					"gain_experience" -> updateBaselineProgress(player, quest, progress, objective, player.totalExperience)
					"survive", "wait" -> updateTimedObjective(player, quest, progress, objective)
					"place_block_at_anchor" -> if (blockAtAnchorMatches(player, objective)) {
						completeObjective(player, quest, progress, objective.id)
					}
					"npc_follow_player", "escort_npc" -> if (
						PlaceRegistry.nearAnchor(player, objective.place, objective.anchor, objective.radius) &&
						QuestNpcRegistry.isNpcNearPlayer(player.server, quest.id, objective.npc, player, objective.radius)
					) {
						completeObjective(player, quest, progress, objective.id)
					}
					"follow_npc" -> if (
						PlaceRegistry.nearAnchor(player, objective.place, objective.anchor, objective.radius) &&
						QuestNpcRegistry.isNpcNearAnchor(player.server, quest.id, objective.npc, objective.place, objective.anchor, objective.radius)
					) {
						completeObjective(player, quest, progress, objective.id)
					}
				}
			}
		}
	}

	private fun activeProgress(player: ServerPlayer, questId: String): QuestProgress? {
		val progress = QuestProgressStore.get(player.server, player.uuid)
		return progress.quests[questId]?.takeIf { it.active && !it.completed }
	}

	private fun completeObjective(player: ServerPlayer, quest: QuestDefinition, progress: QuestProgress, objectiveId: String) {
		// A set makes completion idempotent; multiple events in the same tick cannot
		// grant the same stage rewards twice.
		if (objectiveId in progress.completedObjectives) {
			return
		}

		progress.completedObjectives.add(objectiveId)
		QuestNotificationService.objectiveComplete(player, objectiveId)
		evaluateStage(player, quest, progress)
		QuestProgressStore.save(player.server, QuestProgressStore.get(player.server, player.uuid))
	}

	private fun evaluateStage(player: ServerPlayer, quest: QuestDefinition, progress: QuestProgress) {
		// Stage transition is centralized here so every objective source follows the
		// same save → reward → cleanup → enter-next-stage ordering.
		val stage = quest.stage(progress.currentStage) ?: return
		if (!stage.objectives.all { it.id in progress.completedObjectives }) {
			return
		}

		grantStageRewards(player, quest, progress, stage)

		if (stage.nextStage.isNotBlank()) {
			progress.currentStage = stage.nextStage
			QuestNpcFollowService.stop(player.uuid, quest.id)
			QuestNpcInteractionService.stop(player.uuid, quest.id)
			QuestProgressStore.save(player.server, QuestProgressStore.get(player.server, player.uuid))
			QuestNotificationService.questUpdated(
				player,
				quest,
				progress,
				stage.completionMessage.ifBlank { "Quest updated." },
			)
			onStageEntered(player, quest, progress)
			tickPlayer(player)
		} else {
			progress.active = false
			progress.completed = true
			BackgroundNpcService.onQuestComplete(player.server, quest.id)
			QuestNpcFollowService.stop(player.uuid, quest.id)
			QuestNpcInteractionService.stop(player.uuid, quest.id)
			QuestMobService.despawnQuestMobs(player.server, quest.id, player.uuid)
			QuestNpcRegistry.despawnQuestNpcsOnComplete(player.server, quest.id)
			QuestItemService.cleanupQuestItems(player, quest.id)
			QuestItemContainerRegistry.cleanupTrackedContainers(player.server, quest.id)
			QuestProgressStore.save(player.server, QuestProgressStore.get(player.server, player.uuid))
			QuestNotificationService.questCompleted(player, quest)
		}
	}

	private fun grantStageRewards(player: ServerPlayer, quest: QuestDefinition, progress: QuestProgress, stage: QuestStage) {
		if (stage.id in progress.rewardedStages) {
			return
		}

		stage.rewards.forEach { reward ->
			val item = quest.item(reward.item)
			when (reward.type) {
				"give_item" -> {
					if (item == null) {
						return@forEach
					}
					val stack = QuestItemService.createStack(quest.id, item, reward.count)
					if (!player.inventory.add(stack)) {
						player.drop(stack, false)
					}
					QuestNotificationService.itemReceived(player, item.displayName)
				}
				"take_item", "remove_item" -> {
					if (item == null) {
						return@forEach
					}
					val removed = QuestItemService.removeQuestItem(player, quest.id, item.id, reward.count)
					if (removed > 0) {
						QuestNotificationService.itemTaken(player, item.displayName, removed, reward.message)
					}
				}
				"take_percent_item", "take_percentage_item" -> {
					if (item == null) {
						return@forEach
					}
					val total = QuestItemService.countQuestItem(player, quest.id, item.id)
					val toRemove = ceil(total * (reward.percent / 100.0)).toInt().coerceIn(0, total)
					val removed = QuestItemService.removeQuestItem(player, quest.id, item.id, toRemove)
					if (removed > 0) {
						QuestNotificationService.itemTaken(player, item.displayName, removed, reward.message.ifBlank { "${reward.percent.toInt()}% cut" })
					}
				}
			}
		}
		progress.rewardedStages.add(stage.id)
	}

	private fun onStageEntered(player: ServerPlayer, quest: QuestDefinition, progress: QuestProgress) {
		val stage = quest.stage(progress.currentStage) ?: return
		stage.objectives.forEach { objective ->
			statisticValue(player, objective)?.let { progress.objectiveBaselines.putIfAbsent(objective.id, it) }
			if (objective.type == "gain_experience") {
				progress.objectiveBaselines.putIfAbsent(objective.id, player.totalExperience)
			}
		}
		QuestNpcMovementService.onStageEntered(player.server, quest.id, stage.id)
		QuestNpcFollowService.onStageEntered(player, quest, stage)
		QuestNpcInteractionService.onStageEntered(player, quest, stage)
		QuestMobService.onStageEntered(player.server, quest, stage, player.uuid)
		QuestProgressStore.save(player.server, QuestProgressStore.get(player.server, player.uuid))
	}

	private fun forEachActiveObjective(
		player: ServerPlayer,
		action: (QuestDefinition, QuestProgress, QuestObjective) -> Unit,
	) {
		val saved = QuestProgressStore.get(player.server, player.uuid)
		saved.quests.values.filter { it.active && !it.completed }.forEach { progress ->
			val quest = QuestRegistry.find(progress.questId) ?: return@forEach
			val stage = quest.stage(progress.currentStage) ?: return@forEach
			stage.objectives.filter { it.id !in progress.completedObjectives }.forEach { action(quest, progress, it) }
		}
	}

	private fun incrementObjective(player: ServerPlayer, quest: QuestDefinition, progress: QuestProgress, objective: QuestObjective) {
		val next = ((progress.objectiveProgress[objective.id] ?: 0) + 1).coerceAtMost(objective.count)
		progress.objectiveProgress[objective.id] = next
		QuestNotificationService.objectiveProgress(player, objective, next, objective.count)
		if (next >= objective.count) completeObjective(player, quest, progress, objective.id)
	}

	private fun updateInventoryObjective(player: ServerPlayer, quest: QuestDefinition, progress: QuestProgress, objective: QuestObjective) {
		val current = countVanillaItem(player, objective.target).coerceAtMost(objective.count)
		updateAbsoluteProgress(player, quest, progress, objective, current)
	}

	private fun updateStatisticObjective(player: ServerPlayer, quest: QuestDefinition, progress: QuestProgress, objective: QuestObjective) {
		val current = statisticValue(player, objective) ?: return
		updateBaselineProgress(player, quest, progress, objective, current)
	}

	private fun updateBaselineProgress(player: ServerPlayer, quest: QuestDefinition, progress: QuestProgress, objective: QuestObjective, current: Int) {
		val baseline = progress.objectiveBaselines.getOrPut(objective.id) { current }
		updateAbsoluteProgress(player, quest, progress, objective, (current - baseline).coerceAtLeast(0))
	}

	private fun updateAbsoluteProgress(player: ServerPlayer, quest: QuestDefinition, progress: QuestProgress, objective: QuestObjective, current: Int) {
		val next = maxOf(progress.objectiveProgress[objective.id] ?: 0, current.coerceAtMost(objective.count))
		val old = progress.objectiveProgress.put(objective.id, next) ?: 0
		if (next != old) QuestNotificationService.objectiveProgress(player, objective, next, objective.count)
		if (next >= objective.count) completeObjective(player, quest, progress, objective.id)
	}

	private fun updateTimedObjective(player: ServerPlayer, quest: QuestDefinition, progress: QuestProgress, objective: QuestObjective) {
		val locationOk = objective.place.isBlank() || PlaceRegistry.contains(player, objective.place)
		if (!locationOk) return
		val next = ((progress.objectiveProgress[objective.id] ?: 0) + 1).coerceAtMost(objective.durationSeconds)
		progress.objectiveProgress[objective.id] = next
		if (next >= objective.durationSeconds) completeObjective(player, quest, progress, objective.id)
	}

	private fun statisticValue(player: ServerPlayer, objective: QuestObjective): Int? = when (objective.type) {
		"craft_item" -> registryItem(objective.target)?.let { player.stats.getValue(Stats.ITEM_CRAFTED, it) }
		"mine_block", "break_block" -> registryBlock(objective.target)?.let { player.stats.getValue(Stats.BLOCK_MINED, it) }
		"place_block", "use_vanilla_item" -> registryItem(objective.target)?.let { player.stats.getValue(Stats.ITEM_USED, it) }
		"breed_animals" -> player.stats.getValue(Stats.CUSTOM, Stats.ANIMALS_BRED)
		"catch_fish" -> player.stats.getValue(Stats.CUSTOM, Stats.FISH_CAUGHT)
		"trade_with_villager" -> player.stats.getValue(Stats.CUSTOM, Stats.TRADED_WITH_VILLAGER)
		else -> null
	}

	private fun blockAtAnchorMatches(player: ServerPlayer, objective: QuestObjective): Boolean {
		val anchor = PlaceRegistry.anchorPosition(objective.place, objective.anchor) ?: return false
		if (player.level().dimension().location().toString() != anchor.dimension) return false
		val expected = registryBlock(objective.target) ?: return false
		return player.server.getLevel(player.level().dimension())?.getBlockState(net.minecraft.core.BlockPos(anchor.x, anchor.y, anchor.z))?.block == expected
	}

	private fun matchesObjectiveLocation(entity: Entity, objective: QuestObjective): Boolean = when {
		objective.place.isBlank() -> true
		objective.anchor.isNotBlank() -> PlaceRegistry.nearAnchor(entity.level().dimension().location().toString(), entity.x, entity.y, entity.z, objective.place, objective.anchor, objective.radius)
		else -> PlaceRegistry.contains(entity.level().dimension().location().toString(), entity.blockPosition(), objective.place)
	}

	private fun registryItem(id: String): Item? = ResourceLocation.tryParse(id)?.let { BuiltInRegistries.ITEM.getOptional(it).orElse(null) }
	private fun registryBlock(id: String): Block? = ResourceLocation.tryParse(id)?.let { BuiltInRegistries.BLOCK.getOptional(it).orElse(null) }

	private fun countVanillaItem(player: ServerPlayer, id: String): Int {
		val item = registryItem(id) ?: return 0
		return (0 until player.inventory.containerSize).sumOf { slot -> player.inventory.getItem(slot).takeIf { it.`is`(item) }?.count ?: 0 }
	}

	private fun removeVanillaItem(player: ServerPlayer, id: String, requested: Int): Int {
		val item = registryItem(id) ?: return 0
		var remaining = requested
		for (slot in 0 until player.inventory.containerSize) {
			if (remaining <= 0) break
			val stack = player.inventory.getItem(slot)
			if (!stack.`is`(item)) continue
			val removed = minOf(stack.count, remaining)
			stack.shrink(removed)
			remaining -= removed
		}
		player.inventory.setChanged()
		return requested - remaining
	}

	private fun matchesKilledMob(
		player: ServerPlayer,
		killed: Mob,
		killedEntityType: String,
		quest: QuestDefinition,
		objective: QuestObjective,
	): Boolean {
		if (objective.entityType.isNotBlank() && objective.entityType != killedEntityType) {
			return false
		}
		if (objective.mob.isNotBlank()) {
			if (!QuestMobService.isQuestMobForPlayer(killed, quest.id, player.uuid)) {
				return false
			}
			if (QuestMobService.mobId(killed) != objective.mob) {
				return false
			}
		}
		return QuestMobService.matchesObjectiveLocationWithGrace(killed, objective.place, objective.anchor, objective.radius)
	}
}

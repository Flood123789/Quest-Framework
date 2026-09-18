package quest_framework.flood.quest

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.Container
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.Mob
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.ButtonBlock
import net.minecraft.world.level.block.DoorBlock
import net.minecraft.world.level.block.LeverBlock
import net.minecraft.world.level.block.state.BlockState
import quest_framework.flood.QuestFramework
import quest_framework.flood.item.QuestItemService
import quest_framework.flood.npc.QuestNpcRegistry
import quest_framework.flood.place.PlaceRegistry
import java.util.UUID

private data class PendingNpcInteraction(
	val playerId: UUID,
	val questId: String,
	val stageId: String,
	val action: QuestInteractionAction,
	val executeAtTick: Int,
)

/**
 * Schedules authored stage interactions, resolves their NPC/anchor targets,
 * and safely mutates supported blocks or containers on the server thread.
 */
object QuestNpcInteractionService {
	private val pending = mutableListOf<PendingNpcInteraction>()

	fun register() {
		ServerTickEvents.END_SERVER_TICK.register(::tick)
	}

	fun onStageEntered(player: ServerPlayer, quest: QuestDefinition, stage: QuestStage) {
		stage.interactions.forEach { action ->
			pending.add(
				PendingNpcInteraction(
					playerId = player.uuid,
					questId = quest.id,
					stageId = stage.id,
					action = action,
					executeAtTick = player.server.tickCount + action.delayTicks,
				),
			)
		}
	}

	fun stop(playerId: UUID, questId: String) {
		val normalizedQuest = QuestDefinition.sanitizeId(questId, "")
		pending.removeIf { it.playerId == playerId && it.questId == normalizedQuest }
	}

	private fun tick(server: MinecraftServer) {
		val ready = pending.filter { it.executeAtTick <= server.tickCount }
		if (ready.isEmpty()) {
			return
		}

		pending.removeAll(ready.toSet())
		ready.forEach { queued ->
			val player = server.playerList.getPlayer(queued.playerId) ?: return@forEach
			val quest = QuestRegistry.find(queued.questId) ?: return@forEach
			execute(player, quest, queued.action)
		}
	}

	private fun execute(player: ServerPlayer, quest: QuestDefinition, action: QuestInteractionAction) {
		val npc = action.npc.takeIf { it.isNotBlank() }
			?.let { QuestNpcRegistry.find(quest.id, it) }
			?.let { QuestNpcRegistry.findEntity(player.server, it) as? Mob }
		val target = target(player.server, action)

		when (action.type) {
			"swing", "swing_hand", "fake_interact" -> swing(npc)
			"open_door", "close_door", "toggle_door" -> {
				if (target != null) {
					swing(npc)
					setDoor(target.level, target.pos, target.state, action.type, action.state)
				}
			}
			"pull_lever", "toggle_lever", "lever_on", "lever_off" -> {
				if (target != null) {
					swing(npc)
					setLever(target.level, target.pos, target.state, action.type, action.state)
				}
			}
			"press_button", "button_press" -> {
				if (target != null) {
					swing(npc)
					pressButton(target.level, target.pos, target.state)
				}
			}
			"insert_item", "put_item", "container_insert", "furnace_input", "furnace_fuel" -> {
				if (target != null) {
					swing(npc)
					insertItem(target.level, target.pos, quest, action)
				}
			}
			else -> QuestFramework.LOGGER.warn("Unknown quest NPC interaction type: ${action.type}")
		}
	}

	private fun target(server: MinecraftServer, action: QuestInteractionAction): InteractionTarget? {
		val anchor = PlaceRegistry.anchorPosition(action.place, action.anchor) ?: return null
		val level = server.allLevels.firstOrNull { it.dimension().location().toString() == anchor.dimension }
			?: return null
		val pos = BlockPos(anchor.x, anchor.y, anchor.z)
		return InteractionTarget(level, pos, level.getBlockState(pos))
	}

	private fun swing(npc: Mob?) {
		npc?.swing(InteractionHand.MAIN_HAND)
	}

	private fun setDoor(level: ServerLevel, pos: BlockPos, state: BlockState, type: String, requestedState: String) {
		val block = state.block as? DoorBlock ?: return
		val open = when {
			type == "open_door" -> true
			type == "close_door" -> false
			requestedState == "open" || requestedState == "true" || requestedState == "on" -> true
			requestedState == "closed" || requestedState == "close" || requestedState == "false" || requestedState == "off" -> false
			else -> !state.getValue(DoorBlock.OPEN)
		}
		block.setOpen(null, level, state, pos, open)
	}

	private fun setLever(level: ServerLevel, pos: BlockPos, state: BlockState, type: String, requestedState: String) {
		val block = state.block as? LeverBlock ?: return
		when {
			type == "pull_lever" || type == "toggle_lever" -> block.pull(state, level, pos)
			type == "lever_on" -> if (!state.getValue(LeverBlock.POWERED)) block.pull(state, level, pos)
			type == "lever_off" -> if (state.getValue(LeverBlock.POWERED)) block.pull(state, level, pos)
			requestedState == "on" || requestedState == "true" -> if (!state.getValue(LeverBlock.POWERED)) block.pull(state, level, pos)
			requestedState == "off" || requestedState == "false" -> if (state.getValue(LeverBlock.POWERED)) block.pull(state, level, pos)
			else -> block.pull(state, level, pos)
		}
	}

	private fun pressButton(level: ServerLevel, pos: BlockPos, state: BlockState) {
		val block = state.block as? ButtonBlock ?: return
		if (!state.getValue(ButtonBlock.POWERED)) {
			block.press(state, level, pos)
		}
	}

	private fun insertItem(level: ServerLevel, pos: BlockPos, quest: QuestDefinition, action: QuestInteractionAction): Int {
		val container = level.getBlockEntity(pos) as? Container ?: return 0
		val stack = stackForAction(quest, action) ?: return 0
		val slot = slotFor(action)
		val inserted = if (slot >= 0) {
			insertIntoSlot(container, slot, stack)
		} else {
			insertAnywhere(container, stack)
		}
		if (inserted > 0) {
			container.setChanged()
		}
		return inserted
	}

	private fun stackForAction(quest: QuestDefinition, action: QuestInteractionAction): ItemStack? {
		val questItem = quest.item(action.item)
		if (questItem != null) {
			return QuestItemService.createStack(quest.id, questItem, action.count)
		}

		val location = ResourceLocation.tryParse(action.item) ?: return null
		val item = BuiltInRegistries.ITEM.getOptional(location).orElse(Items.AIR)
		if (item == Items.AIR) {
			return null
		}
		return ItemStack(item, action.count)
	}

	private fun slotFor(action: QuestInteractionAction): Int =
		when (action.type) {
			"furnace_input" -> 0
			"furnace_fuel" -> 1
			else -> action.slot
		}

	private fun insertIntoSlot(container: Container, slot: Int, stack: ItemStack): Int {
		if (slot !in 0 until container.containerSize) {
			return 0
		}

		val existing = container.getItem(slot)
		if (existing.isEmpty) {
			container.setItem(slot, stack.copy())
			return stack.count
		}
		if (!ItemStack.isSameItemSameTags(existing, stack) || existing.count >= existing.maxStackSize) {
			return 0
		}

		val moved = minOf(stack.count, existing.maxStackSize - existing.count)
		existing.grow(moved)
		container.setItem(slot, existing)
		return moved
	}

	private fun insertAnywhere(container: Container, stack: ItemStack): Int {
		var inserted = 0
		var remaining = stack.count
		for (slot in 0 until container.containerSize) {
			if (remaining <= 0) {
				break
			}

			val existing = container.getItem(slot)
			if (existing.isEmpty) {
				val copy = stack.copy()
				copy.count = remaining
				container.setItem(slot, copy)
				inserted += remaining
				remaining = 0
			} else if (ItemStack.isSameItemSameTags(existing, stack) && existing.count < existing.maxStackSize) {
				val moved = minOf(remaining, existing.maxStackSize - existing.count)
				existing.grow(moved)
				container.setItem(slot, existing)
				inserted += moved
				remaining -= moved
			}
		}
		return inserted
	}
}

private data class InteractionTarget(
	val level: ServerLevel,
	val pos: BlockPos,
	val state: BlockState,
)

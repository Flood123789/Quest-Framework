package quest_framework.flood.admin

import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.InteractionResultHolder
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.Level
import quest_framework.flood.editor.QuestEditorNetworking

/**
 * Operator-only authoring tool. Block/entity interactions update the
 * server-side [WandSelections] store and mirror block selections into item NBT
 * so the client overlay can render without a separate selection packet.
 */
class AdminWandItem(properties: Properties) : Item(properties) {
	override fun useOn(context: UseOnContext): InteractionResult {
		val player = context.player as? ServerPlayer ?: return InteractionResult.SUCCESS
		if (!canUse(player)) {
			player.sendSystemMessage(Component.literal("You need operator permissions to use the admin wand.").withStyle(ChatFormatting.RED))
			return InteractionResult.CONSUME
		}

		val state = WandSelections.state(player)
		if (player.isShiftKeyDown) {
			state.setSecond(player, context.clickedPos)
			writeSelectionToStack(context.itemInHand, state.dimension, state.firstPos, state.secondPos)
			player.sendSystemMessage(Component.literal("Wand ${state.mode.label}: set position 2 to ${formatPos(context.clickedPos)}."))
		} else {
			state.setFirst(player, context.clickedPos)
			writeSelectionToStack(context.itemInHand, state.dimension, state.firstPos, state.secondPos)
			player.sendSystemMessage(Component.literal("Wand ${state.mode.label}: set position 1 to ${formatPos(context.clickedPos)}."))
		}

		state.regionSummary()?.let {
			player.sendSystemMessage(Component.literal(it).withStyle(ChatFormatting.GRAY))
		}

		return InteractionResult.CONSUME
	}

	override fun use(level: Level, player: net.minecraft.world.entity.player.Player, usedHand: InteractionHand): InteractionResultHolder<ItemStack> {
		val stack = player.getItemInHand(usedHand)
		if (level.isClientSide) {
			return InteractionResultHolder.success(stack)
		}

		val serverPlayer = player as? ServerPlayer ?: return InteractionResultHolder.pass(stack)
		if (!canUse(serverPlayer)) {
			serverPlayer.sendSystemMessage(Component.literal("You need operator permissions to use the admin wand.").withStyle(ChatFormatting.RED))
			return InteractionResultHolder.consume(stack)
		}

		if (player.isShiftKeyDown) {
			WandSelections.cycleMode(serverPlayer)
		} else {
			QuestEditorNetworking.openEditor(serverPlayer)
		}

		return InteractionResultHolder.consume(stack)
	}

	override fun appendHoverText(stack: ItemStack, level: Level?, tooltip: MutableList<Component>, flag: TooltipFlag) {
		tooltip.add(Component.literal("Quest Framework admin authoring tool.").withStyle(ChatFormatting.GRAY))
		tooltip.add(Component.literal("Right-click block: set position 1.").withStyle(ChatFormatting.DARK_GRAY))
		tooltip.add(Component.literal("Sneak + right-click block: set position 2.").withStyle(ChatFormatting.DARK_GRAY))
		tooltip.add(Component.literal("Right-click air: open quest editor.").withStyle(ChatFormatting.DARK_GRAY))
		tooltip.add(Component.literal("Sneak + right-click air: cycle mode.").withStyle(ChatFormatting.DARK_GRAY))
		tooltip.add(Component.literal("/qf wand overlay on/off: show authoring markers.").withStyle(ChatFormatting.DARK_GRAY))
	}

	private fun canUse(player: ServerPlayer): Boolean =
		player.server.playerList.isOp(player.gameProfile)

	private fun formatPos(pos: net.minecraft.core.BlockPos): String =
		"${pos.x},${pos.y},${pos.z}"

	companion object {
		const val WAND_DIMENSION_TAG = "QuestFrameworkWandDimension"
		const val WAND_POS_1_TAG = "QuestFrameworkWandPos1"
		const val WAND_POS_2_TAG = "QuestFrameworkWandPos2"
		const val WAND_SHOW_EDITOR_OVERLAY_TAG = "QuestFrameworkShowEditorOverlay"

		fun writeSelectionToStack(stack: ItemStack, dimension: String, first: BlockPos?, second: BlockPos?) {
			val tag = stack.orCreateTag
			tag.putString(WAND_DIMENSION_TAG, dimension)
			first?.let { tag.putIntArray(WAND_POS_1_TAG, intArrayOf(it.x, it.y, it.z)) }
			second?.let { tag.putIntArray(WAND_POS_2_TAG, intArrayOf(it.x, it.y, it.z)) }
		}
	}
}

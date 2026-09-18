package quest_framework.flood.item

import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResultHolder
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.Level

/** Generic item/tool/weapon shell whose actual behavior comes from quest NBT. */
class DummyQuestItem(properties: Properties, private val mineable: Boolean = false) : Item(properties) {
	// Mining speed is per-stack via NBT so one dummy tool item can be a slow
	// shovel in one quest and a fast pickaxe in another.
	override fun getDestroySpeed(stack: ItemStack, state: net.minecraft.world.level.block.state.BlockState): Float {
		val custom = stack.tag?.takeIf { it.contains(QuestItemService.MINING_SPEED_TAG) }
			?.getFloat(QuestItemService.MINING_SPEED_TAG)
			?: 0f
		if (custom > 0f) {
			return custom
		}
		return if (mineable) 4f else super.getDestroySpeed(stack, state)
	}

	override fun isCorrectToolForDrops(state: net.minecraft.world.level.block.state.BlockState): Boolean =
		mineable || super.isCorrectToolForDrops(state)
	override fun useOn(context: UseOnContext): net.minecraft.world.InteractionResult {
		val player = context.player as? ServerPlayer ?: return net.minecraft.world.InteractionResult.PASS
		val stack = context.itemInHand
		if (!player.level().isClientSide && QuestItemService.isQuestItem(stack)) {
			QuestItemService.handleUse(player, stack)
			return net.minecraft.world.InteractionResult.CONSUME
		}

		return net.minecraft.world.InteractionResult.PASS
	}

	override fun use(level: Level, player: net.minecraft.world.entity.player.Player, usedHand: InteractionHand): InteractionResultHolder<ItemStack> {
		val stack = player.getItemInHand(usedHand)
		if (!level.isClientSide && player is ServerPlayer && QuestItemService.isQuestItem(stack)) {
			QuestItemService.handleUse(player, stack)
			return InteractionResultHolder.consume(stack)
		}

		return InteractionResultHolder.pass(stack)
	}

	override fun appendHoverText(stack: ItemStack, level: Level?, tooltip: MutableList<Component>, flag: TooltipFlag) {
		if (QuestItemService.isQuestItem(stack)) {
			QuestItemService.questItemTooltip(stack).forEach(tooltip::add)
		}
	}
}

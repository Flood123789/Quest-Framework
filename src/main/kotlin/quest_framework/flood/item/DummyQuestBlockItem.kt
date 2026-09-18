package quest_framework.flood.item

import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.InteractionResultHolder
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block

/** Places the matching quest block shell while preserving the stack's NBT. */
class DummyQuestBlockItem(
	block: Block,
	properties: Properties,
) : BlockItem(block, properties) {

	override fun useOn(context: UseOnContext): InteractionResult {
		val player = context.player as? ServerPlayer
		val stack = context.itemInHand
		if (player != null && !player.level().isClientSide && QuestItemService.isQuestItem(stack)) {
			// Advance objective if using item at an anchor
			QuestItemService.handleUse(player, stack)
		}
		return super.useOn(context)
	}

	override fun use(level: Level, player: Player, usedHand: InteractionHand): InteractionResultHolder<ItemStack> {
		val stack = player.getItemInHand(usedHand)
		if (!level.isClientSide && player is ServerPlayer && QuestItemService.isQuestItem(stack)) {
			QuestItemService.handleUse(player, stack)
		}
		return super.use(level, player, usedHand)
	}

	override fun appendHoverText(stack: ItemStack, level: Level?, tooltip: MutableList<Component>, flag: TooltipFlag) {
		if (QuestItemService.isQuestItem(stack)) {
			QuestItemService.questItemTooltip(stack).forEach(tooltip::add)
		}
	}
}

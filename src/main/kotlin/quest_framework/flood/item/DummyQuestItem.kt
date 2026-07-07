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

class DummyQuestItem(properties: Properties) : Item(properties) {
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

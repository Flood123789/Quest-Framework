package quest_framework.flood.item

import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResultHolder
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.UseAnim
import net.minecraft.world.level.Level

/** A food or drink shell whose nutrition and optional effect live on each stack. */
class DummyConsumableQuestItem(
	properties: Properties,
	private val drink: Boolean,
) : Item(properties) {
	override fun getUseAnimation(stack: ItemStack): UseAnim = if (drink) UseAnim.DRINK else UseAnim.EAT

	override fun getUseDuration(stack: ItemStack): Int = 32

	override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResultHolder<ItemStack> {
		val stack = player.getItemInHand(hand)
		player.startUsingItem(hand)
		return InteractionResultHolder.consume(stack)
	}

	override fun finishUsingItem(stack: ItemStack, level: Level, living: LivingEntity): ItemStack {
		if (!level.isClientSide && living is ServerPlayer) {
			return QuestItemService.consume(living, stack, drink)
		}
		return stack
	}

	override fun appendHoverText(stack: ItemStack, level: Level?, tooltip: MutableList<Component>, flag: TooltipFlag) {
		QuestItemService.consumableTooltip(stack).forEach(tooltip::add)
		if (QuestItemService.isQuestItem(stack)) {
			QuestItemService.questItemTooltip(stack).forEach(tooltip::add)
		}
	}
}

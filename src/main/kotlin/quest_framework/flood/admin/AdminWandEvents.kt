package quest_framework.flood.admin

import net.fabricmc.fabric.api.event.player.UseBlockCallback
import net.fabricmc.fabric.api.event.player.UseEntityCallback
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import quest_framework.flood.registry.ModItems

/** Captures entity selections and cleans up per-player wand state on logout. */
object AdminWandEvents {
	fun register() {
		UseBlockCallback.EVENT.register { player, world, hand, hitResult ->
			if (world.isClientSide || hand != InteractionHand.MAIN_HAND || player !is ServerPlayer) {
				return@register InteractionResult.PASS
			}

			val stack = player.getItemInHand(hand)
			if (!stack.`is`(ModItems.ADMIN_WAND)) {
				return@register InteractionResult.PASS
			}

			if (!player.server.playerList.isOp(player.gameProfile)) {
				player.sendSystemMessage(Component.literal("You need operator permissions to use the admin wand.").withStyle(ChatFormatting.RED))
				return@register InteractionResult.CONSUME
			}

			val state = WandSelections.state(player)
			val pos = hitResult.blockPos
			if (player.isShiftKeyDown) {
				state.setSecond(player, pos)
				AdminWandItem.writeSelectionToStack(stack, state.dimension, state.firstPos, state.secondPos)
				player.sendSystemMessage(Component.literal("Wand ${state.mode.label}: set position 2 to ${pos.x},${pos.y},${pos.z}."))
			} else {
				state.setFirst(player, pos)
				AdminWandItem.writeSelectionToStack(stack, state.dimension, state.firstPos, state.secondPos)
				player.sendSystemMessage(Component.literal("Wand ${state.mode.label}: set position 1 to ${pos.x},${pos.y},${pos.z}."))
			}
			state.regionSummary()?.let {
				player.sendSystemMessage(Component.literal(it).withStyle(ChatFormatting.GRAY))
			}
			InteractionResult.CONSUME
		}

		UseEntityCallback.EVENT.register { player, world, hand, entity, _ ->
			if (world.isClientSide || hand != InteractionHand.MAIN_HAND || player !is ServerPlayer) {
				return@register InteractionResult.PASS
			}

			if (!player.getItemInHand(hand).`is`(ModItems.ADMIN_WAND)) {
				return@register InteractionResult.PASS
			}

			if (!player.server.playerList.isOp(player.gameProfile)) {
				player.sendSystemMessage(Component.literal("You need operator permissions to use the admin wand.").withStyle(ChatFormatting.RED))
				return@register InteractionResult.CONSUME
			}

			val state = WandSelections.state(player)
			state.setEntity(entity)
			player.sendSystemMessage(
				Component.literal(
					"Wand ${state.mode.label}: targeted ${entity.displayName.string} (${entity.uuid}).",
				),
			)
			InteractionResult.CONSUME
		}
	}
}

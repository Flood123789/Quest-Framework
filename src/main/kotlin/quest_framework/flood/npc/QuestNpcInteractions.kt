package quest_framework.flood.npc

import net.fabricmc.fabric.api.event.player.UseEntityCallback
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import quest_framework.flood.dialogue.QuestNpcConversationManager

object QuestNpcInteractions {
	fun register() {
		UseEntityCallback.EVENT.register { player, world, hand, entity, _ ->
			if (world.isClientSide || hand != InteractionHand.MAIN_HAND || player !is ServerPlayer) {
				return@register InteractionResult.PASS
			}

			val npc = QuestNpcRegistry.findByEntity(entity) ?: return@register InteractionResult.PASS
			QuestNpcConversationManager.focus(player, npc)
			InteractionResult.CONSUME
		}
	}
}

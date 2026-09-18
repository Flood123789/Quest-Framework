package quest_framework.flood.npc

import net.fabricmc.fabric.api.event.player.UseEntityCallback
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import quest_framework.flood.dialogue.QuestNpcConversationManager

/** Converts right-clicks on registered NPC entities into focused conversations. */
object QuestNpcInteractions {
	fun register() {
		UseEntityCallback.EVENT.register { player, world, hand, entity, _ ->
			if (world.isClientSide || hand != InteractionHand.MAIN_HAND || player !is ServerPlayer) {
				return@register InteractionResult.PASS
			}

			val npc = QuestNpcRegistry.findByEntity(entity)
			if (npc != null) {
				QuestNpcConversationManager.focus(player, npc)
				return@register InteractionResult.CONSUME
			}

			val bgInstance = BackgroundNpcService.findInstanceByUuid(entity.uuid)
			if (bgInstance != null) {
				BackgroundNpcService.reply(bgInstance, player, "Hello").thenAccept { replyText ->
					player.server.execute {
						player.sendSystemMessage(
							net.minecraft.network.chat.Component.literal("<${bgInstance.character.name}> $replyText")
						)
					}
				}
				return@register InteractionResult.CONSUME
			}

			InteractionResult.PASS
		}
	}
}

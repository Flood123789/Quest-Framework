package quest_framework.flood.client

import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.rendering.v1.BlockEntityRendererRegistry
import quest_framework.flood.registry.ModBlocks

object QuestFrameworkClient : ClientModInitializer {
	override fun onInitializeClient() {
		QuestEditorClientNetworking.register()
		QuestTextureClientCache.register()
		QuestItemDynamicRenderer.register()
		AdminWandSelectionRenderer.register()
		QuestLogClientNetworking.register()
		BlockEntityRendererRegistry.register(ModBlocks.QUEST_BLOCK_ENTITY, ::QuestBlockEntityRenderer)
	}
}

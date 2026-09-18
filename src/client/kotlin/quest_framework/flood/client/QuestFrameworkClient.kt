package quest_framework.flood.client

import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.rendering.v1.BlockEntityRendererRegistry
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry
import quest_framework.flood.registry.ModBlocks
import quest_framework.flood.registry.ModEntities

/** Client-only entry point for packet handlers and runtime renderers. */
object QuestFrameworkClient : ClientModInitializer {
	override fun onInitializeClient() {
		QuestEditorClientNetworking.register()
		QuestTextureClientCache.register()
		QuestItemDynamicRenderer.register()
		AdminWandSelectionRenderer.register()
		QuestLogClientNetworking.register()
		QuestLogKeyBindings.register()
		EntityRendererRegistry.register(ModEntities.PERSON, ::PersonEntityRenderer)
		BlockEntityRendererRegistry.register(ModBlocks.QUEST_BLOCK_ENTITY, ::QuestBlockEntityRenderer)
	}
}

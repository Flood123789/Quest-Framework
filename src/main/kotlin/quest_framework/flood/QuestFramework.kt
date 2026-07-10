package quest_framework.flood

import net.fabricmc.loader.api.FabricLoader
import net.fabricmc.api.ModInitializer
import net.minecraft.resources.ResourceLocation
import org.slf4j.LoggerFactory
import quest_framework.flood.admin.AdminWandEvents
import quest_framework.flood.command.QuestFrameworkCommands
import quest_framework.flood.config.ModConfig
import quest_framework.flood.dialogue.QuestNpcConversationManager
import quest_framework.flood.editor.QuestEditorNetworking
import quest_framework.flood.npc.QuestNpcFollowService
import quest_framework.flood.npc.QuestNpcInteractions
import quest_framework.flood.npc.QuestNpcMovementService
import quest_framework.flood.npc.QuestNpcRegistry
import quest_framework.flood.place.PlaceRegistry
import quest_framework.flood.quest.QuestEngine
import quest_framework.flood.quest.QuestNpcInteractionService
import quest_framework.flood.quest.QuestRegistry
import quest_framework.flood.registry.ModBlocks
import quest_framework.flood.registry.ModItems
import quest_framework.flood.texture.QuestTextureService

object QuestFramework : ModInitializer {
	const val MOD_ID: String = "quest-framework"

	val LOGGER = LoggerFactory.getLogger(MOD_ID)

	override fun onInitialize() {
		ModBlocks.register()
		ModItems.register()
		ModConfig.initialize(LOGGER)
		PlaceRegistry.initialize()
		QuestNpcRegistry.initialize()
		QuestRegistry.initialize()
		QuestEngine.register()
		QuestNpcMovementService.register()
		QuestNpcFollowService.register()
		QuestNpcInteractionService.register()
		QuestNpcConversationManager.register()
		AdminWandEvents.register()
		QuestNpcInteractions.register()
		QuestFrameworkCommands.register()
		QuestEditorNetworking.registerServer()
		QuestTextureService.initialize()
		QuestTextureService.register()

		val environment = FabricLoader.getInstance().environmentType
		LOGGER.info("Quest Framework initialized on ${environment.name.lowercase()} environment.")
	}

	fun id(path: String): ResourceLocation
		= ResourceLocation(MOD_ID, path)
}

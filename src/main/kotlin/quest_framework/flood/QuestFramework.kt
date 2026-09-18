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
import quest_framework.flood.npc.BackgroundNpcService
import quest_framework.flood.npc.QuestNpcFollowService
import quest_framework.flood.npc.QuestNpcInteractions
import quest_framework.flood.npc.QuestNpcMovementService
import quest_framework.flood.npc.QuestNpcRegistry
import quest_framework.flood.place.PlaceRegistry
import quest_framework.flood.quest.QuestEngine
import quest_framework.flood.quest.QuestNpcInteractionService
import quest_framework.flood.quest.QuestRegistry
import quest_framework.flood.registry.ModBlocks
import quest_framework.flood.registry.ModEntities
import quest_framework.flood.registry.ModItems
import quest_framework.flood.texture.QuestTextureService

/**
 * Common/server entry point declared in `fabric.mod.json`.
 *
 * Registration order matters: Minecraft objects exist before services refer to
 * them, configuration is loaded before disk-backed registries resolve paths,
 * and registries are populated before event handlers begin serving players.
 */
object QuestFramework : ModInitializer {
	const val MOD_ID: String = "quest-framework"

	val LOGGER = LoggerFactory.getLogger(MOD_ID)

	override fun onInitialize() {
		// Fixed Minecraft registry entries must be created during Fabric startup;
		// quest-authored content later uses these entries as data-driven shells.
		ModEntities.register()
		ModBlocks.register()
		ModItems.register()

		// These calls read configuration and authored JSON into their in-memory maps.
		ModConfig.initialize(LOGGER)
		PlaceRegistry.initialize()
		QuestNpcRegistry.initialize()
		QuestRegistry.initialize()

		// Runtime services subscribe to Fabric/Minecraft events here. Keeping their
		// setup centralized makes it possible to trace every long-lived listener.
		QuestEngine.register()
		QuestNpcMovementService.register()
		BackgroundNpcService.register()
		QuestNpcFollowService.register()
		QuestNpcInteractionService.register()
		QuestNpcConversationManager.register()
		AdminWandEvents.register()
		QuestNpcInteractions.register()
		QuestFrameworkCommands.register()
		QuestEditorNetworking.registerServer()

		// Texture storage is initialized after config, while packet handlers are
		// registered only after all item and editor services are available.
		QuestTextureService.initialize()
		QuestTextureService.register()

		val environment = FabricLoader.getInstance().environmentType
		LOGGER.info("Quest Framework initialized on ${environment.name.lowercase()} environment.")
	}

	fun id(path: String): ResourceLocation
		= ResourceLocation(MOD_ID, path)
}

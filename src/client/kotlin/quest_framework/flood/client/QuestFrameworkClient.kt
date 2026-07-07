package quest_framework.flood.client

import net.fabricmc.api.ClientModInitializer

object QuestFrameworkClient : ClientModInitializer {
	override fun onInitializeClient() {
		AdminWandSelectionRenderer.register()
	}
}

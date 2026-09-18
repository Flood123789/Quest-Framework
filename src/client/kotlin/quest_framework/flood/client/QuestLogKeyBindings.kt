package quest_framework.flood.client

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper
import net.minecraft.client.KeyMapping
import org.lwjgl.glfw.GLFW

/** Optional player shortcut. It is deliberately unbound until chosen in Controls. */
object QuestLogKeyBindings {
	private val openQuestLog = KeyMapping(
		"key.quest-framework.open_quest_log",
		GLFW.GLFW_KEY_UNKNOWN,
		"category.quest-framework",
	)

	fun register() {
		KeyBindingHelper.registerKeyBinding(openQuestLog)
		ClientTickEvents.END_CLIENT_TICK.register { client ->
			while (openQuestLog.consumeClick()) {
				client.player?.connection?.sendCommand("questlog")
			}
		}
	}
}

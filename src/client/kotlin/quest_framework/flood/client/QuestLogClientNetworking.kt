package quest_framework.flood.client

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import quest_framework.flood.quest.QuestLogService
import quest_framework.flood.quest.QuestLogSnapshot

/** Receives a server-built quest-log snapshot and opens the client screen. */
object QuestLogClientNetworking {
	private const val MAX_PACKET_CHARS = 1_048_576

	private val gson: Gson = GsonBuilder()
		.setPrettyPrinting()
		.disableHtmlEscaping()
		.create()

	fun register() {
		ClientPlayNetworking.registerGlobalReceiver(QuestLogService.OPEN_QUEST_LOG) { client, _, buf, _ ->
			val json = buf.readUtf(MAX_PACKET_CHARS)
			client.execute {
				val snapshot = gson.fromJson(json, QuestLogSnapshot::class.java) ?: QuestLogSnapshot()
				client.setScreen(QuestLogScreen(snapshot))
			}
		}
	}
}

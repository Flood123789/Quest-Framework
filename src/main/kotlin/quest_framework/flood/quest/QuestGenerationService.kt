package quest_framework.flood.quest

import net.minecraft.commands.CommandSourceStack
import net.minecraft.network.chat.Component
import quest_framework.flood.editor.QuestEditorDraftRequest
import quest_framework.flood.editor.QuestEditorNetworking

/** Command-facing adapter that delegates AI quest creation to editor services. */
object QuestGenerationService {
	fun generateQuestFromPrompt(source: CommandSourceStack, prompt: String): Boolean {
		val player = source.player
		if (player == null) {
			source.sendFailure(Component.literal("Only players can generate quest drafts."))
			return false
		}

		val request = QuestEditorDraftRequest().apply {
			description = prompt
		}
		QuestEditorNetworking.generateDraft(player, request, notifyInChat = true)
		return true
	}
}

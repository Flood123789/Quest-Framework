package quest_framework.flood.dialogue

/** Private, bounded conversation history for one NPC/player pairing. */
class NpcShortTermMemory {
	var schemaVersion: Int = 1
	var questId: String = ""
	var npcId: String = ""
	var displayName: String = ""
	var lastQuestContext: String = ""
	var recentTurns: MutableList<NpcMemoryTurn> = mutableListOf()

	fun normalize(limit: Int): NpcShortTermMemory {
		if (schemaVersion < 1) {
			schemaVersion = 1
		}
		questId = questId.trim()
		npcId = npcId.trim()
		displayName = displayName.trim()
		lastQuestContext = lastQuestContext.trim().take(2000)
		recentTurns = recentTurns
			.map { it.normalize() }
			.takeLast(limit.coerceAtLeast(0))
			.toMutableList()
		return this
	}
}

/** One player line, NPC reply, and trusted quest-state observation. */
class NpcMemoryTurn {
	var timestampEpochMillis: Long = 0L
	var playerId: String = ""
	var playerName: String = ""
	var playerMessage: String = ""
	var npcReply: String = ""

	fun normalize(): NpcMemoryTurn {
		playerId = playerId.trim()
		playerName = playerName.trim()
		playerMessage = playerMessage.trim().take(500)
		npcReply = npcReply.trim().take(700)
		return this
	}
}

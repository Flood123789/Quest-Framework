package quest_framework.flood.npc

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Mob
import net.minecraft.world.phys.Vec3
import quest_framework.flood.quest.QuestDefinition
import quest_framework.flood.quest.QuestStage
import java.util.UUID
import kotlin.math.atan2
import kotlin.math.sqrt

private data class ActiveNpcFollow(
	val playerId: UUID,
	val questId: String,
	val npcId: String,
	val stageId: String,
	val speed: Double = 1.05,
)

/** Tracks NPCs configured to follow a particular player during a quest stage. */
object QuestNpcFollowService {
	private val activeFollows = mutableMapOf<String, ActiveNpcFollow>()

	fun register() {
		ServerTickEvents.END_SERVER_TICK.register(::tick)
	}

	fun onStageEntered(player: ServerPlayer, quest: QuestDefinition, stage: QuestStage) {
		stop(player.uuid, quest.id)
		stage.objectives
			.filter { it.type == "npc_follow_player" || it.type == "escort_npc" }
			.filter { it.npc.isNotBlank() }
			.forEach { objective ->
				if (QuestNpcRegistry.prepareNpcFollow(player.server, quest.id, objective.npc) != null) {
					activeFollows[key(player.uuid, quest.id, objective.npc)] = ActiveNpcFollow(
						playerId = player.uuid,
						questId = quest.id,
						npcId = objective.npc,
						stageId = stage.id,
					)
				}
			}
	}

	fun stop(playerId: UUID, questId: String, npcId: String = "") {
		val normalizedQuest = QuestNpcDefinition.sanitizeId(questId, "default_quest")
		activeFollows.entries.removeIf { (_, follow) ->
			follow.playerId == playerId &&
				follow.questId == normalizedQuest &&
				(npcId.isBlank() || follow.npcId == QuestNpcDefinition.sanitizeId(npcId, "npc"))
		}
	}

	private fun tick(server: MinecraftServer) {
		val iterator = activeFollows.iterator()
		while (iterator.hasNext()) {
			val follow = iterator.next().value
			val player = server.playerList.getPlayer(follow.playerId)
			if (player == null) {
				iterator.remove()
				continue
			}

			val mob = QuestNpcRegistry.prepareNpcFollow(server, follow.questId, follow.npcId)
			if (mob == null || !mob.isAlive || mob.level().dimension() != player.level().dimension()) {
				iterator.remove()
				continue
			}

			walkTowardPlayer(mob, player, follow.speed)
		}
	}

	private fun walkTowardPlayer(mob: Mob, player: ServerPlayer, speed: Double) {
		val dx = player.x - mob.x
		val dz = player.z - mob.z
		val horizontalDistance = sqrt(dx * dx + dz * dz)
		if (horizontalDistance <= 2.4) {
			mob.navigation.stop()
			return
		}

		mob.setNoAi(false)
		mob.navigation.moveTo(player, speed)
		if (horizontalDistance > 0.001) {
			val step = minOf(0.07 * speed, horizontalDistance)
			val vx = dx / horizontalDistance * step
			val vz = dz / horizontalDistance * step
			mob.deltaMovement = Vec3(vx, mob.deltaMovement.y, vz)
			mob.hasImpulse = true
			mob.yRot = (atan2(vz, vx) * 180.0 / Math.PI).toFloat() - 90.0f
		}
	}

	private fun key(playerId: UUID, questId: String, npcId: String): String =
		"$playerId:${QuestNpcDefinition.sanitizeId(questId, "default_quest")}:${QuestNpcDefinition.sanitizeId(npcId, "npc")}"
}

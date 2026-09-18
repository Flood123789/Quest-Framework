package quest_framework.flood.npc

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.minecraft.server.MinecraftServer
import net.minecraft.world.entity.Mob
import net.minecraft.world.phys.Vec3
import java.util.UUID
import kotlin.math.atan2
import kotlin.math.abs
import kotlin.math.sqrt

private data class ActiveNpcMovement(
	val entityUuid: UUID,
	val questId: String,
	val npcId: String,
	val nodes: List<QuestNpcMovementStep>,
	val startedAtTick: Int,
	var nodeIndex: Int = 0,
	var nodeStartedAtTick: Int = startedAtTick,
	var lastDistance: Double = Double.MAX_VALUE,
	var stuckTicks: Int = 0,
) {
	val currentNode: QuestNpcMovementStep
		get() = nodes[nodeIndex]
}

/** Advances stage-specific NPC waypoint paths from the server tick event. */
object QuestNpcMovementService {
	private val activeMovements = mutableMapOf<UUID, ActiveNpcMovement>()

	fun register() {
		ServerTickEvents.END_SERVER_TICK.register { server ->
			tick(server)
		}
	}

	fun onStageEntered(server: MinecraftServer, questId: String, stage: String) {
		QuestNpcRegistry.movementStepsForStage(questId, stage)
			.groupBy({ it.first }, { it.second })
			.forEach { (npc, steps) ->
			val nodes = steps.sortedWith(compareBy({ it.order }, { it.name }))
			val firstNode = nodes.firstOrNull() ?: return@forEach
			val entity = QuestNpcRegistry.prepareNpcMovement(server, npc, firstNode)
			if (entity != null) {
				val entityId = runCatching { UUID.fromString(npc.entityUuid) }.getOrNull()
				if (entityId != null) {
					activeMovements[entityId] = ActiveNpcMovement(
						entityUuid = entityId,
						questId = npc.questId,
						npcId = npc.npcId,
						nodes = nodes,
						startedAtTick = server.tickCount,
					)
				}
			}
		}
	}

	private fun tick(server: MinecraftServer) {
		val iterator = activeMovements.iterator()
		while (iterator.hasNext()) {
			val movement = iterator.next().value
			val entity = server.allLevels
				.asSequence()
				.mapNotNull { it.getEntity(movement.entityUuid) as? Mob }
				.firstOrNull()
			if (entity == null || !entity.isAlive) {
				iterator.remove()
				continue
			}

			val node = movement.currentNode
			val dx = entity.x - node.x
			val dy = entity.y - node.y
			val dz = entity.z - node.z
			val horizontalDistance = sqrt(dx * dx + dz * dz)
			val closeEnough = horizontalDistance <= 0.75 && abs(dy) <= 1.5
			val timedOut = server.tickCount - movement.nodeStartedAtTick > 20 * 20
			if (closeEnough || timedOut) {
				if (timedOut && node.teleportFallback) {
					entity.teleportTo(node.x, node.y, node.z)
				}
				if (advanceToNextNode(server, entity, movement)) {
					continue
				}
				entity.navigation.stop()
				entity.setNoAi(true)
				iterator.remove()
			} else {
				if (horizontalDistance >= movement.lastDistance - 0.02) {
					movement.stuckTicks += 1
				} else {
					movement.stuckTicks = 0
				}
				movement.lastDistance = horizontalDistance
				walkToward(entity, movement, horizontalDistance)
			}
		}
	}

	private fun walkToward(entity: Mob, movement: ActiveNpcMovement, horizontalDistance: Double) {
		val node = movement.currentNode
		entity.setNoAi(false)
		if (horizontalDistance > 0.001) {
			val step = minOf(0.08 * node.speed, horizontalDistance)
			val vx = (node.x - entity.x) / horizontalDistance * step
			val vz = (node.z - entity.z) / horizontalDistance * step
			val vy = when {
				movement.stuckTicks > 12 && entity.onGround() && node.y >= entity.y - 0.25 -> 0.42
				else -> entity.deltaMovement.y
			}
			entity.deltaMovement = Vec3(vx, vy, vz)
			entity.hasImpulse = true
			entity.yRot = (atan2(vz, vx) * 180.0 / Math.PI).toFloat() - 90.0f
		}
		entity.navigation.moveTo(node.x, node.y, node.z, node.speed)
	}

	private fun advanceToNextNode(server: MinecraftServer, entity: Mob, movement: ActiveNpcMovement): Boolean {
		val nextIndex = movement.nodeIndex + 1
		if (nextIndex >= movement.nodes.size) {
			return false
		}

		val npc = QuestNpcRegistry.find(movement.questId, movement.npcId) ?: return false
		val nextNode = movement.nodes[nextIndex]
		if (QuestNpcRegistry.prepareNpcMovement(server, npc, nextNode) == null) {
			return false
		}

		movement.nodeIndex = nextIndex
		movement.nodeStartedAtTick = server.tickCount
		movement.lastDistance = Double.MAX_VALUE
		movement.stuckTicks = 0
		entity.setNoAi(false)
		return true
	}
}

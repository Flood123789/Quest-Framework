package quest_framework.flood.admin

import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import java.util.UUID

/** Stable details captured when the wand selects a live entity. */
data class WandTargetEntity(
	val uuid: UUID,
	val typeId: String,
	val displayName: String,
	val dimension: String,
)

/** In-memory authoring selection belonging to one server player. */
data class WandSelectionState(
	var mode: WandMode = WandMode.SELECT,
	var dimension: String = "",
	var firstPos: BlockPos? = null,
	var secondPos: BlockPos? = null,
	var targetEntity: WandTargetEntity? = null,
) {
	fun clearSelection() {
		dimension = ""
		firstPos = null
		secondPos = null
		targetEntity = null
	}

	fun setFirst(player: ServerPlayer, pos: BlockPos) {
		setDimension(player)
		firstPos = pos.immutable()
	}

	fun setSecond(player: ServerPlayer, pos: BlockPos) {
		setDimension(player)
		secondPos = pos.immutable()
	}

	fun setEntity(entity: Entity) {
		targetEntity = WandTargetEntity(
			uuid = entity.uuid,
			typeId = BuiltInRegistries.ENTITY_TYPE.getKey(entity.type).toString(),
			displayName = entity.displayName.string,
			dimension = entity.level().dimension().location().toString(),
		)
	}

	fun summary(): String {
		val p1 = firstPos?.let(::formatPos) ?: "unset"
		val p2 = secondPos?.let(::formatPos) ?: "unset"
		val entity = targetEntity?.let { "${it.displayName} ${it.typeId} (${it.uuid})" } ?: "unset"
		val world = dimension.ifBlank { "unset" }
		return "mode=${mode.id}, dimension=$world, pos1=$p1, pos2=$p2, entity=$entity"
	}

	fun regionSummary(): String? {
		val a = firstPos ?: return null
		val b = secondPos ?: return null
		val minX = minOf(a.x, b.x)
		val minY = minOf(a.y, b.y)
		val minZ = minOf(a.z, b.z)
		val maxX = maxOf(a.x, b.x)
		val maxY = maxOf(a.y, b.y)
		val maxZ = maxOf(a.z, b.z)
		val volume = (maxX - minX + 1L) * (maxY - minY + 1L) * (maxZ - minZ + 1L)
		return "region=[$minX,$minY,$minZ] to [$maxX,$maxY,$maxZ], blocks=$volume"
	}

	private fun setDimension(player: ServerPlayer) {
		dimension = player.level().dimension().location().toString()
	}

	private fun formatPos(pos: BlockPos): String = "${pos.x},${pos.y},${pos.z}"
}

/** Process-lifetime store for per-player wand modes and selected targets. */
object WandSelections {
	private val states = mutableMapOf<UUID, WandSelectionState>()

	fun state(player: ServerPlayer): WandSelectionState =
		states.getOrPut(player.uuid) { WandSelectionState() }

	fun mode(player: ServerPlayer): WandMode = state(player).mode

	fun setMode(player: ServerPlayer, mode: WandMode) {
		state(player).mode = mode
		player.sendSystemMessage(Component.literal("Admin wand mode: ${mode.label} - ${mode.description}"))
	}

	fun cycleMode(player: ServerPlayer) {
		setMode(player, state(player).mode.next())
	}

	fun clear(player: ServerPlayer) {
		state(player).clearSelection()
		player.sendSystemMessage(Component.literal("Admin wand selection cleared."))
	}
}

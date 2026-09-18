package quest_framework.flood.npc

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.Mob
import net.minecraft.core.BlockPos
import quest_framework.flood.QuestFramework
import quest_framework.flood.admin.WandSelections
import quest_framework.flood.config.ModConfig
import quest_framework.flood.place.PlaceRegistry
import quest_framework.flood.registry.ModEntities
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

/**
 * Persistence and live-entity bridge for authored quest NPCs.
 *
 * Definitions are keyed by quest plus NPC ID, while [entityUuid] binds a
 * definition to its current Minecraft entity. Lookup intentionally falls back
 * through shared/global definitions for reusable characters.
 */
object QuestNpcRegistry {
	private val gson: Gson = GsonBuilder()
		.setPrettyPrinting()
		.disableHtmlEscaping()
		.create()

	private val npcs: MutableMap<String, QuestNpcDefinition> = linkedMapOf()

	fun initialize() {
		reload()
	}

	fun reload() {
		npcs.clear()
		val questsRoot = ModConfig.configDirectory.resolve(ModConfig.current.storage.questsDirectory)
		if (Files.notExists(questsRoot)) {
			Files.createDirectories(questsRoot)
			return
		}

		Files.walk(questsRoot).use { paths ->
			paths
				.filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".json") }
				.filter { it.parent?.fileName?.toString() == "npcs" }
				.forEach(::loadNpcFile)
		}
	}

	fun all(): List<QuestNpcDefinition> = npcs.values.sortedWith(compareBy({ it.questId }, { it.npcId }))

	fun find(questId: String, npcId: String): QuestNpcDefinition? =
		npcs[key(questId, npcId)]
			?: npcs[key(SHARED_QUEST_ID, npcId)]
			?: npcs[key(GLOBAL_QUEST_ID, npcId)]
			?: uniqueByNpcId(npcId)

	fun findByEntity(entity: Entity): QuestNpcDefinition? =
		npcs.values.firstOrNull { it.entityUuid.equals(entity.uuid.toString(), ignoreCase = true) }

	fun ensureQuestNpcDefinition(
		questId: String,
		npcId: String,
		displayName: String,
		personality: String,
		description: String,
	): QuestNpcDefinition {
		find(questId, npcId)?.let { return it }

		val definition = QuestNpcDefinition().apply {
			this.questId = questId
			this.npcId = npcId
			this.displayName = displayName
			this.personality = personality
			this.description = description
		}.normalize()

		save(definition)
		npcs[key(definition.questId, definition.npcId)] = definition
		return definition
	}

	fun createAtPlayer(
		player: ServerPlayer,
		questId: String,
		npcId: String,
		displayName: String,
	): QuestNpcDefinition {
		val definition = QuestNpcDefinition().apply {
			this.questId = questId
			this.npcId = npcId
			this.displayName = displayName
			this.entityType = "quest-framework:person"
			this.skinName = PersonSkinNames.random()
			this.dimension = player.level().dimension().location().toString()
			this.x = player.x
			this.y = player.y
			this.z = player.z
			this.yaw = player.yRot
			this.hasStartPosition = true
			this.startDimension = this.dimension
			this.startX = this.x
			this.startY = this.y
			this.startZ = this.z
			this.startYaw = this.yaw
		}.normalize()

		spawn(player.server, definition, replaceExisting = false)
		save(definition)
		npcs[key(definition.questId, definition.npcId)] = definition
		return definition
	}

	fun adoptSelectedEntity(
		player: ServerPlayer,
		questId: String,
		npcId: String,
		displayName: String,
	): QuestNpcDefinition? {
		val target = WandSelections.state(player).targetEntity ?: return null
		val entity = player.server.allLevels
			.asSequence()
			.mapNotNull { it.getEntity(target.uuid) as? Mob }
			.firstOrNull() ?: return null
		val definition = QuestNpcDefinition().apply {
			this.questId = questId
			this.npcId = npcId
			this.displayName = displayName
			this.entityUuid = entity.uuid.toString()
			this.entityType = target.typeId
			this.dimension = entity.level().dimension().location().toString()
			this.x = entity.x
			this.y = entity.y
			this.z = entity.z
			this.yaw = entity.yRot
			this.hasStartPosition = true
			this.startDimension = this.dimension
			this.startX = this.x
			this.startY = this.y
			this.startZ = this.z
			this.startYaw = this.yaw
		}.normalize()

		configureEntity(entity, definition)
		save(definition)
		npcs[key(definition.questId, definition.npcId)] = definition
		return definition
	}

	fun placeAtPlayer(player: ServerPlayer, questId: String, npcId: String): QuestNpcDefinition? {
		val definition = find(questId, npcId) ?: return null
		definition.dimension = player.level().dimension().location().toString()
		definition.x = player.x
		definition.y = player.y
		definition.z = player.z
		definition.yaw = player.yRot
		setStartPosition(definition, definition.dimension, definition.x, definition.y, definition.z, definition.yaw)
		spawn(player.server, definition, replaceExisting = true)
		save(definition)
		npcs[key(definition.questId, definition.npcId)] = definition
		return definition
	}

	fun setStartAtPlayer(player: ServerPlayer, questId: String, npcId: String): QuestNpcDefinition? {
		val definition = find(questId, npcId) ?: return null
		setStartPosition(
			definition,
			player.level().dimension().location().toString(),
			player.x,
			player.y,
			player.z,
			player.yRot,
		)
		definition.dimension = definition.startDimension
		definition.x = definition.startX
		definition.y = definition.startY
		definition.z = definition.startZ
		definition.yaw = definition.startYaw
		spawn(player.server, definition, replaceExisting = true)
		save(definition)
		npcs[key(definition.questId, definition.npcId)] = definition
		return definition
	}

	fun returnToStart(server: MinecraftServer, questId: String, npcId: String): QuestNpcDefinition? {
		val definition = find(questId, npcId) ?: return null
		returnToStart(server, definition)
		return definition
	}

	fun returnQuestNpcsToStart(server: MinecraftServer, questId: String): Int {
		val normalizedQuest = QuestNpcDefinition.sanitizeId(questId, "default_quest")
		return npcs.values
			.filter { it.questId == normalizedQuest }
			.count { returnToStart(server, it) != null }
	}

	/** Removes only quest-owned NPCs explicitly marked for end-of-quest cleanup. */
	fun despawnQuestNpcsOnComplete(server: MinecraftServer, questId: String): Int {
		val normalizedQuest = QuestNpcDefinition.sanitizeId(questId, "default_quest")
		var removed = 0
		npcs.values.filter { it.questId == normalizedQuest && it.despawnOnQuestComplete }.forEach { definition ->
			val entity = findEntity(server, definition)
			if (entity != null) {
				entity.discard()
				removed += 1
			}
			definition.entityUuid = ""
			save(definition)
		}
		return removed
	}

	fun startSummary(questId: String, npcId: String): String? {
		val definition = find(questId, npcId) ?: return null
		return "${definition.questId}/${definition.npcId} start @ ${definition.startDimension} ${"%.1f".format(definition.startX)}, ${"%.1f".format(definition.startY)}, ${"%.1f".format(definition.startZ)} yaw=${"%.1f".format(definition.startYaw)}"
	}

	fun addMovementStep(
		player: ServerPlayer,
		questId: String,
		npcId: String,
		stage: String,
		name: String,
		pos: BlockPos,
	): QuestNpcDefinition? {
		val definition = find(questId, npcId) ?: return null
		val normalizedStage = QuestNpcDefinition.sanitizeId(stage, "stage")
		val normalizedName = QuestNpcDefinition.sanitizeId(name, normalizedStage)
		val existingOrder = definition.movement
			.firstOrNull { it.stage == normalizedStage && it.name == normalizedName }
			?.order
		val order = existingOrder ?: nextMovementOrder(definition, normalizedStage)
		definition.movement.removeIf { it.stage == normalizedStage && it.name == normalizedName }
		definition.movement.add(
			QuestNpcMovementStep().apply {
				this.stage = normalizedStage
				this.name = normalizedName
				this.dimension = player.level().dimension().location().toString()
				this.x = pos.x + 0.5
				this.y = pos.y.toDouble()
				this.z = pos.z + 0.5
				this.order = order
			}.normalize(),
		)
		save(definition)
		npcs[key(definition.questId, definition.npcId)] = definition
		return definition
	}

	fun appendMovementNode(
		player: ServerPlayer,
		questId: String,
		npcId: String,
		stage: String,
		name: String,
		pos: BlockPos,
	): QuestNpcDefinition? {
		val definition = find(questId, npcId) ?: return null
		val normalizedStage = QuestNpcDefinition.sanitizeId(stage, "stage")
		val normalizedName = QuestNpcDefinition.sanitizeId(name, "node_${nextMovementOrder(definition, normalizedStage)}")
		definition.movement.add(
			QuestNpcMovementStep().apply {
				this.stage = normalizedStage
				this.name = uniqueMovementName(definition, normalizedStage, normalizedName)
				this.dimension = player.level().dimension().location().toString()
				this.x = pos.x + 0.5
				this.y = pos.y.toDouble()
				this.z = pos.z + 0.5
				this.order = nextMovementOrder(definition, normalizedStage)
			}.normalize(),
		)
		save(definition)
		npcs[key(definition.questId, definition.npcId)] = definition
		return definition
	}

	fun clearMovementStage(questId: String, npcId: String, stage: String): Int? {
		val definition = find(questId, npcId) ?: return null
		val normalizedStage = QuestNpcDefinition.sanitizeId(stage, "")
		val before = definition.movement.size
		definition.movement.removeIf { it.stage == normalizedStage }
		val removed = before - definition.movement.size
		save(definition)
		npcs[key(definition.questId, definition.npcId)] = definition
		return removed
	}

	fun movementSummary(questId: String, npcId: String, stage: String): String? {
		val definition = find(questId, npcId) ?: return null
		val normalizedStage = QuestNpcDefinition.sanitizeId(stage, "")
		val steps = definition.movement
			.filter { it.stage == normalizedStage }
			.sortedWith(compareBy({ it.order }, { it.name }))
		if (steps.isEmpty()) {
			return "No path nodes for ${definition.questId}/${definition.npcId} at stage $normalizedStage."
		}

		return steps.joinToString("; ") { step ->
			"#${step.order} ${step.name} @ ${"%.1f".format(step.x)}, ${"%.1f".format(step.y)}, ${"%.1f".format(step.z)}"
		}
	}

	fun updateTextField(questId: String, npcId: String, field: String, value: String): QuestNpcDefinition? {
		val definition = find(questId, npcId) ?: return null
		when (field) {
			"personality" -> definition.personality = value
			"description" -> definition.description = value
			"style", "dialogueStyle" -> definition.dialogueStyle = value
			"fallback" -> definition.fixedFallbackLine = value
			"role" -> definition.role = value
			else -> return null
		}
		save(definition)
		npcs[key(definition.questId, definition.npcId)] = definition.normalize()
		return definition
	}

	fun saveFromEditor(server: MinecraftServer, definition: QuestNpcDefinition): QuestNpcDefinition {
		val normalized = definition.normalize()
		(findEntity(server, normalized) as? PersonEntity)?.setSkinName(normalized.skinName)
		save(normalized)
		npcs[key(normalized.questId, normalized.npcId)] = normalized
		return normalized
	}

	fun movementStepsForStage(questId: String, stage: String): List<Pair<QuestNpcDefinition, QuestNpcMovementStep>> {
		val normalizedQuest = QuestNpcDefinition.sanitizeId(questId, "default_quest")
		val normalizedStage = QuestNpcDefinition.sanitizeId(stage, "")
		return npcs.values
			.filter { it.questId == normalizedQuest || it.questId == SHARED_QUEST_ID || it.questId == GLOBAL_QUEST_ID }
			.flatMap { npc ->
				npc.movement
					.filter { it.stage == normalizedStage }
					.sortedWith(compareBy({ it.order }, { it.name }))
					.map { npc to it }
			}
	}

	fun prepareNpcMovement(server: MinecraftServer, definition: QuestNpcDefinition, step: QuestNpcMovementStep): Mob? {
		val entity = findEntity(server, definition) as? Mob ?: return null
		val level = entity.level()
		if (level.dimension().location().toString() != step.dimension) {
			return null
		}

		entity.setNoAi(false)
		entity.navigation.moveTo(step.x, step.y, step.z, step.speed)
		return entity
	}

	fun prepareNpcFollow(server: MinecraftServer, questId: String, npcId: String): Mob? {
		val definition = find(questId, npcId) ?: return null
		val entity = findEntity(server, definition) as? Mob ?: return null
		entity.setNoAi(false)
		return entity
	}

	fun isNpcNearAnchor(
		server: MinecraftServer,
		questId: String,
		npcId: String,
		placeId: String,
		anchorId: String,
		radiusBlocks: Double,
	): Boolean {
		val definition = find(questId, npcId) ?: return false
		val entity = findEntity(server, definition) ?: return false
		return PlaceRegistry.nearAnchor(
			entity.level().dimension().location().toString(),
			entity.x,
			entity.y,
			entity.z,
			placeId,
			anchorId,
			radiusBlocks,
		)
	}

	fun isNpcNearPlayer(
		server: MinecraftServer,
		questId: String,
		npcId: String,
		player: ServerPlayer,
		radiusBlocks: Double,
	): Boolean {
		val definition = find(questId, npcId) ?: return false
		val entity = findEntity(server, definition) ?: return false
		if (entity.level().dimension() != player.level().dimension()) {
			return false
		}

		return entity.distanceToSqr(player) <= radiusBlocks * radiusBlocks
	}

	fun spawn(server: MinecraftServer, definition: QuestNpcDefinition, replaceExisting: Boolean): Mob? {
		// Reusing the bound UUID avoids duplicate NPCs after reloads. Replacement is
		// reserved for explicit authoring moves or resets.
		val normalized = definition.normalize()
		if (replaceExisting) {
			findEntity(server, normalized)?.discard()
		}

		val level = server.allLevels.firstOrNull {
			it.dimension().location().toString() == normalized.dimension
		} ?: return null

		val entityType = entityType(normalized.entityType) ?: ModEntities.PERSON
		val entity = entityType.create(level) as? Mob ?: return null
		entity.moveTo(normalized.x, normalized.y, normalized.z, normalized.yaw, 0.0f)
		configureEntity(entity, normalized)
		level.addFreshEntity(entity)
		normalized.entityUuid = entity.uuid.toString()
		save(normalized)
		npcs[key(normalized.questId, normalized.npcId)] = normalized
		return entity
	}

	private fun returnToStart(server: MinecraftServer, definition: QuestNpcDefinition): Mob? {
		val normalized = definition.normalize()
		normalized.dimension = normalized.startDimension
		normalized.x = normalized.startX
		normalized.y = normalized.startY
		normalized.z = normalized.startZ
		normalized.yaw = normalized.startYaw
		val entity = spawn(server, normalized, replaceExisting = true) ?: return null
		save(normalized)
		npcs[key(normalized.questId, normalized.npcId)] = normalized
		return entity
	}

	fun findEntity(server: MinecraftServer, definition: QuestNpcDefinition): Entity? {
		val uuid = runCatching { UUID.fromString(definition.entityUuid) }.getOrNull() ?: return null
		return server.allLevels
			.asSequence()
			.mapNotNull { level -> level.getEntity(uuid) }
			.firstOrNull()
	}

	private fun configureEntity(entity: Mob, definition: QuestNpcDefinition) {
		entity.customName = Component.literal(definition.displayName)
		entity.isCustomNameVisible = true
		entity.isInvulnerable = true
		entity.setNoAi(true)
		entity.setPersistenceRequired()
		entity.addTag("quest_framework_npc")
		entity.addTag("qf_quest_${definition.questId}")
		entity.addTag("qf_npc_${definition.npcId}")
		(entity as? PersonEntity)?.setSkinName(definition.skinName)
	}

	private fun loadNpcFile(path: Path) {
		try {
			Files.newBufferedReader(path, StandardCharsets.UTF_8).use { reader ->
				val definition = (gson.fromJson(reader, QuestNpcDefinition::class.java) ?: QuestNpcDefinition()).normalize()
				npcs[key(definition.questId, definition.npcId)] = definition
			}
		} catch (exception: Exception) {
			QuestFramework.LOGGER.warn("Failed to load quest NPC at $path", exception)
		}
	}

	fun save(definition: QuestNpcDefinition) {
		val path = npcPath(definition)
		Files.createDirectories(path.parent)
		Files.newBufferedWriter(path, StandardCharsets.UTF_8).use { writer ->
			gson.toJson(definition.normalize(), writer)
			writer.write(System.lineSeparator())
		}
	}

	private fun npcPath(definition: QuestNpcDefinition): Path =
		ModConfig.questDirectory(definition.questId)
			.resolve("npcs")
			.resolve("${definition.npcId}.json")

	private fun nextMovementOrder(definition: QuestNpcDefinition, stage: String): Int =
		(definition.movement.filter { it.stage == stage }.maxOfOrNull { it.order } ?: -1) + 1

	private fun uniqueMovementName(definition: QuestNpcDefinition, stage: String, requestedName: String): String {
		val names = definition.movement
			.filter { it.stage == stage }
			.map { it.name }
			.toSet()
		if (requestedName !in names) {
			return requestedName
		}

		var suffix = 2
		while ("${requestedName}_$suffix" in names) {
			suffix += 1
		}
		return "${requestedName}_$suffix"
	}

	private fun setStartPosition(
		definition: QuestNpcDefinition,
		dimension: String,
		x: Double,
		y: Double,
		z: Double,
		yaw: Float,
	) {
		definition.hasStartPosition = true
		definition.startDimension = dimension
		definition.startX = x
		definition.startY = y
		definition.startZ = z
		definition.startYaw = yaw
	}

	private fun key(questId: String, npcId: String): String =
		"${QuestNpcDefinition.sanitizeId(questId, "default_quest")}:${QuestNpcDefinition.sanitizeId(npcId, "npc")}"

	private fun uniqueByNpcId(npcId: String): QuestNpcDefinition? {
		val normalizedNpc = QuestNpcDefinition.sanitizeId(npcId, "npc")
		val matches = npcs.values.filter { it.npcId == normalizedNpc }
		return matches.singleOrNull()
	}

	private fun entityType(id: String): EntityType<*>? {
		val location = ResourceLocation.tryParse(id) ?: return null
		return BuiltInRegistries.ENTITY_TYPE.getOptional(location).orElse(null)
	}

	private const val SHARED_QUEST_ID = "shared"
	private const val GLOBAL_QUEST_ID = "global"
}

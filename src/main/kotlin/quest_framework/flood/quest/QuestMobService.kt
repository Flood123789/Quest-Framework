package quest_framework.flood.quest

import net.minecraft.ChatFormatting
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Mob
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import quest_framework.flood.QuestFramework
import quest_framework.flood.item.QuestItemService
import quest_framework.flood.place.PlaceRegistry
import java.util.UUID

object QuestMobService {
	private const val QUEST_MOB_TAG = "quest_framework_mob"
	private const val QUEST_TAG_PREFIX = "qf_quest_"
	private const val MOB_TAG_PREFIX = "qf_mob_"
	private const val PLAYER_TAG_PREFIX = "qf_player_"

	fun onStageEntered(server: MinecraftServer, quest: QuestDefinition, stage: QuestStage, playerId: UUID) {
		stage.spawns.forEach { spawn ->
			val spawned = spawn(server, quest, spawn, playerId)
			if (spawned > 0) {
				QuestFramework.LOGGER.info("Spawned $spawned quest mob(s) for ${quest.id}/${spawn.id}")
			}
		}
	}

	fun dropQuestMobLoot(player: ServerPlayer, killed: Mob, quest: QuestDefinition, stage: QuestStage) {
		val mobId = mobId(killed) ?: return
		if (!isQuestMobForPlayer(killed, quest.id, player.uuid)) {
			return
		}

		val spawn = stage.spawns.firstOrNull { it.id == mobId } ?: return
		spawn.drops.forEach { drop ->
			if (killed.random.nextDouble() > drop.chance) {
				return@forEach
			}

			val item = quest.item(drop.item) ?: return@forEach
			val stack = QuestItemService.createStack(quest.id, item, drop.count)
			killed.level().addFreshEntity(ItemEntity(killed.level(), killed.x, killed.y + 0.25, killed.z, stack))
		}
	}

	fun despawnQuestMobs(server: MinecraftServer, questId: String, playerId: UUID? = null): Int {
		val normalizedQuest = QuestDefinition.sanitizeId(questId, "")
		var removed = 0
		server.allLevels.forEach { level ->
			level.allEntities
				.filterIsInstance<Mob>()
				.filter { QUEST_MOB_TAG in it.tags }
				.filter { "${QUEST_TAG_PREFIX}$normalizedQuest" in it.tags }
				.filter { playerId == null || ownerTag(playerId) in it.tags }
				.toList()
				.forEach { mob ->
					mob.discard()
					removed += 1
				}
		}
		return removed
	}

	fun isQuestMobForPlayer(mob: Mob, questId: String, playerId: UUID): Boolean {
		val normalizedQuest = QuestDefinition.sanitizeId(questId, "")
		return QUEST_MOB_TAG in mob.tags &&
			"${QUEST_TAG_PREFIX}$normalizedQuest" in mob.tags &&
			ownerTag(playerId) in mob.tags
	}

	fun mobId(mob: Mob): String? =
		mob.tags
			.firstOrNull { it.startsWith(MOB_TAG_PREFIX) }
			?.removePrefix(MOB_TAG_PREFIX)
			?.takeIf { it.isNotBlank() }

	private fun spawn(
		server: MinecraftServer,
		quest: QuestDefinition,
		spawn: QuestMobSpawn,
		playerId: UUID,
	): Int {
		val anchor = PlaceRegistry.anchorPosition(spawn.place, spawn.anchor)
		if (anchor == null) {
			QuestFramework.LOGGER.warn("Quest mob spawn ${quest.id}/${spawn.id} is missing place anchor ${spawn.place}.${spawn.anchor}")
			return 0
		}

		val level = server.allLevels.firstOrNull { it.dimension().location().toString() == anchor.dimension }
			?: return 0
		val entityType = BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.tryParse(spawn.entityType) ?: return 0).orElse(null)
			?: return 0

		var spawned = 0
		repeat(spawn.count) {
			val entity = entityType.create(level) as? Mob ?: return@repeat
			val x = anchor.x + 0.5 + spread(level, spawn.radius)
			val z = anchor.z + 0.5 + spread(level, spawn.radius)
			entity.moveTo(x, anchor.y + 1.0, z, level.random.nextFloat() * 360.0f, 0.0f)
			if (spawn.displayName.isNotBlank()) {
				entity.customName = Component.literal(spawn.displayName).withStyle(ChatFormatting.RED)
				entity.isCustomNameVisible = true
			}
			entity.setPersistenceRequired()
			entity.addTag(QUEST_MOB_TAG)
			entity.addTag("${QUEST_TAG_PREFIX}${quest.id}")
			entity.addTag("${MOB_TAG_PREFIX}${spawn.id}")
			entity.addTag(ownerTag(playerId))
			level.addFreshEntity(entity)
			spawned += 1
		}
		return spawned
	}

	private fun spread(level: ServerLevel, radius: Double): Double {
		if (radius <= 0.0) {
			return 0.0
		}
		return (level.random.nextDouble() * 2.0 - 1.0) * radius
	}

	private fun ownerTag(playerId: UUID): String =
		"$PLAYER_TAG_PREFIX$playerId"
}

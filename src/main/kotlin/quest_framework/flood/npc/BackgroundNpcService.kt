package quest_framework.flood.npc

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.Mob
import net.minecraft.world.entity.MobSpawnType
import quest_framework.flood.QuestFramework
import quest_framework.flood.config.ModConfig
import quest_framework.flood.llm.AiChatClient
import quest_framework.flood.llm.AiMessage
import quest_framework.flood.place.PlaceRegistry
import quest_framework.flood.registry.ModEntities
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * Persists ambient NPC clusters, spawns/despawns their live entities with quest
 * lifecycle events, and provides lightweight shared dialogue and wandering.
 */
object BackgroundNpcService {
	private val gson: Gson = GsonBuilder().setPrettyPrinting().create()
	private val clusters = mutableMapOf<String, BackgroundNpcCluster>()
	private val activeInstances = ConcurrentHashMap<UUID, BackgroundNpcInstance>()
	private val sharedClusterMemory = ConcurrentHashMap<String, MutableList<String>>()

	fun register() {
		ServerTickEvents.END_SERVER_TICK.register { server ->
			tickBackgroundNpcs(server)
		}
		reload()
	}

	fun reload() {
		clusters.clear()
		val dir = ModConfig.configDirectory.resolve("background_npcs")
		if (Files.notExists(dir)) {
			Files.createDirectories(dir)
			return
		}
		Files.walk(dir).use { paths ->
			paths.filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".json") }
				.forEach { path ->
					runCatching {
						Files.newBufferedReader(path, StandardCharsets.UTF_8).use { reader ->
							val cluster = gson.fromJson(reader, BackgroundNpcCluster::class.java)?.normalize()
							if (cluster != null) {
								clusters[cluster.clusterId] = cluster
							}
						}
					}
				}
		}
	}

	fun saveCluster(cluster: BackgroundNpcCluster): BackgroundNpcCluster {
		val normalized = cluster.normalize()
		val dir = ModConfig.configDirectory.resolve("background_npcs")
		Files.createDirectories(dir)
		val file = dir.resolve("${normalized.clusterId}.json")
		Files.newBufferedWriter(file, StandardCharsets.UTF_8).use { writer ->
			gson.toJson(normalized, writer)
			writer.write(System.lineSeparator())
		}
		clusters[normalized.clusterId] = normalized
		return normalized
	}

	fun findCluster(clusterId: String): BackgroundNpcCluster? = clusters[clusterId]
	fun allClusters(): List<BackgroundNpcCluster> = clusters.values.toList()
	fun findInstanceByUuid(uuid: UUID): BackgroundNpcInstance? = activeInstances[uuid]

	fun onQuestStart(server: MinecraftServer, questId: String) {
		clusters.values.filter { it.questId.equals(questId, ignoreCase = true) || it.questId == "global" }
			.forEach { cluster ->
				spawnCluster(server, cluster)
			}
	}

	fun onQuestComplete(server: MinecraftServer, questId: String) {
		clusters.values.filter { it.questId.equals(questId, ignoreCase = true) && it.despawnOnQuestComplete }
			.forEach { cluster ->
				despawnCluster(server, cluster.clusterId)
			}
	}

	fun despawnCluster(server: MinecraftServer, clusterId: String) {
		val iterator = activeInstances.iterator()
		while (iterator.hasNext()) {
			val entry = iterator.next()
			if (entry.value.clusterId == clusterId) {
				val mob = findMob(server, entry.key)
				mob?.discard()
				iterator.remove()
			}
		}
		sharedClusterMemory.remove(clusterId)
	}

	fun spawnCluster(server: MinecraftServer, cluster: BackgroundNpcCluster): Int {
		despawnCluster(server, cluster.clusterId)
		val level = findLevel(server, cluster.dimension) ?: return 0
		var spawnedCount = 0

		for (i in 1..cluster.count) {
			val pos = findValidSpawnPosition(level, cluster) ?: continue
			val character = generateCharacter(cluster, i)
			val entityTypeLoc = ResourceLocation.tryParse(cluster.entityType) ?: QuestFramework.id("person")
			val entityType = BuiltInRegistries.ENTITY_TYPE.getOptional(entityTypeLoc).orElse(ModEntities.PERSON)
			val mob = entityType.create(level) as? Mob ?: continue
			mob.setPos(pos.x + 0.5, pos.y.toDouble(), pos.z + 0.5)
			mob.customName = Component.literal(character.name)
			mob.isCustomNameVisible = true
			mob.setPersistenceRequired()
			(mob as? PersonEntity)?.setSkinName(character.skinName)

			level.addFreshEntity(mob)
			activeInstances[mob.uuid] = BackgroundNpcInstance(
				entityUuid = mob.uuid,
				clusterId = cluster.clusterId,
				character = character,
				homeX = pos.x + 0.5,
				homeY = pos.y.toDouble(),
				homeZ = pos.z + 0.5,
			)
			spawnedCount++
		}
		return spawnedCount
	}

	private fun generateCharacter(cluster: BackgroundNpcCluster, index: Int): BackgroundNpcCharacter {
		val names = listOf("Alden", "Bess", "Caleb", "Dorothy", "Edmund", "Fiona", "Giles", "Hilda", "Isaac", "Jocelyn", "Kornel", "Lydia")
		val roles = listOf("Local Townsfolk", "Market Vendor", "Guard", "Traveler", "Bank Patron", "Inn Visitor")
		val name = names[(index - 1) % names.size]
		val role = roles[(index - 1) % roles.size]
		return BackgroundNpcCharacter(
			name = name,
			role = role,
			personality = "${cluster.clusterPrompt} Speaks naturally as a $role.",
			skinName = PersonSkinNames.random(),
		)
	}

	private fun isForbidden(level: ServerLevel, pos: BlockPos, forbiddenPlaces: List<String>): Boolean {
		if (forbiddenPlaces.isEmpty()) return false
		val dim = level.dimension().location().toString()
		return forbiddenPlaces.any { placeId ->
			PlaceRegistry.contains(dim, pos, placeId)
		}
	}

	private fun findValidSpawnPosition(level: ServerLevel, cluster: BackgroundNpcCluster): BlockPos? {
		for (attempt in 0 until 15) {
			val angle = Random.nextDouble() * 2 * Math.PI
			val dist = Random.nextDouble() * cluster.radius
			val x = (cluster.centerX + Math.cos(angle) * dist).toInt()
			val z = (cluster.centerZ + Math.sin(angle) * dist).toInt()
			val y = cluster.centerY.toInt()
			val pos = BlockPos(x, y, z)
			if (!isForbidden(level, pos, cluster.forbiddenPlaces)) {
				return pos
			}
		}
		return BlockPos(cluster.centerX.toInt(), cluster.centerY.toInt(), cluster.centerZ.toInt())
	}

	fun reply(
		instance: BackgroundNpcInstance,
		player: ServerPlayer,
		message: String,
	): CompletableFuture<String> {
		val cluster = clusters[instance.clusterId] ?: return CompletableFuture.completedFuture("Hello there.")
		val memoryList = sharedClusterMemory.computeIfAbsent(instance.clusterId) { mutableListOf() }
		val recentGossip = memoryList.takeLast(8).joinToString("\n")

		val messages = listOf(
			AiMessage(
				"system",
				"""
				You are ${instance.character.name}, a ${instance.character.role}.
				Cluster Context: ${cluster.clusterPrompt}
				Recent Shared Town Memory/Gossip:
				$recentGossip
				Keep your reply concise: 1 to 2 short sentences in character.
				Do not mention AI, prompts, or game mechanics.
				""".trimIndent(),
			),
			AiMessage("user", "${player.scoreboardName} says: $message"),
		)

		return AiChatClient.complete(messages)
			.thenApply { reply ->
				val spoken = reply.content.trim().ifBlank { cannedFallback(cluster) }
				rememberShared(instance.clusterId, "${player.scoreboardName} to ${instance.character.name}: $message | Reply: $spoken")
				spoken
			}
			.exceptionally {
				val fallback = cannedFallback(cluster)
				rememberShared(instance.clusterId, "${player.scoreboardName} to ${instance.character.name}: $message | Reply: $fallback")
				fallback
			}
	}

	private fun cannedFallback(cluster: BackgroundNpcCluster): String {
		val list = cluster.cannedDialogue
		if (list.isEmpty()) return "Fine day in town."
		return list[Random.nextInt(list.size)]
	}

	private fun rememberShared(clusterId: String, line: String) {
		val list = sharedClusterMemory.computeIfAbsent(clusterId) { mutableListOf() }
		list.add(line)
		while (list.size > 20) {
			list.removeAt(0)
		}
	}

	private fun tickBackgroundNpcs(server: MinecraftServer) {
		val iterator = activeInstances.iterator()
		while (iterator.hasNext()) {
			val entry = iterator.next()
			val instance = entry.value
			val cluster = clusters[instance.clusterId]
			val mob = findMob(server, instance.entityUuid)
			if (mob == null || !mob.isAlive || cluster == null) {
				if (mob?.isAlive != true) {
					iterator.remove()
				}
				continue
			}

			if (cluster.lookAtPlayer) {
				val player = mob.level().getNearestPlayer(mob, 8.0)
				if (player != null) {
					mob.lookControl.setLookAt(player, 10.0f, mob.maxHeadXRot.toFloat())
				}
			}

			if (mob.navigation.isDone && server.tickCount % 100 == 0) {
				val level = mob.level() as? ServerLevel ?: continue
				val target = pickWanderTarget(level, cluster, instance)
				if (target != null && !isForbidden(level, target, cluster.forbiddenPlaces)) {
					mob.navigation.moveTo(target.x.toDouble() + 0.5, target.y.toDouble(), target.z.toDouble() + 0.5, 0.65)
				}
			}
		}
	}

	private fun pickWanderTarget(level: ServerLevel, cluster: BackgroundNpcCluster, instance: BackgroundNpcInstance): BlockPos? {
		if (cluster.allowedPlaces.isNotEmpty() && Random.nextBoolean()) {
			val placeId = cluster.allowedPlaces.random()
			val place = PlaceRegistry.find(placeId)
			if (place != null) {
				val min = place.bounds.normalize().min
				val max = place.bounds.normalize().max
				val x = Random.nextInt(minOf(min[0], max[0]), maxOf(min[0], max[0]) + 1)
				val z = Random.nextInt(minOf(min[2], max[2]), maxOf(min[2], max[2]) + 1)
				val y = min[1]
				val pos = BlockPos(x, y, z)
				if (!isForbidden(level, pos, cluster.forbiddenPlaces)) {
					return pos
				}
			}
		}
		val angle = Random.nextDouble() * 2 * Math.PI
		val dist = Random.nextDouble() * cluster.radius
		val x = (instance.homeX + Math.cos(angle) * dist).toInt()
		val z = (instance.homeZ + Math.sin(angle) * dist).toInt()
		return BlockPos(x, instance.homeY.toInt(), z)
	}

	private fun findLevel(server: MinecraftServer, dimension: String): ServerLevel? =
		server.allLevels.firstOrNull { it.dimension().location().toString() == dimension }

	private fun findMob(server: MinecraftServer, uuid: UUID): Mob? =
		server.allLevels.asSequence().mapNotNull { it.getEntity(uuid) as? Mob }.firstOrNull()
}

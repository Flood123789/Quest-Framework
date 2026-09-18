package quest_framework.flood.editor

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import quest_framework.flood.QuestFramework
import quest_framework.flood.admin.WandSelections
import quest_framework.flood.config.ModConfig
import quest_framework.flood.item.QuestItemContainerReference
import quest_framework.flood.item.QuestItemContainerRegistry
import quest_framework.flood.item.QuestItemDefinition
import quest_framework.flood.llm.AiChatClient
import quest_framework.flood.llm.AiMessage
import quest_framework.flood.llm.AiReply
import quest_framework.flood.npc.QuestNpcDefinition
import quest_framework.flood.npc.QuestNpcRegistry
import quest_framework.flood.npc.PersonSkinNames
import quest_framework.flood.place.PlaceDefinition
import quest_framework.flood.place.PlaceRegistry
import quest_framework.flood.quest.QuestDefinition
import quest_framework.flood.quest.QuestMobSpawn
import quest_framework.flood.quest.QuestRegistry
import quest_framework.flood.quest.QuestValidator
import quest_framework.flood.texture.QuestTextureService

/**
 * Server-authoritative networking and application layer for the quest editor.
 *
 * Packet handlers verify operator permission, parse client proposals, then use
 * the normal registries/services to save. A fresh snapshot is sent afterward,
 * so the editor never treats its local mutable copy as authoritative.
 */
object QuestEditorNetworking {
	val EDITOR_SYNC: ResourceLocation = QuestFramework.id("editor_sync")
	val EDITOR_REQUEST_SYNC: ResourceLocation = QuestFramework.id("editor_request_sync")
	val EDITOR_SAVE: ResourceLocation = QuestFramework.id("editor_save")
	val EDITOR_PREVIEW_QUEST: ResourceLocation = QuestFramework.id("editor_preview_quest")
	val EDITOR_DRAFT_PREVIEW: ResourceLocation = QuestFramework.id("editor_draft_preview")
	val EDITOR_GENERATE_QUEST: ResourceLocation = QuestFramework.id("editor_generate_quest")
	val EDITOR_REROLL_TEXTURE: ResourceLocation = QuestFramework.id("editor_reroll_texture")
	val EDITOR_CYCLE_TEXTURE: ResourceLocation = QuestFramework.id("editor_cycle_texture")
	val EDITOR_UPLOAD_TEXTURE: ResourceLocation = QuestFramework.id("editor_upload_texture")
	val EDITOR_DELETE_QUEST: ResourceLocation = QuestFramework.id("editor_delete_quest")
	val EDITOR_IMPORT_ITEM: ResourceLocation = QuestFramework.id("editor_import_item")

	const val SAVE_KIND_QUEST = "quest"
	const val SAVE_KIND_PLACE = "place"
	const val SAVE_KIND_NPC = "npc"
	const val SAVE_KIND_CONTAINER = "container"

	private const val MAX_PACKET_CHARS = 1_048_576
	private val movementObjectiveTypes = setOf("npc_follow_player", "escort_npc", "follow_npc")
	private val objectivePlaceTypes = setOf("enter_place", "visit_anchor", "escort_npc")
	private val objectiveAnchorTypes = setOf("visit_anchor", "escort_npc")
	private val interactionTypesWithoutLocation = setOf("swing", "swing_hand", "fake_interact")

	private val gson: Gson = GsonBuilder()
		.setPrettyPrinting()
		.disableHtmlEscaping()
		.create()

	fun registerServer() {
		// Each receiver copies packet data immediately, then schedules mutations on
		// the server thread as required by Minecraft's world/state APIs.
		ServerPlayNetworking.registerGlobalReceiver(EDITOR_REQUEST_SYNC) { server, player, _, _, _ ->
			server.execute {
				if (canEdit(player)) {
					sendSnapshot(player, "Editor refreshed.")
				}
			}
		}

		ServerPlayNetworking.registerGlobalReceiver(EDITOR_SAVE) { server, player, _, buf, _ ->
			val kind = buf.readUtf(MAX_PACKET_CHARS)
			val json = buf.readUtf(MAX_PACKET_CHARS)
			server.execute {
				if (!canEdit(player)) {
					player.sendSystemMessage(Component.literal("You need operator permissions to use the quest editor."))
					return@execute
				}

				val status = save(player, kind, json)
				sendSnapshot(player, status)
			}
		}

		ServerPlayNetworking.registerGlobalReceiver(EDITOR_PREVIEW_QUEST) { server, player, _, buf, _ ->
			val json = buf.readUtf(MAX_PACKET_CHARS)
			server.execute {
				if (!canEdit(player)) {
					player.sendSystemMessage(Component.literal("You need operator permissions to use the quest editor."))
					return@execute
				}
				val request = (gson.fromJson(json, QuestEditorDraftRequest::class.java) ?: QuestEditorDraftRequest())
				previewDraft(player, request)
			}
		}

		ServerPlayNetworking.registerGlobalReceiver(EDITOR_GENERATE_QUEST) { server, player, _, buf, _ ->
			val json = buf.readUtf(MAX_PACKET_CHARS)
			server.execute {
				if (!canEdit(player)) {
					player.sendSystemMessage(Component.literal("You need operator permissions to use the quest editor."))
					return@execute
				}
				val request = (gson.fromJson(json, QuestEditorDraftRequest::class.java) ?: QuestEditorDraftRequest())
				generateDraft(player, request)
			}
		}

		ServerPlayNetworking.registerGlobalReceiver(EDITOR_REROLL_TEXTURE) { server, player, _, buf, _ ->
			val questId = buf.readUtf(MAX_PACKET_CHARS)
			val itemId = buf.readUtf(MAX_PACKET_CHARS)
			val prompt = buf.readUtf(MAX_PACKET_CHARS)
			val reference = buf.readByteArray(65536)
			val iconReferences = mutableMapOf<String, ByteArray>()
			val iconReferenceCount = runCatching { buf.readVarInt() }.getOrDefault(0).coerceIn(0, 32)
			repeat(iconReferenceCount) {
				val referenceItemId = buf.readUtf(MAX_PACKET_CHARS)
				val referenceBytes = buf.readByteArray(65536)
				if (referenceItemId.isNotBlank() && referenceBytes.isNotEmpty()) {
					iconReferences[referenceItemId] = referenceBytes
				}
			}
			server.execute {
				if (!canEdit(player)) {
					player.sendSystemMessage(Component.literal("You need operator permissions to use the quest editor."))
					return@execute
				}

				QuestRegistry.reload()
				val quest = QuestRegistry.find(questId)
				val item = quest?.item(itemId)
				if (quest == null || item == null) {
					sendSnapshot(player, "Cannot generate texture: item $questId/$itemId is not saved yet. Save the quest first.")
					return@execute
				}
				if (prompt.isNotBlank() && prompt.trim() != item.texturePrompt) {
					item.texturePrompt = prompt.trim()
					QuestRegistry.save(quest)
				}
				QuestTextureService.generate(
					server,
					player,
					quest,
					item,
					referenceImage = reference.takeIf { it.isNotEmpty() },
					iconReferenceImages = iconReferences,
				) { status ->
					sendSnapshot(player, status)
				}
			}
		}

		ServerPlayNetworking.registerGlobalReceiver(EDITOR_CYCLE_TEXTURE) { server, player, _, buf, _ ->
			val questId = buf.readUtf(MAX_PACKET_CHARS)
			val itemId = buf.readUtf(MAX_PACKET_CHARS)
			val direction = buf.readVarInt()
			server.execute {
				if (!canEdit(player)) {
					player.sendSystemMessage(Component.literal("You need operator permissions to use the quest editor."))
					return@execute
				}
				QuestRegistry.reload()
				QuestTextureService.cycleVersion(server, questId, itemId, direction) { status ->
					sendSnapshot(player, status)
				}
			}
		}

		ServerPlayNetworking.registerGlobalReceiver(EDITOR_DELETE_QUEST) { server, player, _, buf, _ ->
			val questId = buf.readUtf(MAX_PACKET_CHARS)
			server.execute {
				if (!canEdit(player)) {
					player.sendSystemMessage(Component.literal("You need operator permissions to use the quest editor."))
					return@execute
				}
				val deleted = QuestRegistry.delete(questId)
				QuestRegistry.reload()
				sendSnapshot(player, if (deleted) "Deleted quest $questId." else "Quest $questId was not found.")
			}
		}

		ServerPlayNetworking.registerGlobalReceiver(EDITOR_IMPORT_ITEM) { server, player, _, buf, _ ->
			val targetQuestId = buf.readUtf(MAX_PACKET_CHARS)
			val sourceQuestId = buf.readUtf(MAX_PACKET_CHARS)
			val sourceItemId = buf.readUtf(MAX_PACKET_CHARS)
			server.execute {
				if (!canEdit(player)) {
					player.sendSystemMessage(Component.literal("You need operator permissions to use the quest editor."))
					return@execute
				}
				val status = importItem(server, targetQuestId, sourceQuestId, sourceItemId)
				sendSnapshot(player, status)
			}
		}

		ServerPlayNetworking.registerGlobalReceiver(EDITOR_UPLOAD_TEXTURE) { server, player, _, buf, _ ->
			val questId = buf.readUtf(MAX_PACKET_CHARS)
			val itemId = buf.readUtf(MAX_PACKET_CHARS)
			val sheet = buf.readBoolean()
			val png = buf.readByteArray(65536)
			server.execute {
				if (!canEdit(player)) {
					player.sendSystemMessage(Component.literal("You need operator permissions to use the quest editor."))
					return@execute
				}
				QuestRegistry.reload()
				QuestTextureService.applyManualTexture(server, questId, itemId, png, sheet) { status ->
					sendSnapshot(player, status)
				}
			}
		}
	}

	// ---- AI-assisted preview and full-draft workflow ----
	fun generateDraft(player: ServerPlayer, request: QuestEditorDraftRequest, notifyInChat: Boolean = false) {
		val server = player.server
		player.sendSystemMessage(Component.literal("Generating quest draft with AI..."))
		generateQuest(request).whenComplete { quest, error ->
			server.execute {
				if (error != null) {
					QuestFramework.LOGGER.warn("Quest editor AI generation failed", error)
					val cause = (error as? java.util.concurrent.CompletionException)?.cause ?: error
					val status = "AI generation failed: ${cause.message ?: cause.javaClass.simpleName}."
					if (notifyInChat) {
						player.sendSystemMessage(Component.literal(status))
					}
					sendSnapshot(player, status)
					return@execute
				}
				val generated = quest.normalize()
				generated.npcs.forEach { npc ->
					if (npc.questId.isBlank() || npc.questId == "default_quest") {
						npc.questId = generated.id
					}
				}
				val saved = QuestRegistry.save(generated)
				saved.npcs.forEach { npc ->
					if (npc.questId.isBlank() || npc.questId == "default_quest") {
						npc.questId = saved.id
					}
					if (npc.entityType == "quest-framework:person" && npc.skinName.isBlank()) {
						npc.skinName = PersonSkinNames.random()
					}
					QuestNpcRegistry.saveFromEditor(server, npc.normalize())
				}
				val textureCount = QuestTextureService.generateForDraftQuest(server, player, saved) { textureStatus ->
					sendSnapshot(player, textureStatus)
				}
				val textureNote = if (textureCount > 0) " Generating $textureCount item texture(s) in the background." else ""
				val status = "Generated quest ${saved.id}. Check setup list for places and anchors.$textureNote"
				if (notifyInChat) {
					player.sendSystemMessage(Component.literal(status))
				}
				sendSnapshot(player, status)
			}
		}
	}

	private fun previewDraft(player: ServerPlayer, request: QuestEditorDraftRequest) {
		val server = player.server
		player.sendSystemMessage(Component.literal("Generating random quest idea with AI..."))
		generateQuestPreview(request).whenComplete { preview, error ->
			server.execute {
				if (error != null) {
					QuestFramework.LOGGER.warn("Quest editor AI preview failed", error)
					val cause = (error as? java.util.concurrent.CompletionException)?.cause ?: error
					sendDraftPreview(player, QuestEditorDraftPreview(), "AI preview failed: ${cause.message ?: cause.javaClass.simpleName}.")
					return@execute
				}
				val normalized = preview.normalize()
				val label = normalized.title.ifBlank { normalized.summary.ifBlank { "random quest idea" } }
				sendDraftPreview(player, normalized, "Preview ready: $label")
			}
		}
	}

	private fun sendDraftPreview(player: ServerPlayer, preview: QuestEditorDraftPreview, status: String) {
		val buf = PacketByteBufs.create()
		buf.writeUtf(gson.toJson(preview), MAX_PACKET_CHARS)
		buf.writeUtf(status, MAX_PACKET_CHARS)
		ServerPlayNetworking.send(player, EDITOR_DRAFT_PREVIEW, buf)
	}

	// ---- Authoritative snapshot and save operations ----
	fun openEditor(player: ServerPlayer) {
		if (!canEdit(player)) {
			player.sendSystemMessage(Component.literal("You need operator permissions to use the quest editor."))
			return
		}
		sendSnapshot(player, "Editor opened.")
	}

	private fun canEdit(player: ServerPlayer): Boolean =
		player.server.playerList.isOp(player.gameProfile)

	private fun sendSnapshot(player: ServerPlayer, status: String) {
		val payload = gson.toJson(snapshot(player))
		val buf = PacketByteBufs.create()
		buf.writeUtf(payload, MAX_PACKET_CHARS)
		buf.writeUtf(status, MAX_PACKET_CHARS)
		ServerPlayNetworking.send(player, EDITOR_SYNC, buf)
	}

	private fun snapshot(player: ServerPlayer): QuestEditorSnapshot {
		ModConfig.reload()
		PlaceRegistry.reload()
		QuestNpcRegistry.reload()
		QuestRegistry.reload()

		val quests = QuestRegistry.all().map { it.normalize() }.toMutableList()
		return QuestEditorSnapshot().apply {
			this.quests = quests
			places = PlaceRegistry.all().map { it.normalize() }.toMutableList()
			npcs = QuestNpcRegistry.all().map { it.normalize() }.toMutableList()
			containers = QuestItemContainerRegistry.all(player.server).toMutableList()
			selection = QuestEditorWandSelection.from(WandSelections.state(player))
			validationReports = quests.map { QuestEditorValidationReport.from(QuestValidator.validate(it)) }.toMutableList()
			setupTasks = buildSetupTasks(quests)
		}
	}

	private fun save(player: ServerPlayer, kind: String, json: String): String =
		try {
			when (kind) {
				SAVE_KIND_QUEST -> {
					val quest = (gson.fromJson(json, QuestDefinition::class.java) ?: QuestDefinition()).normalize()
					QuestRegistry.save(quest)
					"Saved quest ${quest.id}."
				}
				SAVE_KIND_PLACE -> {
					val place = (gson.fromJson(json, PlaceDefinition::class.java) ?: PlaceDefinition()).normalize()
					PlaceRegistry.save(place)
					"Saved place ${place.id}."
				}
				SAVE_KIND_NPC -> {
					val npc = (gson.fromJson(json, QuestNpcDefinition::class.java) ?: QuestNpcDefinition()).normalize()
					QuestNpcRegistry.saveFromEditor(player.server, npc)
					"Saved NPC ${npc.questId}/${npc.npcId}."
				}
				SAVE_KIND_CONTAINER -> {
					val container = (gson.fromJson(json, QuestItemContainerReference::class.java) ?: QuestItemContainerReference()).normalize()
					QuestItemContainerRegistry.track(
						player.server,
						container.questId,
						container.itemId,
						container.count,
						container.dimension,
						container.pos(),
					)
					"Tracked quest container ${container.questId}/${container.itemId} x${container.count}."
				}
				else -> "Unknown editor save kind: $kind."
			}
		} catch (exception: Exception) {
			QuestFramework.LOGGER.warn("Quest editor save failed for kind $kind", exception)
			"Save failed: ${exception.message ?: exception.javaClass.simpleName}."
		}

	private fun importItem(server: MinecraftServer, targetQuestId: String, sourceQuestId: String, sourceItemId: String): String {
		return try {
			QuestRegistry.reload()
			val target = QuestRegistry.find(targetQuestId)
				?: return "Import failed: target quest $targetQuestId was not found."
			val source = QuestRegistry.find(sourceQuestId)
				?: return "Import failed: source quest $sourceQuestId was not found."
			val sourceItem = source.item(sourceItemId)
				?: return "Import failed: item $sourceQuestId/$sourceItemId was not found."
			val copy = (gson.fromJson(gson.toJson(sourceItem), QuestItemDefinition::class.java) ?: QuestItemDefinition()).normalize()
			val originalId = copy.id
			copy.id = uniqueItemId(originalId, target.items.map { it.id }.toSet())
			copy.textureVersion = 0
			copy.activeTextureVersion = 0
			target.items.add(copy.normalize())
			QuestRegistry.save(target)
			val copiedTextureVersion = QuestTextureService.copyActiveTextures(server, source.id, sourceItem.id, target.id, copy.id)
			if (copiedTextureVersion > 0) {
				QuestRegistry.reload()
			}
			val suffix = if (copy.id == originalId) "" else " as ${copy.id}"
			if (copiedTextureVersion > 0) {
				"Imported item ${source.id}/${sourceItem.id}$suffix with texture."
			} else {
				"Imported item ${source.id}/${sourceItem.id}$suffix. No saved texture was found to copy."
			}
		} catch (exception: Exception) {
			QuestFramework.LOGGER.warn("Quest editor item import failed", exception)
			"Import failed: ${exception.message ?: exception.javaClass.simpleName}."
		}
	}

	private fun uniqueItemId(base: String, existing: Set<String>): String {
		val normalized = QuestDefinition.sanitizeId(base, "item")
		if (normalized !in existing) {
			return normalized
		}
		var index = 2
		while ("${normalized}_$index" in existing) {
			index += 1
		}
		return "${normalized}_$index"
	}

	// ---- Derived authoring checklist ----
	private fun buildSetupTasks(quests: List<QuestDefinition>): MutableList<QuestEditorSetupTask> {
		val tasks = mutableListOf<QuestEditorSetupTask>()
		val keys = mutableSetOf<String>()

		fun add(questId: String, category: String, id: String, detail: String) {
			val normalizedId = id.ifBlank { detail }
			val key = "$questId|$category|$normalizedId|$detail"
			if (!keys.add(key)) {
				return
			}
			tasks.add(
				QuestEditorSetupTask().apply {
					this.questId = questId
					this.category = category
					this.id = normalizedId
					this.detail = detail
				},
			)
		}

		fun addPlaceAnchor(
			questId: String,
			placeId: String,
			anchorId: String,
			path: String,
			placeRequired: Boolean,
			anchorRequired: Boolean,
		) {
			if (placeId.isBlank()) {
				if (placeRequired || anchorRequired) {
					val target = if (anchorRequired) "place and anchor" else "place"
					add(questId, "Location", path, "Choose a $target for $path.")
				}
				return
			}

			val place = PlaceRegistry.find(placeId)
			if (place == null) {
				add(questId, "Place", placeId, "Create place '$placeId' for $path.")
				return
			}

			if (anchorRequired && anchorId.isBlank()) {
				add(questId, "Anchor", "$placeId.<anchor>", "Add an anchor in '$placeId' for $path.")
				return
			}

			if (anchorId.isNotBlank() && anchorId !in place.anchors) {
				add(questId, "Anchor", "$placeId.$anchorId", "Add anchor '$anchorId' inside place '$placeId' for $path.")
			}
		}

		quests.forEach { quest ->
			val questId = quest.id
			val sourceItems = quest.stages
				.flatMap { stage ->
					stage.rewards
						.filter { it.type == "give_item" }
						.map { it.item } +
						stage.spawns.flatMap { spawn -> spawn.drops.map { it.item } }
				}
				.filter { it.isNotBlank() }
				.toSet()

			quest.items.forEach { item ->
				addPlaceAnchor(
					questId,
					item.targetPlace,
					item.targetAnchor,
					"item ${item.id}",
					placeRequired = false,
					anchorRequired = item.targetPlace.isNotBlank(),
				)
			}

			quest.stages.forEach { stage ->
				stage.objectives.forEach { objective ->
					val path = "stage ${stage.id} objective ${objective.id}"
					addPlaceAnchor(
						questId,
						objective.place,
						objective.anchor,
						path,
						placeRequired = objective.type in objectivePlaceTypes || objective.place.isNotBlank() || objective.anchor.isNotBlank(),
						anchorRequired = objective.type in objectiveAnchorTypes || objective.anchor.isNotBlank(),
					)
					if (objective.npc.isNotBlank()) {
						val npc = QuestNpcRegistry.find(questId, objective.npc)
						if (npc == null) {
							add(questId, "NPC", objective.npc, "Create NPC '${objective.npc}' for $path.")
						} else if (npc.entityUuid.isBlank()) {
							add(questId, "NPC", objective.npc, "Place, spawn, or adopt NPC '${objective.npc}' in the NPC tab.")
						}
						if (objective.type in movementObjectiveTypes && npc?.movement?.none { it.stage == stage.id } != false) {
							add(questId, "Path", "${objective.npc}:${stage.id}", "Add walking nodes for '${objective.npc}' during stage '${stage.id}'.")
						}
					}
					if (objective.type == "obtain_item" && objective.item.isNotBlank() && objective.item !in sourceItems) {
						add(questId, "Item Source", objective.item, "Add a tracked container, reward, or mob drop for item '${objective.item}'.")
					}
				}

				stage.spawns.forEach { spawn ->
					addPlaceAnchor(
						questId,
						spawn.place,
						spawn.anchor,
						"stage ${stage.id} mob spawn ${spawn.id}",
						placeRequired = true,
						anchorRequired = true,
					)
				}

				stage.interactions.forEach { action ->
					addPlaceAnchor(
						questId,
						action.place,
						action.anchor,
						"stage ${stage.id} interaction ${action.id}",
						placeRequired = action.type !in interactionTypesWithoutLocation,
						anchorRequired = action.type !in interactionTypesWithoutLocation,
					)
					if (action.npc.isNotBlank()) {
						val npc = QuestNpcRegistry.find(questId, action.npc)
						if (npc == null) {
							add(questId, "NPC", action.npc, "Create NPC '${action.npc}' for interaction '${action.id}'.")
						} else if (npc.entityUuid.isBlank()) {
							add(questId, "NPC", action.npc, "Place, spawn, or adopt NPC '${action.npc}' in the NPC tab.")
						}
					}
				}
			}
		}

		return tasks
	}

	// ---- AI request construction and defensive response parsing ----
	private fun generateQuestPreview(request: QuestEditorDraftRequest): java.util.concurrent.CompletableFuture<QuestEditorDraftPreview> {
		ModConfig.reload()
		PlaceRegistry.reload()
		QuestRegistry.reload()
		val messages = previewMessages(request)
		val ai = ModConfig.current.ai
		val questAi = ai.questGeneration
		return AiChatClient.complete(
			messages,
			maxTokensOverride = previewTokenBudget(questAi.maxResponseTokens),
			modelOverride = questAi.selectedModel(ai.selectedModel()),
			providerOverride = questAi.selectedProvider(ai.provider),
			temperatureOverride = (questAi.temperature + 0.25).coerceAtMost(1.1),
		).thenApply { reply ->
			parseGeneratedPreview(reply.content)
		}.exceptionally { error ->
			QuestFramework.LOGGER.warn("Quest editor AI preview failed; using local random fallback", error)
			fallbackPreview(request)
		}
	}

	private fun previewTokenBudget(configuredMax: Int): Int =
		configuredMax.coerceIn(4_096, 8_192)

	private fun previewMessages(request: QuestEditorDraftRequest): List<AiMessage> =
		listOf(
			AiMessage(
				"system",
				"""
				You create short Minecraft quest concepts for Quest Framework.
				Return exactly one compact valid JSON object. No markdown or commentary.
				Fields: questId, title, summary, description, stageBeats, npcs, placesAndAnchors, itemsAndRewards, mobsAndChallenges, tone.
				The concept must be playable as a quest after expansion: name the NPCs the story needs, name custom quest items/rewards, name mobs/challenges, and name the places/anchors admins will later define in-world.
				Use lowercase snake_case for questId and any ids inside the text. Keep summary to one sentence and description to two or three sentences.
				If the user left fields blank, invent a fresh random topic. Do not reuse common bank heist framing unless requested.
				""".trimIndent(),
			),
			AiMessage("user", previewPrompt(request)),
		)

	private fun previewPrompt(request: QuestEditorDraftRequest): String {
		val existingPlaces = PlaceRegistry.all().joinToString("; ") { place ->
			val anchors = place.anchors.keys.joinToString(", ").ifBlank { "no anchors" }
			"${place.id} anchors=[$anchors]"
		}.ifBlank { "none yet" }
		return """
			Create a quest concept preview for the draft screen.
			Existing places and anchors: $existingPlaces
			Requested quest id: ${blankMeansRandom(request.questId)}
			Requested title: ${blankMeansRandom(request.title)}
			Quest description request: ${blankMeansRandom(request.description)}
			Stage beats/count request: ${blankMeansRandom(request.stageBeats)}
			NPC request: ${blankMeansRandom(request.npcs)}
			Places/anchors request: ${blankMeansRandom(request.placesAndAnchors)}
			Items/rewards request: ${blankMeansRandom(request.itemsAndRewards)}
			Mobs/challenges request: ${blankMeansRandom(request.mobsAndChallenges)}
			Tone/style request: ${blankMeansRandom(request.tone)}
			${flowSectionPrompt(request)}
		""".trimIndent()
	}

	private fun parseGeneratedPreview(content: String): QuestEditorDraftPreview {
		val root = parseJsonObject(content).takeIf { it.isJsonObject }?.asJsonObject
			?: throw IllegalStateException("AI did not return a JSON concept object")
		return QuestEditorDraftPreview().apply {
			questId = stringField(root, "questId")
			title = stringField(root, "title")
			summary = stringField(root, "summary")
			description = stringField(root, "description")
			stageBeats = stringField(root, "stageBeats")
			npcs = stringField(root, "npcs")
			placesAndAnchors = stringField(root, "placesAndAnchors")
			itemsAndRewards = stringField(root, "itemsAndRewards")
			mobsAndChallenges = stringField(root, "mobsAndChallenges")
			tone = stringField(root, "tone")
		}.normalize()
	}

	private fun stringField(root: JsonObject, name: String): String {
		val value = root.get(name) ?: return ""
		return when {
			value.isJsonPrimitive -> value.asString
			value.isJsonArray -> value.asJsonArray.joinToString("; ") { element ->
				when {
					element.isJsonPrimitive -> element.asString
					element.isJsonObject -> element.asJsonObject.entrySet().joinToString(", ") { entry -> "${entry.key}: ${compactJsonValue(entry.value)}" }
					else -> ""
				}
			}
			value.isJsonObject -> value.asJsonObject.entrySet().joinToString("; ") { entry -> "${entry.key}: ${compactJsonValue(entry.value)}" }
			else -> ""
		}.take(1_500)
	}

	private fun compactJsonValue(value: JsonElement): String =
		when {
			value.isJsonPrimitive -> value.asString
			value.isJsonArray -> value.asJsonArray.joinToString(", ") { compactJsonValue(it) }
			value.isJsonObject -> value.asJsonObject.entrySet().joinToString(", ") { "${it.key}: ${compactJsonValue(it.value)}" }
			else -> ""
		}

	private fun fallbackPreview(request: QuestEditorDraftRequest): QuestEditorDraftPreview {
		val templates = listOf(
			PreviewTemplate(
				"stormglass_beacon",
				"Stormglass Beacon",
				"A coastal signal tower starts predicting disasters before they happen.",
				"The player helps a nervous lighthouse keeper investigate a stormglass beacon that flashes warnings from one night in the future. Each clue points to a different anchor the admins can place around the coast, ending with a choice to save the keeper or secure the beacon.",
				"meet_keeper_orrin: hear the warning; recover_shards: gather stormglass shards; calm_the_beacon: defeat drowned echoes; final_signal: return to orrin",
				"orrin: anxious lighthouse keeper; veva: rival salvager who wants the beacon",
				"lighthouse_top beacon_lens; tide_caves shard_pool; old_dock warning_bell",
				"stormglass_shard clue item; beacon_key unlock key; keeper_lantern reward",
				"drowned echoes near tide_caves; lightning-charged skeleton at old_dock",
				"mysterious, coastal, urgent",
			),
			PreviewTemplate(
				"mushroom_court",
				"Mushroom Court",
				"A hidden fungal court asks the player to judge a dispute before spores overrun the village.",
				"The player is drawn into a tiny court of talking mushroom folk after villagers begin sleepwalking into the woods. The quest uses social NPC beats, a few strange item clues, and one controlled mob challenge before the final judgement.",
				"find_the_circle: enter the fairy ring; question_witnesses: talk to cap elder and spore scribe; gather_evidence: recover three dew-sealed clues; pass_judgement: choose a remedy",
				"cap_elder: proud fungal judge; spore_scribe: nervous record keeper; milla: sleepy villager witness",
				"fairy_ring court_stump; moss_library record_shelf; village_well spore_trail",
				"dew_seal evidence item; spore_writ court document; mycelium_charm reward",
				"small slimes as spore blobs; cave spiders as root mites",
				"whimsical, eerie, investigative",
			),
			PreviewTemplate(
				"clockwork_orchard",
				"Clockwork Orchard",
				"Mechanical fruit in an abandoned orchard is ticking down to something buried underground.",
				"The player follows a trail of brass apples, meets a caretaker automaton, and uncovers a buried engine feeding on crop growth. The story produces custom tools, a reward trinket, NPC definitions, and clear anchors for admins to place.",
				"inspect_orchard: speak with the caretaker; collect_brass_apples: recover clockwork fruit; stop_root_engine: fight orchard sentries; reset_caretaker: deliver the winding_core",
				"caretaker_nim: polite broken automaton; farmer_jessa: worried orchard owner",
				"orchard_gate brass_tree; root_cellar engine_core; farmhouse workbench",
				"brass_apple collectible; winding_core key item; orchard_spanner tool reward",
				"zombies as orchard sentries; silverfish as gear mites",
				"strange, mechanical, hopeful",
			),
			PreviewTemplate(
				"ember_tax",
				"Ember Tax",
				"A mountain toll collector demands payment in fire that keeps disappearing from the forge.",
				"The player helps a blacksmith trace stolen forge embers to a mountain pass where a lonely toll collector is feeding a bound blaze. The quest mixes investigation, item delivery, NPC dialogue, and a compact combat beat.",
				"talk_to_senna: learn about missing embers; trace_ash: visit forge and pass anchors; bargain_at_gate: speak to toll_keeper_bram; free_the_blaze: defeat ember husks and return the ember_seal",
				"senna: practical blacksmith; toll_keeper_bram: lonely mountain collector",
				"village_forge ember_hearth; mountain_pass toll_gate; ash_cave blaze_chain",
				"ember_seal key item; ash_token clue; forged_warmth_charm reward",
				"blazes or fire-themed skeletons; ember husks at ash_cave",
				"warm, tense, folklore",
			),
		)
		val picked = templates.random()
		return QuestEditorDraftPreview().apply {
			questId = request.questId.ifBlank { picked.questId }
			title = request.title.ifBlank { picked.title }
			summary = picked.summary
			description = request.description.ifBlank { picked.description }
			stageBeats = request.stageBeats.ifBlank { picked.stageBeats }
			npcs = request.npcs.ifBlank { picked.npcs }
			placesAndAnchors = request.placesAndAnchors.ifBlank { picked.placesAndAnchors }
			itemsAndRewards = request.itemsAndRewards.ifBlank { picked.itemsAndRewards }
			mobsAndChallenges = request.mobsAndChallenges.ifBlank { picked.mobsAndChallenges }
			tone = request.tone.ifBlank { picked.tone }
		}.normalize()
	}

	private data class PreviewTemplate(
		val questId: String,
		val title: String,
		val summary: String,
		val description: String,
		val stageBeats: String,
		val npcs: String,
		val placesAndAnchors: String,
		val itemsAndRewards: String,
		val mobsAndChallenges: String,
		val tone: String,
	)

	private fun generateQuest(request: QuestEditorDraftRequest): java.util.concurrent.CompletableFuture<QuestDefinition> {
		ModConfig.reload()
		PlaceRegistry.reload()
		QuestRegistry.reload()
		QuestNpcRegistry.reload()
		val messages = draftMessages(request)
		return requestQuestGeneration(messages).thenCompose { reply ->
			parseOrRepairGeneratedQuest(messages, reply.content)
		}
	}

	private fun requestQuestGeneration(messages: List<AiMessage>): java.util.concurrent.CompletableFuture<AiReply> {
		val ai = ModConfig.current.ai
		val questAi = ai.questGeneration
		val provider = questAi.selectedProvider(ai.provider)
		val model = questAi.selectedModel(ai.selectedModel())
		val responseFormat = questResponseFormat().takeIf { questAi.useJsonSchema }
		val firstAttempt = AiChatClient.complete(
			messages,
			maxTokensOverride = questAi.maxResponseTokens,
			modelOverride = model,
			providerOverride = provider,
			temperatureOverride = questAi.temperature,
			responseFormat = responseFormat,
			requireStructuredOutputs = questAi.requireStructuredOutputs,
		)

		if (responseFormat == null || !questAi.retryWithoutJsonSchema) {
			return firstAttempt
		}

		return firstAttempt.handle { reply, error ->
			if (error == null) {
				java.util.concurrent.CompletableFuture.completedFuture(reply)
			} else {
				QuestFramework.LOGGER.warn("Structured quest generation request failed; retrying without JSON schema", error)
				AiChatClient.complete(
					messages,
					maxTokensOverride = questAi.maxResponseTokens,
					modelOverride = model,
					providerOverride = provider,
					temperatureOverride = questAi.temperature,
				)
			}
		}.thenCompose { it }
	}

	private fun draftMessages(request: QuestEditorDraftRequest): List<AiMessage> =
		listOf(
			AiMessage(
				"system",
				"""
				You generate compact JSON quest definitions for a Minecraft Fabric mod called Quest Framework.
				Return exactly one complete valid JSON object. No markdown, no commentary, no trailing text.
				Minimize whitespace so the response is less likely to truncate.
				Include schemaVersion, id, title, description, startStage, completionMessage, items, npcs, and stages.
				Generate all non-world data yourself: quest items, stage objectives, rewards, mob spawns with drops, scripted interactions, and NPC definitions.
				Places and anchors are ids only; admins define their actual in-world regions and positions later.
				Every NPC referenced by an objective or interaction must have a matching entry in npcs with personality, description, dialogue style, fallback dialogue, and entityType. Create NPCs whenever the story needs characters, even if the user did not list them explicitly.
				Every quest item referenced by objectives, rewards, mob drops, or interactions must have a matching entry in items. Create custom dummy items for requested story props, tools, weapons, armor, keys, clues, currency, relics, and rewards.
				Item shape: {"id":"","baseItem":"minecraft:item","baseDummyItem":"dummy_item","displayName":"","lore":[],"behavior":"","targetPlace":"","targetAnchor":"","cleanup":"remove_on_complete","texturePrompt":"","textureSet":"","blockShape":"","referenceTexture":"","attackDamage":0,"attackSpeed":0,"armor":0,"armorToughness":0,"durability":0,"miningSpeed":0,"nutrition":0,"saturation":0,"effect":"","effectDurationSeconds":60,"effectAmplifier":0,"returnsBottle":true,"glint":false,"enchantments":[]}.
				blockShape is an optional vanilla block id whose 3D model a dummy_block_item renders with (e.g. "minecraft:brick_stairs"); leave referenceTexture empty.
				For custom or fantasy items with no good vanilla match, set baseItem to "" and pick baseDummyItem from dummy_item, dummy_key, dummy_tool, dummy_weapon, dummy_food, dummy_drink, dummy_block_item, dummy_torch, dummy_stairs, dummy_wall, dummy_fence, dummy_door, dummy_slab, dummy_carpet, dummy_helmet, dummy_chestplate, dummy_leggings, dummy_boots; then fill texturePrompt with a short visual description (an AI image model turns it into a 16x16 icon, and armor pieces also get a generated worn texture).
				Use dummy_food or dummy_drink for edible quest props. Set nutrition and saturation, and optionally effect to a Minecraft effect id with duration/amplifier. Example: Ancient Mummy Juice uses dummy_drink, effect minecraft:bad_omen, effectDurationSeconds 120, effectAmplifier 0, and returnsBottle true.
				For dummy armor texturePrompt values, describe only the armor/clothing material, colors, trim, symbols, and style. Do not describe a wearer, person, body, face, skin, hair, hands, or character portrait.
				Items forming a matched set (a full armor set, a matching tool kit) should share the same textureSet id so their textures generate together in one style; armor set pieces then share one worn texture sheet.
				attackDamage and attackSpeed are total main-hand stats for dummy_tool/dummy_weapon items (a diamond sword is 7 damage, 1.6 speed). armor and armorToughness apply to the dummy armor pieces (a diamond chestplate is 8 armor, 2 toughness). durability is remaining uses, 0 means unbreakable. miningSpeed is block break speed for dummy_tool (iron pickaxe is 6). Leave stats 0 to skip. glint adds an enchanted shimmer.
				enchantments is a list of {"id":"minecraft:sharpness","level":3} entries using real Minecraft enchantment ids that suit the item type.
				NPC shape: {"questId":"","npcId":"","displayName":"","role":"main","personality":"","description":"","dialogueStyle":"","speechExamples":[],"fallbackDialogue":[{"key":"default","lines":[]}],"entityType":"quest-framework:person","skinName":"","despawnOnQuestComplete":false,"hasStartPosition":false,"movement":[]}.
				Use quest-framework:person for generated human NPCs. Leave skinName blank; the framework assigns a random known player skin, and admins can replace it in the NPC editor.
				Stage shape: {"id":"","summary":"","objectives":[],"spawns":[],"interactions":[],"rewards":[],"nextStage":"","completionMessage":""}.
				Objective shape: {"id":"","type":"","description":"","npc":"","place":"","anchor":"","item":"","mob":"","entityType":"","target":"","count":1,"radius":6.0,"durationSeconds":60}.
				Mob spawn shape: {"id":"","entityType":"minecraft:zombie","displayName":"","count":1,"place":"","anchor":"","radius":2.0,"drops":[{"item":"","count":1,"chance":1.0}]}.
				Interaction shape: {"id":"","type":"","npc":"","place":"","anchor":"","item":"","count":1,"slot":-1,"delayTicks":0,"state":""}.
				Reward shape: {"type":"give_item","item":"","count":1,"percent":0.0,"message":""}.
				Supported objective types: talk_to_npc, return_to_npc, use_item, kill_mob, kill_mobs, enter_place, visit_anchor, obtain_item, npc_follow_player, escort_npc, follow_npc, deliver_item, collect_item, craft_item, mine_block, break_block, place_block, place_block_at_anchor, use_vanilla_item, interact_entity, breed_animals, catch_fish, trade_with_villager, reach_level, gain_experience, survive, wait.
				For vanilla item/block objectives set target to a namespaced registry id. Timed objectives use durationSeconds. Delivery may use item for a quest item or target for a vanilla item.
				Supported reward types: give_item, take_item, remove_item, take_percent_item, take_percentage_item.
				Supported interaction types: swing, swing_hand, fake_interact, open_door, close_door, toggle_door, pull_lever, toggle_lever, lever_on, lever_off, press_button, button_press, insert_item, put_item, container_insert, furnace_input, furnace_fuel.
				If fields are blank, invent a complete random playable quest. Prefer 3 to 5 stages. Every stage except the final stage should set nextStage.
				Keep all custom ids lowercase snake_case. Use valid Minecraft ids for baseItem and entityType.
				""".trimIndent(),
			),
			AiMessage("user", draftPrompt(request)),
		)

	private fun parseOrRepairGeneratedQuest(
		messages: List<AiMessage>,
		content: String,
	): java.util.concurrent.CompletableFuture<QuestDefinition> =
		try {
			java.util.concurrent.CompletableFuture.completedFuture(parseGeneratedQuest(content).normalize())
		} catch (exception: Exception) {
			QuestFramework.LOGGER.warn("Quest editor AI returned invalid quest JSON; requesting repair", exception)
			val repairMessages = messages + listOf(
				AiMessage("assistant", content.take(12_000)),
				AiMessage(
					"user",
					"""
					The previous answer was invalid or truncated: ${exception.message ?: exception.javaClass.simpleName}.
					Repair it by returning one complete compact valid JSON object only.
					Keep the same quest idea. If needed, reduce to 3 stages so the JSON is complete.
					Do not include markdown or explanation.
					""".trimIndent(),
				),
			)
			requestQuestGeneration(repairMessages).thenApply { repaired ->
				parseGeneratedQuest(repaired.content).normalize()
			}
		}

	private fun draftPrompt(request: QuestEditorDraftRequest): String {
		val existingPlaces = PlaceRegistry.all().joinToString("; ") { place ->
			val anchors = place.anchors.keys.joinToString(", ").ifBlank { "no anchors" }
			"${place.id} anchors=[$anchors]"
		}.ifBlank { "none yet" }
		val existingQuests = QuestRegistry.all().joinToString(", ") { it.id }.ifBlank { "none" }
		return """
			Generate a complete quest definition.
			Existing quest ids: $existingQuests
			Existing places and anchors: $existingPlaces
			Requested quest id: ${blankMeansRandom(request.questId)}
			Requested title: ${blankMeansRandom(request.title)}
			Quest description: ${blankMeansRandom(request.description)}
			Stage beats or count: ${blankMeansRandom(request.stageBeats)}
			NPC ideas: ${blankMeansRandom(request.npcs)}
			Places and anchors to use or invent: ${blankMeansRandom(request.placesAndAnchors)}
			Items and rewards: ${blankMeansRandom(request.itemsAndRewards)}
			Mobs and challenges: ${blankMeansRandom(request.mobsAndChallenges)}
			Tone/style: ${blankMeansRandom(request.tone)}
			${flowSectionPrompt(request)}
		""".trimIndent()
	}

	private fun flowSectionPrompt(request: QuestEditorDraftRequest): String {
		if (request.flowSections.isEmpty()) {
			return "Easy-builder ordered sections: none supplied"
		}
		val sections = request.flowSections.take(20).mapIndexed { index, section ->
			section.normalize(index)
			"${index + 1}. ${section.title} | WHAT: ${section.what.ifBlank { "invent a suitable beat" }} | WHERE: ${section.location.ifBlank { "choose or invent a place/anchor" }} | WHO: ${section.who.ifBlank { "no required character" }}"
		}
		return """
			Easy-builder ordered sections (preserve this order and turn each into a stage; infer suitable objective types):
			${sections.joinToString("\n")}
		""".trimIndent()
	}

	private fun blankMeansRandom(value: String): String =
		value.trim().ifBlank { "blank; invent something random and complete" }

	private fun parseGeneratedQuest(content: String): QuestDefinition {
		val root = sanitizeQuestJson(parseJsonObject(content))
		val quest = (gson.fromJson(root, QuestDefinition::class.java) ?: QuestDefinition()).also { quest ->
			if (quest.id.isBlank()) {
				quest.id = "ai_quest_${System.currentTimeMillis()}"
			}
		}
		return completeGeneratedQuest(quest)
	}

	private fun completeGeneratedQuest(quest: QuestDefinition): QuestDefinition {
		quest.normalize()
		quest.npcs.forEach { npc ->
			if (npc.questId.isBlank() || npc.questId == "default_quest") {
				npc.questId = quest.id
			}
		}

		val existingNpcIds = quest.npcs.map { it.npcId }.toMutableSet()
		val existingItemIds = quest.items.map { it.id }.toMutableSet()
		val referencedNpcIds = linkedSetOf<String>()
		val referencedItemIds = linkedSetOf<String>()

		fun rememberNpc(id: String) {
			val normalized = QuestDefinition.sanitizeId(id, "")
			if (normalized.isNotBlank()) {
				referencedNpcIds.add(normalized)
			}
		}

		fun rememberQuestItem(id: String) {
			if (id.contains(":")) {
				return
			}
			val normalized = QuestDefinition.sanitizeId(id, "")
			if (normalized.isNotBlank()) {
				referencedItemIds.add(normalized)
			}
		}

		quest.stages.forEach { stage ->
			stage.objectives.forEach { objective ->
				rememberNpc(objective.npc)
				rememberQuestItem(objective.item)
				if (objective.mob.isNotBlank() && stage.spawns.none { it.id == objective.mob }) {
					stage.spawns.add(
						QuestMobSpawn().apply {
							id = objective.mob
							entityType = objective.entityType.ifBlank { "minecraft:zombie" }
							displayName = displayNameFromId(objective.mob)
							count = objective.count
							place = objective.place
							anchor = objective.anchor
							radius = objective.radius.coerceIn(2.0, 16.0)
						},
					)
				}
			}
			stage.spawns.forEach { spawn ->
				spawn.drops.forEach { drop -> rememberQuestItem(drop.item) }
			}
			stage.interactions.forEach { action ->
				rememberNpc(action.npc)
				rememberQuestItem(action.item)
			}
			stage.rewards.forEach { reward -> rememberQuestItem(reward.item) }
		}

		referencedNpcIds
			.filter { it !in existingNpcIds }
			.forEach { npcId ->
				quest.npcs.add(
					QuestNpcDefinition().apply {
						questId = quest.id
						this.npcId = npcId
						displayName = displayNameFromId(npcId)
						personality = "Grounded, helpful, and specific to ${quest.title}."
						description = "A generated quest character for ${quest.title}."
						dialogueStyle = "Speak in character and guide the player with clear, natural hints."
						entityType = "quest-framework:person"
						skinName = PersonSkinNames.random()
						hasStartPosition = false
					},
				)
				existingNpcIds.add(npcId)
			}

		referencedItemIds
			.filter { it !in existingItemIds }
			.forEach { itemId ->
				val dummy = dummyItemFor(itemId)
				quest.items.add(
					QuestItemDefinition().apply {
						id = itemId
						baseItem = ""
						baseDummyItem = dummy
						displayName = displayNameFromId(itemId)
						lore = mutableListOf("A quest item for ${quest.title}.")
						cleanup = "remove_on_complete"
						blockShape = blockShapeFor(itemId, dummy)
						texturePrompt = texturePromptFor(itemId, quest.title, dummy)
					},
				)
				existingItemIds.add(itemId)
			}

		return quest.normalize()
	}

	private fun sanitizeQuestJson(rootElement: JsonElement): JsonObject {
		val root = rootElement.takeIf { it.isJsonObject }?.asJsonObject
			?: throw IllegalStateException("AI did not return a JSON quest object")

		forceArray(root, "items").forEach { itemElement ->
			val item = itemElement.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
			forceStringArray(item, "lore")
			sanitizeEnchantments(item)
		}

		forceArray(root, "npcs").forEach { npcElement ->
			val npc = npcElement.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
			forceStringArray(npc, "speechExamples")
			forceArray(npc, "movement")
			sanitizeFallbackDialogue(npc)
		}

		forceArray(root, "stages").forEach { stageElement ->
			val stage = stageElement.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
			forceArray(stage, "objectives")
			forceArray(stage, "interactions")
			forceArray(stage, "rewards")
			forceArray(stage, "spawns").forEach { spawnElement ->
				val spawn = spawnElement.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
				forceArray(spawn, "drops")
			}
		}

		return root
	}

	private fun forceArray(owner: JsonObject, name: String): JsonArray {
		val value = owner.get(name)
		val array = when {
			value == null || value.isJsonNull -> JsonArray()
			value.isJsonArray -> value.asJsonArray
			value.isJsonObject -> JsonArray().apply { add(value) }
			value.isJsonPrimitive -> parseJsonArrayString(value.asString)
			else -> JsonArray()
		}
		owner.add(name, array)
		return array
	}

	private fun forceStringArray(owner: JsonObject, name: String): JsonArray {
		val value = owner.get(name)
		val array = when {
			value == null || value.isJsonNull -> JsonArray()
			value.isJsonArray -> value.asJsonArray
			value.isJsonPrimitive -> JsonArray().apply { add(value.asString) }
			else -> JsonArray()
		}
		owner.add(name, array)
		return array
	}

	private fun parseJsonArrayString(value: String): JsonArray {
		val trimmed = value.trim()
		if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
			val parsed = runCatching { JsonParser.parseString(trimmed) }.getOrNull()
			if (parsed?.isJsonArray == true) {
				return parsed.asJsonArray
			}
			if (parsed?.isJsonObject == true) {
				return JsonArray().apply { add(parsed) }
			}
		}
		return JsonArray()
	}

	private fun sanitizeFallbackDialogue(npc: JsonObject) {
		val fallback = npc.get("fallbackDialogue")
		if (fallback != null && fallback.isJsonArray) {
			val map = JsonObject()
			fallback.asJsonArray.forEach { entryElement ->
				val entry = entryElement.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
				val key = entry.get("key")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
				if (key.isBlank()) {
					return@forEach
				}
				map.add(key, forceStringArray(entry, "lines"))
			}
			npc.add("fallbackDialogue", map)
			return
		}
		if (fallback == null || !fallback.isJsonObject) {
			npc.add("fallbackDialogue", JsonObject())
			return
		}

		val fallbackObject = fallback.asJsonObject
		fallbackObject.entrySet().toList().forEach { entry ->
			val value = entry.value
			val lines = when {
				value == null || value.isJsonNull -> JsonArray()
				value.isJsonArray -> value.asJsonArray
				value.isJsonPrimitive -> JsonArray().apply { add(value.asString) }
				else -> JsonArray()
			}
			fallbackObject.add(entry.key, lines)
		}
	}

	private fun displayNameFromId(id: String): String =
		id.replace(Regex("[_.-]+"), " ")
			.split(" ")
			.filter { it.isNotBlank() }
			.joinToString(" ") { word -> word.replaceFirstChar { it.uppercase() } }
			.ifBlank { "Quest Object" }

	private fun dummyItemFor(itemId: String): String {
		val id = itemId.lowercase()
		return when {
			"drink" in id || "juice" in id || "potion" in id || "brew" in id || "tea" in id || "coffee" in id -> "dummy_drink"
			"food" in id || "meal" in id || "bread" in id || "fruit" in id || "meat" in id || "stew" in id -> "dummy_food"
			"helmet" in id || "helm" in id || "crown" in id || "mask" in id -> "dummy_helmet"
			"chestplate" in id || "breastplate" in id || "tunic" in id || "robe" in id || "coat" in id -> "dummy_chestplate"
			"leggings" in id || "pants" in id || "greaves" in id -> "dummy_leggings"
			"boots" in id || "shoes" in id || "sabaton" in id -> "dummy_boots"
			"key" in id -> "dummy_key"
			"sword" in id || "blade" in id || "dagger" in id || "staff" in id || "wand" in id || "bow" in id -> "dummy_weapon"
			"pickaxe" in id || "axe" in id || "shovel" in id || "hoe" in id || "hammer" in id || "tool" in id -> "dummy_tool"
			"block" in id || "crate" in id || "ore" in id || "stone" in id || "plinth" in id -> "dummy_block_item"
			else -> "dummy_item"
		}
	}

	private fun blockShapeFor(itemId: String, dummy: String): String {
		if (dummy != "dummy_block_item") {
			return ""
		}
		val id = itemId.lowercase()
		return when {
			"crate" in id -> "minecraft:barrel"
			"ore" in id -> "minecraft:deepslate"
			"plinth" in id -> "minecraft:chiseled_stone_bricks"
			else -> "minecraft:stone"
		}
	}

	private fun texturePromptFor(itemId: String, questTitle: String, dummy: String): String {
		val name = displayNameFromId(itemId)
		val kind = when (dummy) {
			"dummy_key" -> "ornate quest key"
			"dummy_weapon" -> "fantasy quest weapon"
			"dummy_tool" -> "quest tool"
			"dummy_food" -> "fantasy quest food"
			"dummy_drink" -> "fantasy quest drink in a bottle or cup"
			"dummy_block_item" -> "quest block texture"
			"dummy_helmet", "dummy_chestplate", "dummy_leggings", "dummy_boots" -> "matching armor panel design with no wearer or skin"
			else -> "quest item icon"
		}
		return "$name, a $kind for $questTitle"
	}

	// ---- JSON schema supplied to providers that support structured output ----
	private fun questResponseFormat(): JsonObject =
		JsonObject().apply {
			addProperty("type", "json_schema")
			add("json_schema", JsonObject().apply {
				addProperty("name", "quest_definition")
				addProperty("strict", true)
				add("schema", questSchema())
			})
		}

	private fun questSchema(): JsonObject =
		objectSchema(
			linkedMapOf(
				"schemaVersion" to integerSchema(),
				"id" to stringSchema(),
				"title" to stringSchema(),
				"description" to stringSchema(),
				"startStage" to stringSchema(),
				"completionMessage" to stringSchema(),
				"npcs" to arraySchema(npcSchema()),
				"items" to arraySchema(itemSchema()),
				"stages" to arraySchema(stageSchema()),
			),
		)

	private fun itemSchema(): JsonObject =
		objectSchema(
			linkedMapOf(
				"id" to stringSchema(),
				"baseItem" to stringSchema(),
				"baseDummyItem" to stringSchema(),
				"displayName" to stringSchema(),
				"lore" to arraySchema(stringSchema()),
				"behavior" to stringSchema(),
				"targetPlace" to stringSchema(),
				"targetAnchor" to stringSchema(),
				"cleanup" to stringSchema(),
				"texturePrompt" to stringSchema(),
				"textureSet" to stringSchema(),
				"blockShape" to stringSchema(),
				"referenceTexture" to stringSchema(),
				"attackDamage" to numberSchema(),
				"attackSpeed" to numberSchema(),
				"armor" to numberSchema(),
				"armorToughness" to numberSchema(),
				"durability" to integerSchema(),
				"miningSpeed" to numberSchema(),
				"nutrition" to integerSchema(),
				"saturation" to numberSchema(),
				"effect" to stringSchema(),
				"effectDurationSeconds" to integerSchema(),
				"effectAmplifier" to integerSchema(),
				"returnsBottle" to booleanSchema(),
				"glint" to booleanSchema(),
				"enchantments" to enchantmentsSchema(),
			),
		)

	private fun npcSchema(): JsonObject =
		objectSchema(
			linkedMapOf(
				"questId" to stringSchema(),
				"npcId" to stringSchema(),
				"displayName" to stringSchema(),
				"role" to stringSchema(),
				"personality" to stringSchema(),
				"description" to stringSchema(),
				"dialogueStyle" to stringSchema(),
				"speechExamples" to arraySchema(stringSchema()),
				"fallbackDialogue" to fallbackDialogueSchema(),
				"entityType" to stringSchema(),
				"skinName" to stringSchema(),
				"despawnOnQuestComplete" to booleanSchema(),
				"hasStartPosition" to booleanSchema(),
				"movement" to arraySchema(movementStepSchema()),
			),
		)

	private fun movementStepSchema(): JsonObject =
		objectSchema(
			linkedMapOf(
				"stage" to stringSchema(),
				"name" to stringSchema(),
				"dimension" to stringSchema(),
				"x" to numberSchema(),
				"y" to numberSchema(),
				"z" to numberSchema(),
				"order" to integerSchema(),
				"speed" to numberSchema(),
				"teleportFallback" to booleanSchema(),
			),
		)

	private fun stageSchema(): JsonObject =
		objectSchema(
			linkedMapOf(
				"id" to stringSchema(),
				"summary" to stringSchema(),
				"objectives" to arraySchema(objectiveSchema()),
				"spawns" to arraySchema(mobSpawnSchema()),
				"interactions" to arraySchema(interactionSchema()),
				"rewards" to arraySchema(rewardSchema()),
				"nextStage" to stringSchema(),
				"completionMessage" to stringSchema(),
			),
		)

	private fun objectiveSchema(): JsonObject =
		objectSchema(
			linkedMapOf(
				"id" to stringSchema(),
				"type" to stringSchema(),
				"description" to stringSchema(),
				"npc" to stringSchema(),
				"place" to stringSchema(),
				"anchor" to stringSchema(),
				"item" to stringSchema(),
				"mob" to stringSchema(),
				"entityType" to stringSchema(),
				"target" to stringSchema(),
				"count" to integerSchema(),
				"radius" to numberSchema(),
				"durationSeconds" to integerSchema(),
			),
		)

	private fun mobSpawnSchema(): JsonObject =
		objectSchema(
			linkedMapOf(
				"id" to stringSchema(),
				"entityType" to stringSchema(),
				"displayName" to stringSchema(),
				"count" to integerSchema(),
				"place" to stringSchema(),
				"anchor" to stringSchema(),
				"radius" to numberSchema(),
				"drops" to arraySchema(mobDropSchema()),
			),
		)

	private fun mobDropSchema(): JsonObject =
		objectSchema(
			linkedMapOf(
				"item" to stringSchema(),
				"count" to integerSchema(),
				"chance" to numberSchema(),
			),
		)

	private fun interactionSchema(): JsonObject =
		objectSchema(
			linkedMapOf(
				"id" to stringSchema(),
				"type" to stringSchema(),
				"npc" to stringSchema(),
				"place" to stringSchema(),
				"anchor" to stringSchema(),
				"item" to stringSchema(),
				"count" to integerSchema(),
				"slot" to integerSchema(),
				"delayTicks" to integerSchema(),
				"state" to stringSchema(),
			),
		)

	private fun rewardSchema(): JsonObject =
		objectSchema(
			linkedMapOf(
				"type" to stringSchema(),
				"item" to stringSchema(),
				"count" to integerSchema(),
				"percent" to numberSchema(),
				"message" to stringSchema(),
			),
		)

	private fun objectSchema(
		properties: Map<String, JsonObject>,
		required: List<String> = properties.keys.toList(),
		additionalProperties: Boolean = false,
	): JsonObject =
		JsonObject().apply {
			addProperty("type", "object")
			add("properties", JsonObject().apply {
				properties.forEach { (name, schema) -> add(name, schema) }
			})
			add("required", JsonArray().apply {
				required.forEach { add(it) }
			})
			addProperty("additionalProperties", additionalProperties)
		}

	// Strict structured outputs rejects free-form maps, so enchantments travel
	// as {id, level} pairs and are converted to the map Gson expects here.
	private fun sanitizeEnchantments(item: JsonObject) {
		val value = item.get("enchantments")
		if (value != null && value.isJsonObject) {
			return
		}
		val map = JsonObject()
		if (value != null && value.isJsonArray) {
			value.asJsonArray.forEach { entryElement ->
				val entry = entryElement.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
				val id = entry.get("id")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
				val level = entry.get("level")?.takeIf { it.isJsonPrimitive }?.asInt ?: 1
				if (id.isNotBlank()) {
					map.addProperty(id, level)
				}
			}
		}
		item.add("enchantments", map)
	}

	private fun enchantmentsSchema(): JsonObject =
		arraySchema(
			objectSchema(
				linkedMapOf(
					"id" to stringSchema(),
					"level" to integerSchema(),
				),
			),
		)

	// OpenAI strict structured outputs rejects free-form maps (additionalProperties
	// must be literally false), so fallback dialogue travels as {key, lines} pairs
	// and sanitizeFallbackDialogue converts it back to the map Gson expects.
	private fun fallbackDialogueSchema(): JsonObject =
		arraySchema(
			objectSchema(
				linkedMapOf(
					"key" to stringSchema(),
					"lines" to arraySchema(stringSchema()),
				),
			),
		)

	private fun arraySchema(items: JsonObject): JsonObject =
		JsonObject().apply {
			addProperty("type", "array")
			add("items", items)
		}

	private fun stringSchema(): JsonObject =
		JsonObject().apply { addProperty("type", "string") }

	private fun integerSchema(): JsonObject =
		JsonObject().apply { addProperty("type", "integer") }

	private fun numberSchema(): JsonObject =
		JsonObject().apply { addProperty("type", "number") }

	private fun booleanSchema(): JsonObject =
		JsonObject().apply { addProperty("type", "boolean") }

	private fun parseJsonObject(content: String): JsonElement {
		val trimmed = content.trim()
			.removePrefix("```json")
			.removePrefix("```")
			.removeSuffix("```")
			.trim()
		return try {
			JsonParser.parseString(trimmed)
		} catch (_: Exception) {
			val start = trimmed.indexOf('{')
			val end = trimmed.lastIndexOf('}')
			if (start < 0 || end <= start) {
				throw IllegalStateException("AI did not return a JSON object")
			}
			JsonParser.parseString(trimmed.substring(start, end + 1))
		}
	}
}

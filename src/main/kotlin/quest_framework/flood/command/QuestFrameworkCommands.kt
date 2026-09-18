package quest_framework.flood.command

import com.mojang.brigadier.Command
import com.mojang.brigadier.arguments.BoolArgumentType
import com.mojang.brigadier.arguments.DoubleArgumentType
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.commands.SharedSuggestionProvider
import net.minecraft.commands.arguments.EntityArgument
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.world.Container
import net.minecraft.world.item.ItemStack
import quest_framework.flood.admin.AdminWandItem
import quest_framework.flood.admin.WandMode
import quest_framework.flood.admin.WandSelections
import quest_framework.flood.config.ModConfig
import quest_framework.flood.config.Provider
import quest_framework.flood.dialogue.NpcDialogueService
import quest_framework.flood.item.QuestItemContainerRegistry
import quest_framework.flood.item.QuestItemService
import quest_framework.flood.npc.BackgroundNpcCluster
import quest_framework.flood.npc.BackgroundNpcService
import quest_framework.flood.npc.QuestNpcRegistry
import quest_framework.flood.place.PlaceBounds
import quest_framework.flood.place.PlaceDefinition
import quest_framework.flood.place.PlaceRegistry
import quest_framework.flood.quest.QuestDefinition
import quest_framework.flood.quest.QuestEngine
import quest_framework.flood.quest.QuestGenerationService
import quest_framework.flood.quest.QuestInteractionAction
import quest_framework.flood.quest.QuestMobDrop
import quest_framework.flood.quest.QuestMobSpawn
import quest_framework.flood.quest.QuestRegistry
import quest_framework.flood.quest.QuestStage
import quest_framework.flood.quest.QuestValidationSeverity
import quest_framework.flood.quest.QuestValidator
import quest_framework.flood.quest.QuestLogService
import quest_framework.flood.registry.ModItems

/**
 * Declares the entire administrator-facing `/qf` Brigadier command tree.
 *
 * Builder methods are grouped by the literal directly below `/qf`. Defining a
 * builder is not enough: every top-level builder must also be attached in
 * [register], otherwise Minecraft never sees the command.
 */
object QuestFrameworkCommands {
	fun register() {
		CommandRegistrationCallback.EVENT.register { dispatcher, _, _ ->
			dispatcher.register(
				Commands.literal("qf")
					.then(
						Commands.literal("status")
							.executes { context ->
								context.source.sendSuccess(
									{ Component.literal("Quest Framework config: ${ModConfig.summary()}") },
									false
								)
								Command.SINGLE_SUCCESS
							}
					)
					.then(
						Commands.literal("config")
							.requires { source -> source.hasPermission(2) }
							.then(
								Commands.literal("models")
									.executes { context ->
										val freeModels = ModConfig.current.ai.openRouter.freeTextModels
											.joinToString(", ") { it.id }
										val paidModels = ModConfig.current.ai.openRouter.paidQuestModels
											.joinToString(", ") { it.id }
										context.source.sendSuccess(
											{ Component.literal("Quest gen: ${questGenerationSummary()}. Paid quest models: $paidModels. Free chat models: $freeModels") },
											false
										)
										Command.SINGLE_SUCCESS
									}
							)
							.then(questGenerationConfigCommands())
							.then(
								Commands.literal("reload")
									.executes { context ->
										ModConfig.reload()
										context.source.sendSuccess(
											{ Component.literal("Quest Framework config reloaded: ${ModConfig.summary()}") },
											true
										)
										Command.SINGLE_SUCCESS
									}
							)
					)
					.then(questGenerateCommands())
					.then(wandCommands())
					.then(placeCommands())
					.then(anchorCommands("anchor"))
					.then(questCommands())
					.then(itemCommands())
					.then(mobSpawnCommands())
					.then(interactionCommands())
					.then(npcCommands())
					.then(bgCommands())
					.then(logCommands())
					.then(questlogCommands())
			)
			// Player-friendly top-level alias; /qf questlog remains available.
			dispatcher.register(questlogCommands())
		}
	}

	// AI-assisted quest authoring and its provider/model controls.
	private fun questGenerateCommands() = Commands.literal("questgen")
		.requires { source -> source.hasPermission(2) }
		.executes { context ->
			context.source.sendSuccess(
				{ Component.literal("Usage: /qf questgen <prompt>. Quest generation AI: ${questGenerationSummary()}") },
				false
			)
			Command.SINGLE_SUCCESS
		}
		.then(
			Commands.argument("prompt", StringArgumentType.greedyString())
				.executes { context ->
					val prompt = StringArgumentType.getString(context, "prompt").trim()
					if (prompt.isBlank()) {
						context.source.sendFailure(Component.literal("Prompt cannot be blank."))
						return@executes 0
					}
					if (QuestGenerationService.generateQuestFromPrompt(context.source, prompt)) {
						Command.SINGLE_SUCCESS
					} else {
						0
					}
				}
		)

	private fun questGenerationConfigCommands() = Commands.literal("questgen")
		.executes { context ->
			context.source.sendSuccess(
				{ Component.literal("Quest generation AI: ${questGenerationSummary()}") },
				false
			)
			Command.SINGLE_SUCCESS
		}
		.then(
			Commands.literal("premium")
				.executes { context ->
					val config = ModConfig.update {
						it.ai.questGeneration.provider = Provider.OPEN_ROUTER.id
						it.ai.questGeneration.model = "openai/gpt-5"
						it.ai.questGeneration.maxResponseTokens = 16384
						it.ai.questGeneration.temperature = 0.35
						it.ai.questGeneration.useJsonSchema = true
						it.ai.questGeneration.requireStructuredOutputs = true
						it.ai.questGeneration.retryWithoutJsonSchema = true
					}
					context.source.sendSuccess(
						{ Component.literal("Quest generation now uses paid OpenRouter model ${config.ai.questGeneration.model}.") },
						true
					)
					Command.SINGLE_SUCCESS
				}
		)
		.then(
			Commands.literal("default")
				.executes { context ->
					val config = ModConfig.update {
						it.ai.questGeneration.provider = ""
						it.ai.questGeneration.model = ""
						it.ai.questGeneration.maxResponseTokens = 16384
						it.ai.questGeneration.temperature = 0.45
						it.ai.questGeneration.useJsonSchema = false
						it.ai.questGeneration.requireStructuredOutputs = false
						it.ai.questGeneration.retryWithoutJsonSchema = true
					}
					context.source.sendSuccess(
						{ Component.literal("Quest generation now follows the normal AI model: ${config.ai.selectedModel()}.") },
						true
					)
					Command.SINGLE_SUCCESS
				}
		)
		.then(
			Commands.literal("model")
				.then(
					Commands.argument("model", StringArgumentType.greedyString())
						.suggests { _, builder ->
							SharedSuggestionProvider.suggest(
								ModConfig.current.ai.openRouter.paidQuestModels.map { it.id },
								builder,
							)
						}
						.executes { context ->
							val requestedModel = StringArgumentType.getString(context, "model").trim()
							if (requestedModel.isBlank()) {
								context.source.sendFailure(Component.literal("Model id cannot be blank."))
								return@executes 0
							}
							val config = ModConfig.update {
								it.ai.questGeneration.provider = Provider.OPEN_ROUTER.id
								it.ai.questGeneration.model = requestedModel
								it.ai.questGeneration.maxResponseTokens = 16384
								it.ai.questGeneration.temperature = 0.35
								it.ai.questGeneration.useJsonSchema = true
								it.ai.questGeneration.requireStructuredOutputs = true
								it.ai.questGeneration.retryWithoutJsonSchema = true
							}
							context.source.sendSuccess(
								{ Component.literal("Quest generation model set to ${config.ai.questGeneration.model}.") },
								true
							)
							Command.SINGLE_SUCCESS
						}
				)
		)

	private fun questGenerationSummary(): String {
		val ai = ModConfig.current.ai
		val provider = ai.questGeneration.selectedProvider(ai.provider)
		val model = ai.questGeneration.selectedModel(ai.selectedModel())
		val schema = if (ai.questGeneration.useJsonSchema) "schema on" else "schema off"
		return "$provider/$model ($schema)"
	}

	// Admin-wand selection, visualization, and mode controls.
	private fun wandCommands() = Commands.literal("wand")
		.requires { source -> source.hasPermission(2) }
		.executes { context ->
			val player = context.source.playerOrException
			val stack = ItemStack(ModItems.ADMIN_WAND)
			if (!player.inventory.add(stack)) {
				player.drop(stack, false)
			}
			context.source.sendSuccess({ Component.literal("Given Quest Framework admin wand.") }, false)
			Command.SINGLE_SUCCESS
		}
		.then(
			Commands.literal("mode")
				.executes { context ->
					val player = context.source.playerOrException
					val state = WandSelections.state(player)
					context.source.sendSuccess({ Component.literal("Admin wand mode: ${state.mode.id}") }, false)
					Command.SINGLE_SUCCESS
				}
				.then(
					Commands.argument("mode", StringArgumentType.word())
						.suggests { _, builder ->
							SharedSuggestionProvider.suggest(WandMode.entries.map { it.id }, builder)
						}
						.executes { context ->
							val player = context.source.playerOrException
							val requested = StringArgumentType.getString(context, "mode")
							val mode = WandMode.byId(requested)
							if (mode == null) {
								context.source.sendFailure(Component.literal("Unknown wand mode: $requested"))
								return@executes 0
							}
							WandSelections.setMode(player, mode)
							Command.SINGLE_SUCCESS
						}
				)
		)
		.then(
			Commands.literal("selection")
				.executes { context ->
					val player = context.source.playerOrException
					val state = WandSelections.state(player)
					context.source.sendSuccess({ Component.literal("Admin wand selection: ${state.summary()}") }, false)
					state.regionSummary()?.let { region ->
						context.source.sendSuccess({ Component.literal(region) }, false)
					}
					Command.SINGLE_SUCCESS
				}
		)
		.then(
			Commands.literal("clear")
				.executes { context ->
					val player = context.source.playerOrException
					WandSelections.clear(player)
					Command.SINGLE_SUCCESS
				}
		)
		.then(
			Commands.literal("overlay")
				.requires { source -> source.hasPermission(2) && source.isPlayer }
				.executes { context ->
					val player = context.source.playerOrException
					val stack = selectedWand(player)
					if (stack == null) {
						context.source.sendFailure(Component.literal("Hold the admin wand first."))
						return@executes 0
					}
					val enabled = isWandOverlayEnabled(stack)
					context.source.sendSuccess({ Component.literal("Admin wand editor overlay: ${if (enabled) "on" else "off"}.") }, false)
					Command.SINGLE_SUCCESS
				}
				.then(
					Commands.argument("state", StringArgumentType.word())
						.suggests { _, builder -> SharedSuggestionProvider.suggest(listOf("on", "off"), builder) }
						.executes { context ->
							val player = context.source.playerOrException
							val stack = selectedWand(player)
							if (stack == null) {
								context.source.sendFailure(Component.literal("Hold the admin wand first."))
								return@executes 0
							}
							val requested = StringArgumentType.getString(context, "state").lowercase()
							val enabled = when (requested) {
								"on", "true", "yes", "1" -> true
								"off", "false", "no", "0" -> false
								else -> {
									context.source.sendFailure(Component.literal("Use on or off."))
									return@executes 0
								}
							}
							stack.orCreateTag.putBoolean(AdminWandItem.WAND_SHOW_EDITOR_OVERLAY_TAG, enabled)
							context.source.sendSuccess({ Component.literal("Admin wand editor overlay ${if (enabled) "enabled" else "disabled"}.") }, false)
							Command.SINGLE_SUCCESS
						}
				)
		)
		.then(
			Commands.literal("modes")
				.executes { context ->
					val modes = WandMode.entries.joinToString(", ") { "${it.id}=${it.label}" }
					context.source.sendSuccess({ Component.literal("Admin wand modes: $modes") }, false)
					Command.SINGLE_SUCCESS
				}
		)

	private fun selectedWand(player: net.minecraft.server.level.ServerPlayer): ItemStack? =
		when {
			player.mainHandItem.`is`(ModItems.ADMIN_WAND) -> player.mainHandItem
			player.offhandItem.`is`(ModItems.ADMIN_WAND) -> player.offhandItem
			else -> null
		}

	private fun isWandOverlayEnabled(stack: ItemStack): Boolean {
		val tag = stack.tag ?: return true
		return !tag.contains(AdminWandItem.WAND_SHOW_EDITOR_OVERLAY_TAG) ||
			tag.getBoolean(AdminWandItem.WAND_SHOW_EDITOR_OVERLAY_TAG)
	}

	// Named regions and anchors captured from wand selections.
	private fun placeCommands() = Commands.literal("place")
		.then(
			Commands.literal("list")
				.executes { context ->
					val places = PlaceRegistry.all()
					val message = if (places.isEmpty()) {
						"No Quest Framework places are configured."
					} else {
						places.joinToString("; ") { "${it.id}=${it.displayName} (${it.type})" }
					}
					context.source.sendSuccess({ Component.literal(message) }, false)
					Command.SINGLE_SUCCESS
				}
		)
		.then(
			Commands.literal("reload")
				.requires { source -> source.hasPermission(2) }
				.executes { context ->
					PlaceRegistry.reload()
					context.source.sendSuccess({ Component.literal("Reloaded ${PlaceRegistry.all().size} Quest Framework place(s).") }, true)
					Command.SINGLE_SUCCESS
				}
		)
		.then(
			Commands.literal("create")
				.requires { source -> source.hasPermission(2) && source.isPlayer }
				.then(
					Commands.argument("id", StringArgumentType.word())
						.then(
							Commands.argument("type", StringArgumentType.word())
								.suggests { _, builder ->
									SharedSuggestionProvider.suggest(listOf("place", "building", "region", "point", "spawn_area"), builder)
								}
								.then(
									Commands.argument("displayName", StringArgumentType.greedyString())
										.executes { context ->
											val player = context.source.playerOrException
											val state = WandSelections.state(player)
											val first = state.firstPos
											if (first == null) {
												context.source.sendFailure(Component.literal("Select position 1 with the admin wand first."))
												return@executes 0
											}
											val second = state.secondPos ?: first
											val place = PlaceDefinition().apply {
												id = StringArgumentType.getString(context, "id")
												type = StringArgumentType.getString(context, "type")
												displayName = StringArgumentType.getString(context, "displayName")
												dimension = state.dimension.ifBlank { player.level().dimension().location().toString() }
												bounds = PlaceBounds().apply {
													min = mutableListOf(first.x, first.y, first.z)
													max = mutableListOf(second.x, second.y, second.z)
												}
												aliases = mutableListOf(id)
												tags = mutableListOf(type)
											}
											val saved = PlaceRegistry.save(place)
											context.source.sendSuccess(
												{
													Component.literal(
														"Saved ${saved.type} ${saved.id} (${saved.displayName}) from wand selection.",
													)
												},
												true,
											)
											Command.SINGLE_SUCCESS
										}
								)
						)
				)
		)
		.then(anchorCommands("anchor"))

	// Quest lifecycle, definition editing, validation, and editor launch.
	private fun questCommands() = Commands.literal("quest")
		.then(
			Commands.literal("list")
				.executes { context ->
					val quests = QuestRegistry.all()
					val message = if (quests.isEmpty()) {
						"No Quest Framework quests are loaded."
					} else {
						quests.joinToString("; ") { "${it.id}=${it.title}" }
					}
					context.source.sendSuccess({ Component.literal(message) }, false)
					Command.SINGLE_SUCCESS
				}
		)
		.then(
			Commands.literal("reload")
				.requires { source -> source.hasPermission(2) }
				.executes { context ->
					QuestRegistry.reload()
					context.source.sendSuccess({ Component.literal("Reloaded ${QuestRegistry.all().size} Quest Framework quest(s).") }, true)
					Command.SINGLE_SUCCESS
				}
		)
		.then(
			Commands.literal("start")
				.requires { source -> source.isPlayer }
				.then(
					Commands.argument("quest", StringArgumentType.word())
						.suggests(::suggestLoadedQuestIds)
						.executes { context ->
							val player = context.source.playerOrException
							val questId = StringArgumentType.getString(context, "quest")
							val quest = QuestRegistry.find(questId)
							if (quest == null) {
								context.source.sendFailure(Component.literal("Unknown quest: $questId"))
								return@executes 0
							}
							val adminOverride = context.source.hasPermission(2)
							val validation = QuestValidator.validate(quest)
							if (adminOverride && !validation.isValid) {
								context.source.sendSuccess(
									{ Component.literal("Admin test override: starting '$questId' with ${validation.errors} validation error(s).").withStyle(ChatFormatting.YELLOW) },
									false,
								)
							}
							if (!QuestEngine.start(player, questId, allowInvalid = adminOverride)) {
								return@executes 0
							}
							Command.SINGLE_SUCCESS
						}
				)
		)
		.then(
			Commands.literal("status")
				.requires { source -> source.isPlayer }
				.executes { context ->
					context.source.sendSuccess({ Component.literal(QuestEngine.statusSummary(context.source.playerOrException)) }, false)
					Command.SINGLE_SUCCESS
				}
		)
		.then(
			Commands.literal("debug")
				.requires { source -> source.hasPermission(2) }
				.then(
					Commands.argument("quest", StringArgumentType.word())
						.suggests(::suggestLoadedQuestIds)
						.executes { context ->
							context.source.sendSuccess({ Component.literal(QuestEngine.debugSummary(StringArgumentType.getString(context, "quest"))) }, false)
							Command.SINGLE_SUCCESS
						}
				)
		)
		.then(
			Commands.literal("validate")
				.requires { source -> source.hasPermission(2) }
				.then(
					Commands.argument("quest", StringArgumentType.word())
						.suggests(::suggestLoadedQuestIds)
						.executes { context ->
							val questId = StringArgumentType.getString(context, "quest")
							val quest = QuestRegistry.find(questId)
							if (quest == null) {
								context.source.sendFailure(Component.literal("Unknown quest: $questId"))
								return@executes 0
							}

							val report = QuestValidator.validate(quest)
							context.source.sendSuccess({ Component.literal(report.summary()) }, false)
							report.issues.take(12).forEach { issue ->
								val prefix = if (issue.severity == QuestValidationSeverity.ERROR) "ERROR" else "WARN"
								val style = if (issue.severity == QuestValidationSeverity.ERROR) ChatFormatting.RED else ChatFormatting.YELLOW
								context.source.sendSuccess(
									{ Component.literal("[$prefix] ${issue.path}: ${issue.message}").withStyle(style) },
									false,
								)
							}
							val remaining = report.issues.size - 12
							if (remaining > 0) {
								context.source.sendSuccess({ Component.literal("...and $remaining more issue(s).") }, false)
							}
							if (report.isValid) Command.SINGLE_SUCCESS else 0
						}
				)
		)
		.then(
			Commands.literal("reset")
				.requires { source -> source.hasPermission(2) }
				.then(
					Commands.argument("player", EntityArgument.player())
						.then(
							Commands.argument("quest", StringArgumentType.word())
								.suggests(::suggestLoadedQuestIds)
								.executes { context ->
									val player = EntityArgument.getPlayer(context, "player")
									val quest = StringArgumentType.getString(context, "quest")
									QuestEngine.reset(context.source.server, player.uuid, quest)
									context.source.sendSuccess({ Component.literal("Reset quest $quest for ${player.scoreboardName}.") }, true)
									Command.SINGLE_SUCCESS
								}
						)
				)
		)

	private fun anchorCommands(name: String): LiteralArgumentBuilder<CommandSourceStack> = Commands.literal(name)
		.requires { source -> source.hasPermission(2) && source.isPlayer }
		.then(
			Commands.argument("place", StringArgumentType.word())
				.suggests { _, builder ->
					SharedSuggestionProvider.suggest(PlaceRegistry.all().map { it.id }, builder)
				}
				.then(
					Commands.argument("anchor", StringArgumentType.word())
						.executes { context ->
							val player = context.source.playerOrException
							val state = WandSelections.state(player)
							val pos = state.firstPos
							if (pos == null) {
								context.source.sendFailure(Component.literal("Select position 1 with the admin wand first."))
								return@executes 0
							}
							val place = PlaceRegistry.addAnchor(
								StringArgumentType.getString(context, "place"),
								StringArgumentType.getString(context, "anchor"),
								pos,
							)
							if (place == null) {
								context.source.sendFailure(Component.literal("Unknown place."))
								return@executes 0
							}
							context.source.sendSuccess(
								{
									Component.literal(
										"Saved anchor ${StringArgumentType.getString(context, "anchor")} on ${place.id} at ${pos.x},${pos.y},${pos.z}.",
									)
								},
								true,
							)
							Command.SINGLE_SUCCESS
						}
				)
		)

	// Quest-item definitions, player grants, textures, and tracked containers.
	private fun itemCommands() = Commands.literal("item")
		.then(
			Commands.literal("list")
				.then(
					Commands.argument("quest", StringArgumentType.word())
						.suggests(::suggestLoadedQuestIds)
						.executes { context ->
							val quest = QuestRegistry.find(StringArgumentType.getString(context, "quest"))
							if (quest == null) {
								context.source.sendFailure(Component.literal("Unknown quest."))
								return@executes 0
							}
							val items = quest.items.joinToString(", ") { "${it.id}=${it.displayName}/${it.behavior}" }.ifBlank { "none" }
							context.source.sendSuccess({ Component.literal("Quest items for ${quest.id}: $items") }, false)
							Command.SINGLE_SUCCESS
						}
				)
		)
		.then(
			Commands.literal("inspect")
				.requires { source -> source.hasPermission(2) && source.isPlayer }
				.executes { context ->
					val player = context.source.playerOrException
					context.source.sendSuccess({ Component.literal(QuestItemService.describeStack(player.mainHandItem)) }, false)
					Command.SINGLE_SUCCESS
				}
		)
		.then(
			Commands.literal("give")
				.requires { source -> source.hasPermission(2) }
				.then(
					Commands.argument("player", EntityArgument.player())
						.then(
							Commands.argument("quest", StringArgumentType.word())
								.suggests(::suggestLoadedQuestIds)
								.then(
									Commands.argument("item", StringArgumentType.word())
										.suggests(::suggestQuestItems)
										.executes { context ->
											val player = EntityArgument.getPlayer(context, "player")
											val quest = QuestRegistry.find(StringArgumentType.getString(context, "quest"))
											if (quest == null) {
												context.source.sendFailure(Component.literal("Unknown quest."))
												return@executes 0
											}
											val item = quest.item(StringArgumentType.getString(context, "item"))
											if (item == null) {
												context.source.sendFailure(Component.literal("Unknown quest item."))
												return@executes 0
											}
											val stack = QuestItemService.createStack(quest.id, item)
											if (!player.inventory.add(stack)) {
												player.drop(stack, false)
											}
											context.source.sendSuccess({ Component.literal("Gave ${item.displayName} to ${player.scoreboardName}.") }, true)
											Command.SINGLE_SUCCESS
										}
								)
						)
				)
		)
		.then(
			Commands.literal("count")
				.requires { source -> source.hasPermission(2) }
				.then(
					Commands.argument("player", EntityArgument.player())
						.then(
							Commands.argument("quest", StringArgumentType.word())
								.suggests(::suggestLoadedQuestIds)
								.then(
									Commands.argument("item", StringArgumentType.word())
										.suggests(::suggestQuestItems)
										.executes { context ->
											val player = EntityArgument.getPlayer(context, "player")
											val quest = QuestRegistry.find(StringArgumentType.getString(context, "quest"))
											if (quest == null) {
												context.source.sendFailure(Component.literal("Unknown quest."))
												return@executes 0
											}
											val item = quest.item(StringArgumentType.getString(context, "item"))
											if (item == null) {
												context.source.sendFailure(Component.literal("Unknown quest item."))
												return@executes 0
											}
											val count = QuestItemService.countQuestItem(player, quest.id, item.id)
											context.source.sendSuccess({ Component.literal("${player.scoreboardName} has $count x ${item.displayName}.") }, false)
											Command.SINGLE_SUCCESS
										}
								)
						)
				)
		)
		.then(
			Commands.literal("take")
				.requires { source -> source.hasPermission(2) }
				.then(
					Commands.argument("player", EntityArgument.player())
						.then(
							Commands.argument("quest", StringArgumentType.word())
								.suggests(::suggestLoadedQuestIds)
								.then(
									Commands.argument("item", StringArgumentType.word())
										.suggests(::suggestQuestItems)
										.then(
											Commands.argument("count", IntegerArgumentType.integer(1, 64))
												.executes { context ->
													val player = EntityArgument.getPlayer(context, "player")
													val quest = QuestRegistry.find(StringArgumentType.getString(context, "quest"))
													if (quest == null) {
														context.source.sendFailure(Component.literal("Unknown quest."))
														return@executes 0
													}
													val item = quest.item(StringArgumentType.getString(context, "item"))
													if (item == null) {
														context.source.sendFailure(Component.literal("Unknown quest item."))
														return@executes 0
													}
													val removed = QuestItemService.removeQuestItem(
														player,
														quest.id,
														item.id,
														IntegerArgumentType.getInteger(context, "count"),
													)
													context.source.sendSuccess({ Component.literal("Took $removed x ${item.displayName} from ${player.scoreboardName}.") }, true)
													Command.SINGLE_SUCCESS
												}
										)
								)
						)
				)
		)
		.then(
			Commands.literal("seed")
				.requires { source -> source.hasPermission(2) && source.isPlayer }
				.then(
					Commands.argument("quest", StringArgumentType.word())
						.suggests(::suggestLoadedQuestIds)
						.then(
							Commands.argument("item", StringArgumentType.word())
								.suggests(::suggestQuestItems)
								.then(
									Commands.argument("count", IntegerArgumentType.integer(1, 2304))
										.executes { context ->
											val player = context.source.playerOrException
											val pos = WandSelections.state(player).firstPos
											if (pos == null) {
												context.source.sendFailure(Component.literal("Select an inventory block with the admin wand first."))
												return@executes 0
											}
											val quest = QuestRegistry.find(StringArgumentType.getString(context, "quest"))
											if (quest == null) {
												context.source.sendFailure(Component.literal("Unknown quest."))
												return@executes 0
											}
											val item = quest.item(StringArgumentType.getString(context, "item"))
											if (item == null) {
												context.source.sendFailure(Component.literal("Unknown quest item."))
												return@executes 0
											}
											val container = player.level().getBlockEntity(pos) as? Container
											if (container == null) {
												context.source.sendFailure(Component.literal("Selected block is not an inventory block."))
												return@executes 0
											}
											val requested = IntegerArgumentType.getInteger(context, "count")
											val inserted = QuestItemService.insertQuestItem(container, quest.id, item, requested)
											if (inserted > 0) {
												QuestItemContainerRegistry.track(
													player.server,
													quest.id,
													item.id,
													requested,
													player.level().dimension().location().toString(),
													pos,
												)
											}
											context.source.sendSuccess(
												{
													Component.literal(
														"Seeded $inserted/$requested x ${item.displayName} into inventory block at ${pos.x},${pos.y},${pos.z}.",
													)
												},
												true,
											)
											Command.SINGLE_SUCCESS
										}
								)
						)
				)
		)
		.then(
			Commands.literal("count-container")
				.requires { source -> source.hasPermission(2) && source.isPlayer }
				.then(
					Commands.argument("quest", StringArgumentType.word())
						.suggests(::suggestLoadedQuestIds)
						.then(
							Commands.argument("item", StringArgumentType.word())
								.suggests(::suggestQuestItems)
								.executes { context ->
									val player = context.source.playerOrException
									val pos = WandSelections.state(player).firstPos
									if (pos == null) {
										context.source.sendFailure(Component.literal("Select an inventory block with the admin wand first."))
										return@executes 0
									}
									val quest = QuestRegistry.find(StringArgumentType.getString(context, "quest"))
									if (quest == null) {
										context.source.sendFailure(Component.literal("Unknown quest."))
										return@executes 0
									}
									val item = quest.item(StringArgumentType.getString(context, "item"))
									if (item == null) {
										context.source.sendFailure(Component.literal("Unknown quest item."))
										return@executes 0
									}
									val container = player.level().getBlockEntity(pos) as? Container
									if (container == null) {
										context.source.sendFailure(Component.literal("Selected block is not an inventory block."))
										return@executes 0
									}
									val count = QuestItemService.countQuestItem(container, quest.id, item.id)
									context.source.sendSuccess({ Component.literal("Selected container has $count x ${item.displayName}.") }, false)
									Command.SINGLE_SUCCESS
								}
						)
				)
		)
		.then(
			Commands.literal("take-container")
				.requires { source -> source.hasPermission(2) && source.isPlayer }
				.then(
					Commands.argument("quest", StringArgumentType.word())
						.suggests(::suggestLoadedQuestIds)
						.then(
							Commands.argument("item", StringArgumentType.word())
								.suggests(::suggestQuestItems)
								.then(
									Commands.argument("count", IntegerArgumentType.integer(1, 2304))
										.executes { context ->
											val player = context.source.playerOrException
											val pos = WandSelections.state(player).firstPos
											if (pos == null) {
												context.source.sendFailure(Component.literal("Select an inventory block with the admin wand first."))
												return@executes 0
											}
											val quest = QuestRegistry.find(StringArgumentType.getString(context, "quest"))
											if (quest == null) {
												context.source.sendFailure(Component.literal("Unknown quest."))
												return@executes 0
											}
											val item = quest.item(StringArgumentType.getString(context, "item"))
											if (item == null) {
												context.source.sendFailure(Component.literal("Unknown quest item."))
												return@executes 0
											}
											val container = player.level().getBlockEntity(pos) as? Container
											if (container == null) {
												context.source.sendFailure(Component.literal("Selected block is not an inventory block."))
												return@executes 0
											}
											val removed = QuestItemService.removeQuestItem(
												container,
												quest.id,
												item.id,
												IntegerArgumentType.getInteger(context, "count"),
											)
											context.source.sendSuccess({ Component.literal("Took $removed x ${item.displayName} from selected container.") }, true)
											Command.SINGLE_SUCCESS
										}
								)
						)
				)
		)
		.then(
			Commands.literal("cleanup-container")
				.requires { source -> source.hasPermission(2) && source.isPlayer }
				.then(
					Commands.argument("quest", StringArgumentType.word())
						.suggests(::suggestLoadedQuestIds)
						.executes { context ->
							val player = context.source.playerOrException
							val pos = WandSelections.state(player).firstPos
							if (pos == null) {
								context.source.sendFailure(Component.literal("Select an inventory block with the admin wand first."))
								return@executes 0
							}
							val container = player.level().getBlockEntity(pos) as? Container
							if (container == null) {
								context.source.sendFailure(Component.literal("Selected block is not an inventory block."))
								return@executes 0
							}
							val questId = StringArgumentType.getString(context, "quest")
							val changed = QuestItemService.cleanupQuestItems(container, questId)
							context.source.sendSuccess(
								{ Component.literal("Cleaned $changed quest item(s) from inventory block at ${pos.x},${pos.y},${pos.z}.") },
								true,
							)
							Command.SINGLE_SUCCESS
						}
				)
		)
		.then(
			Commands.literal("anchor")
				.requires { source -> source.hasPermission(2) && source.isPlayer }
				.then(
					Commands.argument("place", StringArgumentType.word())
						.suggests { _, builder ->
							SharedSuggestionProvider.suggest(PlaceRegistry.all().map { it.id }, builder)
						}
						.then(
							Commands.argument("anchor", StringArgumentType.word())
								.executes { context ->
									val player = context.source.playerOrException
									val state = WandSelections.state(player)
									val pos = state.firstPos
									if (pos == null) {
										context.source.sendFailure(Component.literal("Select position 1 with the admin wand first."))
										return@executes 0
									}
									val place = PlaceRegistry.addAnchor(
										StringArgumentType.getString(context, "place"),
										StringArgumentType.getString(context, "anchor"),
										pos,
									)
									if (place == null) {
										context.source.sendFailure(Component.literal("Unknown place."))
										return@executes 0
									}
									context.source.sendSuccess(
										{
											Component.literal(
												"Saved anchor ${StringArgumentType.getString(context, "anchor")} on ${place.id} at ${pos.x},${pos.y},${pos.z}.",
											)
										},
										true,
									)
									Command.SINGLE_SUCCESS
								}
						)
				)
		)

	// Per-stage mob groups and their quest-item drops.
	private fun mobSpawnCommands() = Commands.literal("mobspawn")
		.requires { source -> source.hasPermission(2) }
		.executes { context ->
			context.source.sendSuccess(
				{
					Component.literal(
						"Mob spawn commands: list/add/remove/clear/drop. Try /qf mobspawn list <quest> <stage>.",
					)
				},
				false,
			)
			Command.SINGLE_SUCCESS
		}
		.then(
			Commands.literal("list")
				.then(
					Commands.argument("quest", StringArgumentType.word())
						.suggests(::suggestLoadedQuestIds)
						.then(
							Commands.argument("stage", StringArgumentType.word())
								.suggests(::suggestQuestStages)
								.executes { context ->
									listMobSpawns(context.source, context)
								}
						)
				)
		)
		.then(
			Commands.literal("add")
				.then(
					Commands.argument("quest", StringArgumentType.word())
						.suggests(::suggestLoadedQuestIds)
						.then(
							Commands.argument("stage", StringArgumentType.word())
								.suggests(::suggestQuestStages)
								.then(
									Commands.argument("spawn", StringArgumentType.word())
										.then(
											Commands.argument("entityType", StringArgumentType.word())
												.suggests(::suggestEntityTypes)
												.then(
													Commands.argument("place", StringArgumentType.word())
														.suggests { _, builder ->
															SharedSuggestionProvider.suggest(PlaceRegistry.all().map { it.id }, builder)
														}
														.then(
															Commands.argument("anchor", StringArgumentType.word())
																.suggests(::suggestPlaceAnchors)
																.executes { context ->
																	saveMobSpawn(context.source, context, count = 1, radius = 2.0, displayName = "")
																}
																.then(
																	Commands.argument("count", IntegerArgumentType.integer(1, 64))
																		.executes { context ->
																			saveMobSpawn(
																				context.source,
																				context,
																				count = IntegerArgumentType.getInteger(context, "count"),
																				radius = 2.0,
																				displayName = "",
																			)
																		}
																		.then(
																			Commands.argument("radius", DoubleArgumentType.doubleArg(0.0, 32.0))
																				.executes { context ->
																					saveMobSpawn(
																						context.source,
																						context,
																						count = IntegerArgumentType.getInteger(context, "count"),
																						radius = DoubleArgumentType.getDouble(context, "radius"),
																						displayName = "",
																					)
																				}
																				.then(
																					Commands.argument("displayName", StringArgumentType.greedyString())
																						.executes { context ->
																							saveMobSpawn(
																								context.source,
																								context,
																								count = IntegerArgumentType.getInteger(context, "count"),
																								radius = DoubleArgumentType.getDouble(context, "radius"),
																								displayName = StringArgumentType.getString(context, "displayName"),
																							)
																						}
																				)
																		)
																)
														)
												)
										)
								)
						)
				)
		)
		.then(
			Commands.literal("remove")
				.then(
					Commands.argument("quest", StringArgumentType.word())
						.suggests(::suggestLoadedQuestIds)
						.then(
							Commands.argument("stage", StringArgumentType.word())
								.suggests(::suggestQuestStages)
								.then(
									Commands.argument("spawn", StringArgumentType.word())
										.suggests(::suggestMobSpawnIds)
										.executes { context ->
											removeMobSpawn(context.source, context)
										}
								)
						)
				)
		)
		.then(
			Commands.literal("clear")
				.then(
					Commands.argument("quest", StringArgumentType.word())
						.suggests(::suggestLoadedQuestIds)
						.then(
							Commands.argument("stage", StringArgumentType.word())
								.suggests(::suggestQuestStages)
								.executes { context ->
									clearMobSpawns(context.source, context)
								}
						)
				)
		)
		.then(mobSpawnDropCommands())

	private fun mobSpawnDropCommands(): LiteralArgumentBuilder<CommandSourceStack> = Commands.literal("drop")
		.then(
			Commands.literal("list")
				.then(
					Commands.argument("quest", StringArgumentType.word())
						.suggests(::suggestLoadedQuestIds)
						.then(
							Commands.argument("stage", StringArgumentType.word())
								.suggests(::suggestQuestStages)
								.then(
									Commands.argument("spawn", StringArgumentType.word())
										.suggests(::suggestMobSpawnIds)
										.executes { context ->
											listMobSpawnDrops(context.source, context)
										}
								)
						)
				)
		)
		.then(
			Commands.literal("add")
				.then(
					Commands.argument("quest", StringArgumentType.word())
						.suggests(::suggestLoadedQuestIds)
						.then(
							Commands.argument("stage", StringArgumentType.word())
								.suggests(::suggestQuestStages)
								.then(
									Commands.argument("spawn", StringArgumentType.word())
										.suggests(::suggestMobSpawnIds)
										.then(
											Commands.argument("item", StringArgumentType.word())
												.suggests(::suggestQuestItems)
												.executes { context ->
													saveMobSpawnDrop(context.source, context, count = 1, chancePercent = 100.0)
												}
												.then(
													Commands.argument("count", IntegerArgumentType.integer(1, 64))
														.executes { context ->
															saveMobSpawnDrop(
																context.source,
																context,
																count = IntegerArgumentType.getInteger(context, "count"),
																chancePercent = 100.0,
															)
														}
														.then(
															Commands.argument("chancePercent", DoubleArgumentType.doubleArg(0.0, 100.0))
																.executes { context ->
																	saveMobSpawnDrop(
																		context.source,
																		context,
																		count = IntegerArgumentType.getInteger(context, "count"),
																		chancePercent = DoubleArgumentType.getDouble(context, "chancePercent"),
																	)
																}
														)
												)
										)
								)
						)
				)
		)
		.then(
			Commands.literal("remove")
				.then(
					Commands.argument("quest", StringArgumentType.word())
						.suggests(::suggestLoadedQuestIds)
						.then(
							Commands.argument("stage", StringArgumentType.word())
								.suggests(::suggestQuestStages)
								.then(
									Commands.argument("spawn", StringArgumentType.word())
										.suggests(::suggestMobSpawnIds)
										.then(
											Commands.argument("item", StringArgumentType.word())
												.suggests(::suggestMobSpawnDropItems)
												.executes { context ->
													removeMobSpawnDrop(context.source, context)
												}
										)
								)
						)
				)
		)
		.then(
			Commands.literal("clear")
				.then(
					Commands.argument("quest", StringArgumentType.word())
						.suggests(::suggestLoadedQuestIds)
						.then(
							Commands.argument("stage", StringArgumentType.word())
								.suggests(::suggestQuestStages)
								.then(
									Commands.argument("spawn", StringArgumentType.word())
										.suggests(::suggestMobSpawnIds)
										.executes { context ->
											clearMobSpawnDrops(context.source, context)
										}
								)
						)
				)
		)

	private fun listMobSpawns(
		source: CommandSourceStack,
		context: com.mojang.brigadier.context.CommandContext<CommandSourceStack>,
	): Int {
		val (quest, stage) = findQuestStage(source, context) ?: return 0
		val message = stage.spawns
			.sortedBy { it.id }
			.joinToString("; ") { spawn ->
				val drops = spawn.drops
					.joinToString(", ") { drop -> "${drop.item}x${drop.count}@${formatChance(drop.chance)}" }
					.ifBlank { "no drops" }
				"${spawn.id}:${spawn.entityType} x${spawn.count} @ ${spawn.place}.${spawn.anchor} r=${spawn.radius}; drops=$drops"
			}
			.ifBlank { "No mob spawns for ${quest.id}/${stage.id}." }
		source.sendSuccess({ Component.literal(message) }, false)
		return Command.SINGLE_SUCCESS
	}

	private fun saveMobSpawn(
		source: CommandSourceStack,
		context: com.mojang.brigadier.context.CommandContext<CommandSourceStack>,
		count: Int,
		radius: Double,
		displayName: String,
	): Int {
		val (quest, stage) = findQuestStage(source, context) ?: return 0
		val entityType = StringArgumentType.getString(context, "entityType").lowercase()
		if (!knownEntityTypeId(entityType)) {
			source.sendFailure(Component.literal("Unknown entity type: $entityType"))
			return 0
		}

		val spawn = QuestMobSpawn().apply {
			id = StringArgumentType.getString(context, "spawn")
			this.entityType = entityType
			this.count = count
			place = StringArgumentType.getString(context, "place")
			anchor = StringArgumentType.getString(context, "anchor")
			this.radius = radius
			this.displayName = displayName
		}.normalize()

		if (PlaceRegistry.anchorPosition(spawn.place, spawn.anchor) == null) {
			source.sendFailure(Component.literal("Unknown place anchor: ${spawn.place}.${spawn.anchor}"))
			return 0
		}

		stage.spawns.removeIf { it.id == spawn.id }
		stage.spawns.add(spawn)
		QuestRegistry.save(quest)
		source.sendSuccess(
			{
				Component.literal(
					"Saved mob spawn ${spawn.id}:${spawn.entityType} x${spawn.count} on ${quest.id}/${stage.id} at ${spawn.place}.${spawn.anchor}.",
				)
			},
			true,
		)
		return Command.SINGLE_SUCCESS
	}

	private fun removeMobSpawn(
		source: CommandSourceStack,
		context: com.mojang.brigadier.context.CommandContext<CommandSourceStack>,
	): Int {
		val (quest, stage) = findQuestStage(source, context) ?: return 0
		val spawnId = QuestDefinition.sanitizeId(StringArgumentType.getString(context, "spawn"), "")
		val removed = stage.spawns.removeIf { it.id == spawnId }
		if (!removed) {
			source.sendFailure(Component.literal("Unknown mob spawn: $spawnId"))
			return 0
		}
		QuestRegistry.save(quest)
		source.sendSuccess({ Component.literal("Removed mob spawn $spawnId from ${quest.id}/${stage.id}.") }, true)
		return Command.SINGLE_SUCCESS
	}

	private fun clearMobSpawns(
		source: CommandSourceStack,
		context: com.mojang.brigadier.context.CommandContext<CommandSourceStack>,
	): Int {
		val (quest, stage) = findQuestStage(source, context) ?: return 0
		val removed = stage.spawns.size
		stage.spawns.clear()
		QuestRegistry.save(quest)
		source.sendSuccess({ Component.literal("Cleared $removed mob spawn(s) from ${quest.id}/${stage.id}.") }, true)
		return Command.SINGLE_SUCCESS
	}

	private fun listMobSpawnDrops(
		source: CommandSourceStack,
		context: com.mojang.brigadier.context.CommandContext<CommandSourceStack>,
	): Int {
		val (_, _, spawn) = findMobSpawn(source, context) ?: return 0
		val message = spawn.drops
			.joinToString("; ") { drop -> "${drop.item} x${drop.count} @ ${formatChance(drop.chance)}" }
			.ifBlank { "No drops for mob spawn ${spawn.id}." }
		source.sendSuccess({ Component.literal(message) }, false)
		return Command.SINGLE_SUCCESS
	}

	private fun saveMobSpawnDrop(
		source: CommandSourceStack,
		context: com.mojang.brigadier.context.CommandContext<CommandSourceStack>,
		count: Int,
		chancePercent: Double,
	): Int {
		val (quest, stage, spawn) = findMobSpawn(source, context) ?: return 0
		val itemId = QuestDefinition.sanitizeId(StringArgumentType.getString(context, "item"), "")
		if (quest.item(itemId) == null) {
			source.sendFailure(Component.literal("Unknown quest item: $itemId"))
			return 0
		}

		val drop = QuestMobDrop().apply {
			item = itemId
			this.count = count
			chance = chancePercent / 100.0
		}.normalize()

		spawn.drops.removeIf { it.item == drop.item }
		spawn.drops.add(drop)
		QuestRegistry.save(quest)
		source.sendSuccess(
			{
				Component.literal(
					"Saved ${drop.item} x${drop.count} drop at ${formatChance(drop.chance)} for ${quest.id}/${stage.id}/${spawn.id}.",
				)
			},
			true,
		)
		return Command.SINGLE_SUCCESS
	}

	private fun removeMobSpawnDrop(
		source: CommandSourceStack,
		context: com.mojang.brigadier.context.CommandContext<CommandSourceStack>,
	): Int {
		val (quest, stage, spawn) = findMobSpawn(source, context) ?: return 0
		val itemId = QuestDefinition.sanitizeId(StringArgumentType.getString(context, "item"), "")
		val removed = spawn.drops.removeIf { it.item == itemId }
		if (!removed) {
			source.sendFailure(Component.literal("Unknown drop item: $itemId"))
			return 0
		}
		QuestRegistry.save(quest)
		source.sendSuccess({ Component.literal("Removed drop $itemId from ${quest.id}/${stage.id}/${spawn.id}.") }, true)
		return Command.SINGLE_SUCCESS
	}

	private fun clearMobSpawnDrops(
		source: CommandSourceStack,
		context: com.mojang.brigadier.context.CommandContext<CommandSourceStack>,
	): Int {
		val (quest, stage, spawn) = findMobSpawn(source, context) ?: return 0
		val removed = spawn.drops.size
		spawn.drops.clear()
		QuestRegistry.save(quest)
		source.sendSuccess({ Component.literal("Cleared $removed drop(s) from ${quest.id}/${stage.id}/${spawn.id}.") }, true)
		return Command.SINGLE_SUCCESS
	}

	private fun findQuestStage(
		source: CommandSourceStack,
		context: com.mojang.brigadier.context.CommandContext<CommandSourceStack>,
	): Pair<QuestDefinition, QuestStage>? {
		val questId = StringArgumentType.getString(context, "quest")
		val quest = QuestRegistry.find(questId)
		if (quest == null) {
			source.sendFailure(Component.literal("Unknown quest: $questId"))
			return null
		}
		val stageId = StringArgumentType.getString(context, "stage")
		val stage = quest.stage(stageId)
		if (stage == null) {
			source.sendFailure(Component.literal("Unknown stage: $stageId"))
			return null
		}
		return quest to stage
	}

	private fun findMobSpawn(
		source: CommandSourceStack,
		context: com.mojang.brigadier.context.CommandContext<CommandSourceStack>,
	): Triple<QuestDefinition, QuestStage, QuestMobSpawn>? {
		val (quest, stage) = findQuestStage(source, context) ?: return null
		val spawnId = QuestDefinition.sanitizeId(StringArgumentType.getString(context, "spawn"), "")
		val spawn = stage.spawns.firstOrNull { it.id == spawnId }
		if (spawn == null) {
			source.sendFailure(Component.literal("Unknown mob spawn: $spawnId"))
			return null
		}
		return Triple(quest, stage, spawn)
	}

	private fun knownEntityTypeId(id: String): Boolean {
		val location = ResourceLocation.tryParse(id) ?: return false
		return BuiltInRegistries.ENTITY_TYPE.getOptional(location).isPresent
	}

	private fun formatChance(chance: Double): String =
		"${"%.0f".format(chance.coerceIn(0.0, 1.0) * 100.0)}%"

	// Delayed stage actions performed by NPCs or world blocks.
	private fun interactionCommands() = Commands.literal("interaction")
		.requires { source -> source.hasPermission(2) }
		.then(
			Commands.literal("list")
				.then(
					Commands.argument("quest", StringArgumentType.word())
						.suggests(::suggestLoadedQuestIds)
						.then(
							Commands.argument("stage", StringArgumentType.word())
								.suggests(::suggestQuestStages)
								.executes { context ->
									val quest = QuestRegistry.find(StringArgumentType.getString(context, "quest"))
									if (quest == null) {
										context.source.sendFailure(Component.literal("Unknown quest."))
										return@executes 0
									}
									val stage = quest.stage(StringArgumentType.getString(context, "stage"))
									if (stage == null) {
										context.source.sendFailure(Component.literal("Unknown stage."))
										return@executes 0
									}
									val message = stage.interactions
										.sortedBy { it.id }
										.joinToString("; ") { action ->
											val target = if (action.place.isBlank()) "no target" else "${action.place}.${action.anchor}"
											"${action.id}:${action.type} -> $target delay=${action.delayTicks}"
										}
										.ifBlank { "No interactions for ${quest.id}/${stage.id}." }
									context.source.sendSuccess({ Component.literal(message) }, false)
									Command.SINGLE_SUCCESS
								}
						)
				)
		)
		.then(
			Commands.literal("clear")
				.then(
					Commands.argument("quest", StringArgumentType.word())
						.suggests(::suggestLoadedQuestIds)
						.then(
							Commands.argument("stage", StringArgumentType.word())
								.suggests(::suggestQuestStages)
								.executes { context ->
									val quest = QuestRegistry.find(StringArgumentType.getString(context, "quest"))
									if (quest == null) {
										context.source.sendFailure(Component.literal("Unknown quest."))
										return@executes 0
									}
									val stage = quest.stage(StringArgumentType.getString(context, "stage"))
									if (stage == null) {
										context.source.sendFailure(Component.literal("Unknown stage."))
										return@executes 0
									}
									val removed = stage.interactions.size
									stage.interactions.clear()
									QuestRegistry.save(quest)
									context.source.sendSuccess({ Component.literal("Cleared $removed interaction(s) from ${quest.id}/${stage.id}.") }, true)
									Command.SINGLE_SUCCESS
								}
						)
				)
		)
		.then(
			Commands.literal("add")
				.then(
					Commands.argument("quest", StringArgumentType.word())
						.suggests(::suggestLoadedQuestIds)
						.then(
							Commands.argument("stage", StringArgumentType.word())
								.suggests(::suggestQuestStages)
								.then(
									Commands.argument("id", StringArgumentType.word())
										.then(
											Commands.argument("type", StringArgumentType.word())
												.suggests(::suggestInteractionTypes)
												.then(
													Commands.argument("place", StringArgumentType.word())
														.suggests { _, builder ->
															SharedSuggestionProvider.suggest(PlaceRegistry.all().map { it.id }, builder)
														}
														.then(
															Commands.argument("anchor", StringArgumentType.word())
																.suggests(::suggestPlaceAnchors)
																.executes { context ->
																	saveInteraction(context.source, context, delayTicks = 0)
																}
																.then(
																	Commands.argument("delayTicks", IntegerArgumentType.integer(0, 20 * 60 * 10))
																		.executes { context ->
																			saveInteraction(
																				context.source,
																				context,
																				IntegerArgumentType.getInteger(context, "delayTicks"),
																			)
																		}
																)
														)
												)
										)
								)
						)
				)
		)

	private fun saveInteraction(
		source: CommandSourceStack,
		context: com.mojang.brigadier.context.CommandContext<CommandSourceStack>,
		delayTicks: Int,
	): Int {
		val quest = QuestRegistry.find(StringArgumentType.getString(context, "quest"))
		if (quest == null) {
			source.sendFailure(Component.literal("Unknown quest."))
			return 0
		}
		val stage = quest.stage(StringArgumentType.getString(context, "stage"))
		if (stage == null) {
			source.sendFailure(Component.literal("Unknown stage."))
			return 0
		}

		val action = QuestInteractionAction().apply {
			id = StringArgumentType.getString(context, "id")
			type = StringArgumentType.getString(context, "type")
			place = StringArgumentType.getString(context, "place")
			anchor = StringArgumentType.getString(context, "anchor")
			this.delayTicks = delayTicks
		}.normalize()

		stage.interactions.removeIf { it.id == action.id }
		stage.interactions.add(action)
		QuestRegistry.save(quest)
		source.sendSuccess(
			{
				Component.literal(
					"Saved interaction ${action.id}:${action.type} on ${quest.id}/${stage.id} at ${action.place}.${action.anchor}.",
				)
			},
			true,
		)
		return Command.SINGLE_SUCCESS
	}

	// Persistent quest NPC identity, dialogue, placement, and movement paths.
	private fun npcCommands() = Commands.literal("npc")
		.then(
			Commands.literal("list")
				.executes { context ->
					val npcs = QuestNpcRegistry.all()
					val message = if (npcs.isEmpty()) {
						"No Quest Framework NPCs are configured."
					} else {
						npcs.joinToString("; ") { "${it.questId}/${it.npcId}=${it.displayName}" }
					}
					context.source.sendSuccess({ Component.literal(message) }, false)
					Command.SINGLE_SUCCESS
				}
		)
		.then(
			Commands.literal("reload")
				.requires { source -> source.hasPermission(2) }
				.executes { context ->
					QuestNpcRegistry.reload()
					context.source.sendSuccess({ Component.literal("Reloaded ${QuestNpcRegistry.all().size} Quest Framework NPC(s).") }, true)
					Command.SINGLE_SUCCESS
				}
		)
		.then(
			Commands.literal("look")
				.requires { source -> source.hasPermission(2) }
				.then(
					Commands.argument("quest", StringArgumentType.word())
						.then(
							Commands.argument("npc", StringArgumentType.word())
								.then(
									Commands.argument("enabled", BoolArgumentType.bool())
										.executes { context ->
											val questId = StringArgumentType.getString(context, "quest")
											val npcId = StringArgumentType.getString(context, "npc")
											val enabled = BoolArgumentType.getBool(context, "enabled")
											val npc = QuestNpcRegistry.find(questId, npcId)
											if (npc == null) {
												context.source.sendFailure(Component.literal("NPC not found."))
												return@executes 0
											}
											npc.lookAtPlayer = enabled
											QuestNpcRegistry.save(npc)
											context.source.sendSuccess({ Component.literal("Set lookAtPlayer=$enabled for ${npc.displayName}.") }, true)
											Command.SINGLE_SUCCESS
										}
								)
						)
				)
		)
		.then(
			Commands.literal("wander")
				.requires { source -> source.hasPermission(2) }
				.then(
					Commands.argument("quest", StringArgumentType.word())
						.then(
							Commands.argument("npc", StringArgumentType.word())
								.then(
									Commands.argument("enabled", BoolArgumentType.bool())
										.executes { context ->
											val questId = StringArgumentType.getString(context, "quest")
											val npcId = StringArgumentType.getString(context, "npc")
											val enabled = BoolArgumentType.getBool(context, "enabled")
											val npc = QuestNpcRegistry.find(questId, npcId)
											if (npc == null) {
												context.source.sendFailure(Component.literal("NPC not found."))
												return@executes 0
											}
											npc.wanderMode = enabled
											QuestNpcRegistry.save(npc)
											context.source.sendSuccess({ Component.literal("Set wanderMode=$enabled for ${npc.displayName}.") }, true)
											Command.SINGLE_SUCCESS
										}
										.then(
											Commands.argument("radius", DoubleArgumentType.doubleArg(2.0, 64.0))
												.executes { context ->
													val questId = StringArgumentType.getString(context, "quest")
													val npcId = StringArgumentType.getString(context, "npc")
													val enabled = BoolArgumentType.getBool(context, "enabled")
													val radius = DoubleArgumentType.getDouble(context, "radius")
													val npc = QuestNpcRegistry.find(questId, npcId)
													if (npc == null) {
														context.source.sendFailure(Component.literal("NPC not found."))
														return@executes 0
													}
													npc.wanderMode = enabled
													npc.wanderRadius = radius
													QuestNpcRegistry.save(npc)
													context.source.sendSuccess({ Component.literal("Set wanderMode=$enabled (radius=$radius) for ${npc.displayName}.") }, true)
													Command.SINGLE_SUCCESS
												}
										)
								)
						)
				)
		)
		.then(
			Commands.literal("create")
				.requires { source -> source.hasPermission(2) && source.isPlayer }
				.then(
					Commands.argument("quest", StringArgumentType.word())
						.then(
							Commands.argument("npc", StringArgumentType.word())
								.then(
									Commands.argument("displayName", StringArgumentType.greedyString())
										.executes { context ->
											val player = context.source.playerOrException
											val npc = QuestNpcRegistry.createAtPlayer(
												player,
												StringArgumentType.getString(context, "quest"),
												StringArgumentType.getString(context, "npc"),
												StringArgumentType.getString(context, "displayName"),
											)
											context.source.sendSuccess(
												{
													Component.literal(
														"Created NPC ${npc.questId}/${npc.npcId} as ${npc.displayName}. Use /qf npc talk ${npc.questId} ${npc.npcId} <message>",
													)
												},
												true,
											)
											Command.SINGLE_SUCCESS
										}
								)
						)
				)
		)
		.then(
			Commands.literal("adopt")
				.requires { source -> source.hasPermission(2) && source.isPlayer }
				.then(
					Commands.argument("quest", StringArgumentType.word())
						.then(
							Commands.argument("npc", StringArgumentType.word())
								.then(
									Commands.argument("displayName", StringArgumentType.greedyString())
										.executes { context ->
											val player = context.source.playerOrException
											val npc = QuestNpcRegistry.adoptSelectedEntity(
												player,
												StringArgumentType.getString(context, "quest"),
												StringArgumentType.getString(context, "npc"),
												StringArgumentType.getString(context, "displayName"),
											)
											if (npc == null) {
												context.source.sendFailure(Component.literal("Select a mob with the admin wand first."))
												return@executes 0
											}
											context.source.sendSuccess(
												{
													Component.literal(
														"Adopted selected ${npc.entityType} as NPC ${npc.questId}/${npc.npcId} (${npc.displayName}).",
													)
												},
												true,
											)
											Command.SINGLE_SUCCESS
										}
								)
						)
				)
		)
		.then(
			Commands.literal("place")
				.requires { source -> source.hasPermission(2) && source.isPlayer }
				.then(
					Commands.argument("quest", StringArgumentType.word())
						.suggests(::suggestQuestIds)
						.then(
							Commands.argument("npc", StringArgumentType.word())
								.suggests(::suggestNpcIds)
								.executes { context ->
									val player = context.source.playerOrException
									val npc = QuestNpcRegistry.placeAtPlayer(
										player,
										StringArgumentType.getString(context, "quest"),
										StringArgumentType.getString(context, "npc"),
									)
									if (npc == null) {
										context.source.sendFailure(Component.literal("Unknown quest NPC. Try /qf npc reload first."))
										return@executes 0
									}
									context.source.sendSuccess(
										{
											Component.literal(
												"Placed ${npc.questId}/${npc.npcId} and set its start position.",
											)
										},
										true,
									)
									Command.SINGLE_SUCCESS
								}
						)
				)
		)
		.then(npcStartCommands())
		.then(
			Commands.literal("waypoint")
				.requires { source -> source.hasPermission(2) && source.isPlayer }
				.then(
					Commands.argument("quest", StringArgumentType.word())
						.suggests(::suggestLoadedQuestIds)
						.then(
							Commands.argument("npc", StringArgumentType.word())
								.suggests(::suggestNpcIds)
								.then(
									Commands.argument("stage", StringArgumentType.word())
										.suggests(::suggestQuestStages)
										.then(
											Commands.argument("name", StringArgumentType.word())
												.executes { context ->
													val player = context.source.playerOrException
													val state = WandSelections.state(player)
													val pos = state.firstPos
													if (pos == null) {
														context.source.sendFailure(Component.literal("Select position 1 with the admin wand first."))
														return@executes 0
													}
													val npc = QuestNpcRegistry.addMovementStep(
														player,
														StringArgumentType.getString(context, "quest"),
														StringArgumentType.getString(context, "npc"),
														StringArgumentType.getString(context, "stage"),
														StringArgumentType.getString(context, "name"),
														pos,
													)
													if (npc == null) {
														context.source.sendFailure(Component.literal("Unknown quest NPC."))
														return@executes 0
													}
													context.source.sendSuccess(
														{
															Component.literal(
																"Saved waypoint ${StringArgumentType.getString(context, "name")} for ${npc.questId}/${npc.npcId} at stage ${StringArgumentType.getString(context, "stage")}.",
															)
														},
														true,
													)
													Command.SINGLE_SUCCESS
												}
										)
								)
						)
				)
		)
		.then(npcPathCommands())
		.then(npcSetCommand("personality"))
		.then(npcSetCommand("description"))
		.then(npcSetCommand("style"))
		.then(npcSetCommand("fallback"))
		.then(npcSetCommand("role"))
		.then(
			Commands.literal("respawn")
				.requires { source -> source.hasPermission(2) }
				.then(
					Commands.argument("quest", StringArgumentType.word())
						.suggests(::suggestQuestIds)
						.then(
							Commands.argument("npc", StringArgumentType.word())
								.suggests(::suggestNpcIds)
								.executes { context ->
									val npc = QuestNpcRegistry.find(
										StringArgumentType.getString(context, "quest"),
										StringArgumentType.getString(context, "npc"),
									)
									if (npc == null) {
										context.source.sendFailure(Component.literal("Unknown quest NPC."))
										return@executes 0
									}
									val entity = QuestNpcRegistry.spawn(context.source.server, npc, replaceExisting = true)
									if (entity == null) {
										context.source.sendFailure(Component.literal("Could not respawn ${npc.questId}/${npc.npcId}; dimension ${npc.dimension} is not loaded."))
										return@executes 0
									}
									context.source.sendSuccess({ Component.literal("Respawned ${npc.questId}/${npc.npcId}.") }, true)
									Command.SINGLE_SUCCESS
								}
						)
				)
		)
		.then(
			Commands.literal("talk")
				.requires { source -> source.isPlayer }
				.then(
					Commands.argument("quest", StringArgumentType.word())
						.suggests(::suggestQuestIds)
						.then(
							Commands.argument("npc", StringArgumentType.word())
								.suggests(::suggestNpcIds)
								.then(
									Commands.argument("message", StringArgumentType.greedyString())
										.executes { context ->
											val player = context.source.playerOrException
											val npc = QuestNpcRegistry.find(
												StringArgumentType.getString(context, "quest"),
												StringArgumentType.getString(context, "npc"),
											)
											if (npc == null) {
												context.source.sendFailure(Component.literal("Unknown quest NPC."))
												return@executes 0
											}

											context.source.sendSuccess({ Component.literal("${player.scoreboardName}: ${StringArgumentType.getString(context, "message")}") }, false)
											NpcDialogueService.reply(npc, player, StringArgumentType.getString(context, "message"))
												.thenAccept { reply ->
													context.source.server.execute {
														player.sendSystemMessage(Component.literal(reply))
													}
												}
											Command.SINGLE_SUCCESS
										}
								)
						)
								)
		)

	private fun npcStartCommands(): LiteralArgumentBuilder<CommandSourceStack> = Commands.literal("start")
		.requires { source -> source.hasPermission(2) }
		.then(
			Commands.literal("set")
				.requires { source -> source.isPlayer }
				.then(
					Commands.argument("quest", StringArgumentType.word())
						.suggests(::suggestQuestIds)
						.then(
							Commands.argument("npc", StringArgumentType.word())
								.suggests(::suggestNpcIds)
								.executes { context ->
									val player = context.source.playerOrException
									val npc = QuestNpcRegistry.setStartAtPlayer(
										player,
										StringArgumentType.getString(context, "quest"),
										StringArgumentType.getString(context, "npc"),
									)
									if (npc == null) {
										context.source.sendFailure(Component.literal("Unknown quest NPC."))
										return@executes 0
									}
									context.source.sendSuccess(
										{
											Component.literal(
												"Set start for ${npc.questId}/${npc.npcId} at your position.",
											)
										},
										true,
									)
									Command.SINGLE_SUCCESS
								}
						)
				)
		)
		.then(
			Commands.literal("return")
				.then(
					Commands.argument("quest", StringArgumentType.word())
						.suggests(::suggestQuestIds)
						.then(
							Commands.argument("npc", StringArgumentType.word())
								.suggests(::suggestNpcIds)
								.executes { context ->
									val npc = QuestNpcRegistry.returnToStart(
										context.source.server,
										StringArgumentType.getString(context, "quest"),
										StringArgumentType.getString(context, "npc"),
									)
									if (npc == null) {
										context.source.sendFailure(Component.literal("Unknown quest NPC."))
										return@executes 0
									}
									context.source.sendSuccess({ Component.literal("Returned ${npc.questId}/${npc.npcId} to start.") }, true)
									Command.SINGLE_SUCCESS
								}
						)
				)
		)
		.then(
			Commands.literal("info")
				.then(
					Commands.argument("quest", StringArgumentType.word())
						.suggests(::suggestQuestIds)
						.then(
							Commands.argument("npc", StringArgumentType.word())
								.suggests(::suggestNpcIds)
								.executes { context ->
									val summary = QuestNpcRegistry.startSummary(
										StringArgumentType.getString(context, "quest"),
										StringArgumentType.getString(context, "npc"),
									)
									if (summary == null) {
										context.source.sendFailure(Component.literal("Unknown quest NPC."))
										return@executes 0
									}
									context.source.sendSuccess({ Component.literal(summary) }, false)
									Command.SINGLE_SUCCESS
								}
						)
				)
		)

	private fun npcPathCommands(): LiteralArgumentBuilder<CommandSourceStack> = Commands.literal("path")
		.requires { source -> source.hasPermission(2) }
		.then(
			Commands.literal("add")
				.requires { source -> source.isPlayer }
				.then(
					Commands.argument("quest", StringArgumentType.word())
						.suggests(::suggestLoadedQuestIds)
						.then(
							Commands.argument("npc", StringArgumentType.word())
								.suggests(::suggestNpcIds)
								.then(
									Commands.argument("stage", StringArgumentType.word())
										.suggests(::suggestQuestStages)
										.then(
											Commands.argument("name", StringArgumentType.word())
												.executes { context ->
													val player = context.source.playerOrException
													val pos = WandSelections.state(player).firstPos
													if (pos == null) {
														context.source.sendFailure(Component.literal("Select position 1 with the admin wand first."))
														return@executes 0
													}

													val quest = StringArgumentType.getString(context, "quest")
													val npcId = StringArgumentType.getString(context, "npc")
													val stage = StringArgumentType.getString(context, "stage")
													val npc = QuestNpcRegistry.appendMovementNode(
														player,
														quest,
														npcId,
														stage,
														StringArgumentType.getString(context, "name"),
														pos,
													)
													if (npc == null) {
														context.source.sendFailure(Component.literal("Unknown quest NPC."))
														return@executes 0
													}

													context.source.sendSuccess(
														{
															Component.literal(
																"Added path node for ${npc.questId}/${npc.npcId} at stage ${QuestRegistry.find(quest)?.stage(stage)?.id ?: stage}.",
															)
														},
														true,
													)
													Command.SINGLE_SUCCESS
												}
										)
								)
						)
				)
		)
		.then(
			Commands.literal("list")
				.then(
					Commands.argument("quest", StringArgumentType.word())
						.suggests(::suggestLoadedQuestIds)
						.then(
							Commands.argument("npc", StringArgumentType.word())
								.suggests(::suggestNpcIds)
								.then(
									Commands.argument("stage", StringArgumentType.word())
										.suggests(::suggestQuestStages)
										.executes { context ->
											val summary = QuestNpcRegistry.movementSummary(
												StringArgumentType.getString(context, "quest"),
												StringArgumentType.getString(context, "npc"),
												StringArgumentType.getString(context, "stage"),
											)
											if (summary == null) {
												context.source.sendFailure(Component.literal("Unknown quest NPC."))
												return@executes 0
											}
											context.source.sendSuccess({ Component.literal(summary) }, false)
											Command.SINGLE_SUCCESS
										}
								)
						)
				)
		)
		.then(
			Commands.literal("clear")
				.then(
					Commands.argument("quest", StringArgumentType.word())
						.suggests(::suggestLoadedQuestIds)
						.then(
							Commands.argument("npc", StringArgumentType.word())
								.suggests(::suggestNpcIds)
								.then(
									Commands.argument("stage", StringArgumentType.word())
										.suggests(::suggestQuestStages)
										.executes { context ->
											val removed = QuestNpcRegistry.clearMovementStage(
												StringArgumentType.getString(context, "quest"),
												StringArgumentType.getString(context, "npc"),
												StringArgumentType.getString(context, "stage"),
											)
											if (removed == null) {
												context.source.sendFailure(Component.literal("Unknown quest NPC."))
												return@executes 0
											}
											context.source.sendSuccess({ Component.literal("Cleared $removed path node(s).") }, true)
											Command.SINGLE_SUCCESS
										}
								)
						)
				)
		)

	private fun npcSetCommand(field: String): LiteralArgumentBuilder<CommandSourceStack> = Commands.literal(field)
		.requires { source -> source.hasPermission(2) }
		.then(
			Commands.argument("quest", StringArgumentType.word())
				.suggests(::suggestQuestIds)
				.then(
					Commands.argument("npc", StringArgumentType.word())
						.suggests(::suggestNpcIds)
						.then(
							Commands.argument("value", StringArgumentType.greedyString())
								.executes { context ->
									val npc = QuestNpcRegistry.updateTextField(
										StringArgumentType.getString(context, "quest"),
										StringArgumentType.getString(context, "npc"),
										field,
										StringArgumentType.getString(context, "value"),
									)
									if (npc == null) {
										context.source.sendFailure(Component.literal("Unknown quest NPC or field."))
										return@executes 0
									}
									context.source.sendSuccess({ Component.literal("Updated $field for ${npc.questId}/${npc.npcId}.") }, true)
									Command.SINGLE_SUCCESS
								}
						)
				)
		)

	private fun suggestEntityTypes(
		context: com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack>,
		builder: com.mojang.brigadier.suggestion.SuggestionsBuilder,
	) = SharedSuggestionProvider.suggest(
		BuiltInRegistries.ENTITY_TYPE.keySet().map { it.toString() },
		builder,
	)

	private fun suggestMobSpawnIds(
		context: com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack>,
		builder: com.mojang.brigadier.suggestion.SuggestionsBuilder,
	): java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> {
		val questId = runCatching { StringArgumentType.getString(context, "quest") }.getOrNull()
		val stageId = runCatching { StringArgumentType.getString(context, "stage") }.getOrNull()
		val spawnIds = questId
			?.let { quest -> stageId?.let { stage -> QuestRegistry.find(quest)?.stage(stage)?.spawns?.map { it.id } } }
			.orEmpty()
		return SharedSuggestionProvider.suggest(spawnIds, builder)
	}

	private fun suggestMobSpawnDropItems(
		context: com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack>,
		builder: com.mojang.brigadier.suggestion.SuggestionsBuilder,
	): java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> {
		val questId = runCatching { StringArgumentType.getString(context, "quest") }.getOrNull()
		val stageId = runCatching { StringArgumentType.getString(context, "stage") }.getOrNull()
		val spawnId = runCatching { StringArgumentType.getString(context, "spawn") }.getOrNull()
			?.let { QuestDefinition.sanitizeId(it, "") }
		val dropItems = questId
			?.let { quest ->
				stageId?.let { stage ->
					QuestRegistry.find(quest)
						?.stage(stage)
						?.spawns
						?.firstOrNull { it.id == spawnId }
						?.drops
						?.map { it.item }
				}
			}
			.orEmpty()
		return SharedSuggestionProvider.suggest(dropItems, builder)
	}

	private fun suggestInteractionTypes(
		context: com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack>,
		builder: com.mojang.brigadier.suggestion.SuggestionsBuilder,
	) = SharedSuggestionProvider.suggest(
		listOf(
			"open_door",
			"close_door",
			"toggle_door",
			"pull_lever",
			"toggle_lever",
			"lever_on",
			"lever_off",
			"press_button",
			"insert_item",
			"furnace_input",
			"furnace_fuel",
		),
		builder,
	)

	private fun suggestPlaceAnchors(
		context: com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack>,
		builder: com.mojang.brigadier.suggestion.SuggestionsBuilder,
	): java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> {
		val placeId = runCatching { StringArgumentType.getString(context, "place") }.getOrNull()
		val anchors = placeId?.let { PlaceRegistry.find(it)?.anchors?.keys }.orEmpty()
		return SharedSuggestionProvider.suggest(anchors, builder)
	}

	private fun suggestQuestIds(
		context: com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack>,
		builder: com.mojang.brigadier.suggestion.SuggestionsBuilder,
	) = SharedSuggestionProvider.suggest(
		QuestNpcRegistry.all().map { it.questId }.distinct(),
		builder,
	)

	private fun suggestNpcIds(
		context: com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack>,
		builder: com.mojang.brigadier.suggestion.SuggestionsBuilder,
	): java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> {
		val quest = runCatching { StringArgumentType.getString(context, "quest") }.getOrNull()
		val ids = QuestNpcRegistry.all()
			.filter { quest == null || it.questId == quest || it.questId == "shared" || it.questId == "global" }
			.map { it.npcId }
			.distinct()
		return SharedSuggestionProvider.suggest(ids, builder)
	}

	private fun suggestLoadedQuestIds(
		context: com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack>,
		builder: com.mojang.brigadier.suggestion.SuggestionsBuilder,
	) = SharedSuggestionProvider.suggest(
		QuestRegistry.all().map { it.id },
		builder,
	)

	private fun suggestQuestItems(
		context: com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack>,
		builder: com.mojang.brigadier.suggestion.SuggestionsBuilder,
	): java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> {
		val questId = runCatching { StringArgumentType.getString(context, "quest") }.getOrNull()
		val itemIds = questId?.let { QuestRegistry.find(it)?.items?.map { item -> item.id } }.orEmpty()
		return SharedSuggestionProvider.suggest(itemIds, builder)
	}

	private fun suggestQuestStages(
		context: com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack>,
		builder: com.mojang.brigadier.suggestion.SuggestionsBuilder,
	): java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> {
		val questId = runCatching { StringArgumentType.getString(context, "quest") }.getOrNull()
		val stages = questId?.let { QuestRegistry.find(it)?.stages?.map { stage -> stage.id } }.orEmpty()
		return SharedSuggestionProvider.suggest(stages, builder)
	}

	// Ambient/background NPC cluster authoring and spawning.
	private fun bgCommands() = Commands.literal("bg")
		.requires { source -> source.hasPermission(2) }
		.then(
			Commands.literal("list")
				.executes { context ->
					val clusters = BackgroundNpcService.allClusters()
					val msg = if (clusters.isEmpty()) "No background NPC clusters configured." else clusters.joinToString("; ") { "${it.clusterId} (${it.count} npcs)" }
					context.source.sendSuccess({ Component.literal(msg) }, false)
					Command.SINGLE_SUCCESS
				}
		)
		.then(
			Commands.literal("create")
				.requires { source -> source.isPlayer }
				.then(
					Commands.argument("clusterId", StringArgumentType.word())
						.then(
							Commands.argument("prompt", StringArgumentType.greedyString())
								.executes { context ->
									val player = context.source.playerOrException
									val clusterId = StringArgumentType.getString(context, "clusterId")
									val prompt = StringArgumentType.getString(context, "prompt")
									val cluster = BackgroundNpcCluster().apply {
										this.clusterId = clusterId
										this.clusterPrompt = prompt
										this.dimension = player.level().dimension().location().toString()
										this.centerX = player.x
										this.centerY = player.y
										this.centerZ = player.z
									}
									BackgroundNpcService.saveCluster(cluster)
									context.source.sendSuccess({ Component.literal("Created background NPC cluster $clusterId. Use /qf bg spawn $clusterId") }, true)
									Command.SINGLE_SUCCESS
								}
						)
				)
		)
		.then(
			Commands.literal("spawn")
				.then(
					Commands.argument("clusterId", StringArgumentType.word())
						.executes { context ->
							val clusterId = StringArgumentType.getString(context, "clusterId")
							val cluster = BackgroundNpcService.findCluster(clusterId)
							if (cluster == null) {
								context.source.sendFailure(Component.literal("Cluster $clusterId not found."))
								return@executes 0
							}
							val count = BackgroundNpcService.spawnCluster(context.source.server, cluster)
							context.source.sendSuccess({ Component.literal("Spawned $count background NPCs for cluster $clusterId.") }, true)
							Command.SINGLE_SUCCESS
						}
				)
		)
		.then(
			Commands.literal("clear")
				.then(
					Commands.argument("clusterId", StringArgumentType.word())
						.executes { context ->
							val clusterId = StringArgumentType.getString(context, "clusterId")
							BackgroundNpcService.despawnCluster(context.source.server, clusterId)
							context.source.sendSuccess({ Component.literal("Cleared background NPCs for cluster $clusterId.") }, true)
							Command.SINGLE_SUCCESS
						}
				)
		)

	private fun logCommands() = Commands.literal("log")
		.requires { source -> source.isPlayer }
		.executes { context ->
			QuestLogService.openQuestLog(context.source.playerOrException)
			Command.SINGLE_SUCCESS
		}

	private fun questlogCommands() = Commands.literal("questlog")
		.requires { source -> source.isPlayer }
		.executes { context ->
			QuestLogService.openQuestLog(context.source.playerOrException)
			Command.SINGLE_SUCCESS
		}
}

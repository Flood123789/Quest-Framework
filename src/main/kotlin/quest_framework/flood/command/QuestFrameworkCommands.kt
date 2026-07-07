package quest_framework.flood.command

import com.mojang.brigadier.Command
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.commands.SharedSuggestionProvider
import net.minecraft.commands.arguments.EntityArgument
import net.minecraft.network.chat.Component
import net.minecraft.world.Container
import net.minecraft.world.item.ItemStack
import quest_framework.flood.admin.AdminWandItem
import quest_framework.flood.admin.WandMode
import quest_framework.flood.admin.WandSelections
import quest_framework.flood.config.ModConfig
import quest_framework.flood.dialogue.NpcDialogueService
import quest_framework.flood.item.QuestItemContainerRegistry
import quest_framework.flood.item.QuestItemService
import quest_framework.flood.npc.QuestNpcRegistry
import quest_framework.flood.place.PlaceBounds
import quest_framework.flood.place.PlaceDefinition
import quest_framework.flood.place.PlaceRegistry
import quest_framework.flood.quest.QuestEngine
import quest_framework.flood.quest.QuestRegistry
import quest_framework.flood.registry.ModItems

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
										val models = ModConfig.current.ai.openRouter.freeTextModels
											.joinToString(", ") { it.id }
										context.source.sendSuccess(
											{ Component.literal("Free OpenRouter text model options: $models") },
											false
										)
										Command.SINGLE_SUCCESS
									}
							)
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
					.then(wandCommands())
					.then(placeCommands())
					.then(anchorCommands("anchor"))
					.then(questCommands())
					.then(itemCommands())
					.then(npcCommands())
			)
		}
	}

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
							if (!QuestEngine.start(player, questId)) {
								context.source.sendFailure(Component.literal("Unknown quest: $questId"))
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
}

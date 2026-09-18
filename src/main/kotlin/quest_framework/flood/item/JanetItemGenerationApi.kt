package quest_framework.flood.item

import net.minecraft.world.item.ItemStack
import quest_framework.flood.quest.QuestDefinition
import quest_framework.flood.quest.QuestRegistry
import quest_framework.flood.texture.QuestTextureService
import net.minecraft.server.level.ServerPlayer

/**
 * Optional integration boundary for Janet. It persists generated foods in one reserved quest-item collection,
 * then returns Quest Framework's normal dummy-food stack so rendering and consumption remain data-driven.
 */
object JanetItemGenerationApi {
	private const val GENERATED_QUEST_ID = "janet_generated_items"

	@JvmStatic
	fun createItem(player: ServerPlayer, displayName: String, count: Int, requestedType: String): ItemStack? {
		val name = displayName.trim().take(64)
		if (name.isBlank() || name.any(Char::isISOControl)) return null
		val type = requestedType.trim().lowercase().takeIf(generatedTypes::contains) ?: return null
		val itemId = QuestDefinition.sanitizeId("${type}_${name}", "item")
		val quest = QuestRegistry.find(GENERATED_QUEST_ID) ?: QuestDefinition().apply {
			id = GENERATED_QUEST_ID
			title = "Janet Generated Items"
			description = "Items Janet created on request."
		}
		val definition = quest.item(itemId) ?: QuestItemDefinition().apply {
			id = itemId
			baseDummyItem = dummyFor(type)
			this.displayName = name
			lore = mutableListOf("Created by Janet at a player's request.")
			cleanup = "keep"
			texturePrompt = "Minecraft item icon of $name"
			applyStats(type)
		}.also { quest.items += it }
		val savedQuest = QuestRegistry.save(quest)
		if (definition.textureVersion == 0) {
			QuestTextureService.generate(player.server, player, savedQuest, definition, allowReuse = true)
		}
		return QuestItemService.createStack(GENERATED_QUEST_ID, definition, count.coerceIn(1, 64)).also { stack ->
			// The texture job is asynchronous. Tag the stack immediately so the dummy renderer uses its fallback
			// until the generated PNG arrives, then swaps to the pushed QF texture without reissuing the item.
			stack.orCreateTag.putString(QuestItemService.TEXTURE_TAG, "$GENERATED_QUEST_ID/${definition.id}")
		}
	}

	private fun QuestItemDefinition.applyStats(type: String) {
		when (type) {
			"food" -> {
				nutrition = 8
				saturation = 0.8
			}
			"drink" -> {
				nutrition = 4
				saturation = 0.4
				returnsBottle = true
			}
			"weapon" -> {
				attackDamage = 7.0
				attackSpeed = 1.6
				durability = 512
			}
			"tool" -> {
				attackDamage = 5.0
				attackSpeed = 1.2
				miningSpeed = 6.0
				durability = 512
			}
			"helmet" -> {
				armor = 3.0
				armorToughness = 1.0
				durability = 363
			}
			"chestplate" -> {
				armor = 8.0
				armorToughness = 1.0
				durability = 528
			}
			"leggings" -> {
				armor = 6.0
				armorToughness = 1.0
				durability = 495
			}
			"boots" -> {
				armor = 3.0
				armorToughness = 1.0
				durability = 429
			}
		}
	}

	private fun dummyFor(type: String): String = when (type) {
		"food" -> "dummy_food"
		"drink" -> "dummy_drink"
		"weapon" -> "dummy_weapon"
		"tool" -> "dummy_tool"
		"helmet" -> "dummy_helmet"
		"chestplate" -> "dummy_chestplate"
		"leggings" -> "dummy_leggings"
		"boots" -> "dummy_boots"
		else -> error("Unsupported generated item type: $type")
	}

	private val generatedTypes = setOf("food", "drink", "weapon", "tool", "helmet", "chestplate", "leggings", "boots")
}

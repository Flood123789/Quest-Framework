package quest_framework.flood.client

import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import quest_framework.flood.editor.QuestEditorNetworking
import quest_framework.flood.item.QuestItemDefinition
import quest_framework.flood.quest.QuestDefinition

/**
 * Full customization sub-screen for a single quest item: identity, texture
 * controls, combat/armor/tool stats, consumable settings, and an enchantment
 * list. Edits mutate the same definition instance the quest
 * editor holds; Save pushes the whole quest to the server.
 */
class QuestItemDetailScreen(
	private val parent: QuestEditorScreen,
	private val quest: QuestDefinition,
	private val item: QuestItemDefinition,
) : Screen(Component.literal("Quest Item: ${item.id}")) {
	private class EnchantRow(var id: String, var level: Int)

	private data class Label(val text: String, val x: Int, val y: Int, val color: Int)

	private val labels = mutableListOf<Label>()
	private var status = ""
	private var enchantRows: MutableList<EnchantRow> =
		item.enchantments.map { EnchantRow(it.key, it.value) }.toMutableList()

	override fun init() {
		rebuild()
	}

	override fun isPauseScreen(): Boolean = false

	override fun onClose() {
		syncEnchantments()
		minecraft?.setScreen(parent)
		QuestEditorClientNetworking.requestSync()
	}

	private fun rebuild() {
		clearWidgets()
		labels.clear()
		val x = 14
		var y = 36

		section("Identity", x, y - 14)
		textField("Item ID", item.id, x, y, 140) { item.id = it }
		textField("Display Name", item.displayName, x + 154, y, 170) { item.displayName = it }
		textField("Base Minecraft Item (blank = dummy)", item.baseItem, x + 338, y, 200) { item.baseItem = it }
		textField("Texture Set", item.textureSet, x + 552, y, 110) { item.textureSet = it }
		y += 40

		textField("Base Dummy Item", item.baseDummyItem, x, y, 140) { item.baseDummyItem = it }
		button("Pick", x + 144, y, 40, 18) {
			val oldDefault = QuestTextureReferenceDefaults.forItem(item)
			item.baseDummyItem = nextFrom(item.baseDummyItem, DUMMY_ITEMS)
			if (item.referenceTexture.isBlank() || item.referenceTexture == oldDefault) {
				item.referenceTexture = QuestTextureReferenceDefaults.forItem(item)
			}
			rebuild()
		}
		textField("Behavior", item.behavior, x + 194, y, 150) { item.behavior = it }
		button("Pick", x + 348, y, 40, 18) {
			item.behavior = nextFrom(item.behavior, ITEM_BEHAVIORS)
			rebuild()
		}
		textField("Cleanup", item.cleanup, x + 398, y, 150) { item.cleanup = it }
		button("Pick", x + 552, y, 40, 18) {
			item.cleanup = nextFrom(item.cleanup, CLEANUP_MODES)
			rebuild()
		}
		y += 40

		textField("Lore (; separated)", item.lore.joinToString("; "), x, y, width - x - 14) {
			item.lore = it.split(';', '|').map(String::trim).filter(String::isNotBlank).toMutableList()
		}
		y += 40

		section("Texture", x, y - 14)
		textField("Texture Prompt", item.texturePrompt, x, y, 250) { item.texturePrompt = it }
		button(if (item.textureVersion > 0) "Reroll" else "Generate", x + 260, y, 66, 18) {
			saveQuest()
			QuestEditorClientNetworking.rerollTexture(quest, item, item.texturePrompt)
			status = "Requesting texture for ${quest.id}/${item.id}..."
		}
		button("< Ver", x + 332, y, 44, 18) {
			QuestEditorClientNetworking.cycleTexture(quest.id, item.id, -1)
			status = "Cycling texture version..."
		}
		button("Ver >", x + 380, y, 44, 18) {
			QuestEditorClientNetworking.cycleTexture(quest.id, item.id, 1)
			status = "Cycling texture version..."
		}
		button("Pixels", x + 430, y, 50, 18) {
			minecraft?.setScreen(TexturePixelEditorScreen(this, quest.id, item.id))
		}
		button("Give Me", x + 486, y, 58, 18) {
			saveQuest()
			minecraft?.player?.let { player ->
				player.connection.sendCommand("qf item give ${player.gameProfile.name} ${quest.id} ${item.id}")
				status = "Giving ${quest.id}/${item.id} for testing..."
			}
		}
		info(
			if (item.textureVersion > 0) "v${item.activeTextureVersion.coerceIn(1, item.textureVersion)}/${item.textureVersion}" else "no texture",
			x + 552, y + 5,
		)
		y += 40

		textField("Block Shape (block id)", item.blockShape, x, y, 190) { item.blockShape = it }
		textField("Reference Texture (any mod, e.g. minecraft:item/iron_sword)", item.referenceTexture, x + 204, y, 280) { item.referenceTexture = it }
		if (item.baseDummyItem in ARMOR_DUMMIES) {
			button("Edit Sheet", x + 494, y, 70, 18) {
				minecraft?.setScreen(TexturePixelEditorScreen(this, quest.id, item.id, sheet = true))
			}
		}
		y += 40

		section("Stats (0 = default)", x, y - 14)
		doubleField("Atk Dmg", item.attackDamage, x, y, 58) { item.attackDamage = it }
		doubleField("Atk Spd", item.attackSpeed, x + 68, y, 58) { item.attackSpeed = it }
		doubleField("Armor", item.armor, x + 136, y, 58) { item.armor = it }
		doubleField("Toughness", item.armorToughness, x + 204, y, 58) { item.armorToughness = it }
		intField("Durability", item.durability, x + 272, y, 64) { item.durability = it }
		doubleField("Mine Spd", item.miningSpeed, x + 346, y, 58) { item.miningSpeed = it }
		button(if (item.glint) "Glint: on" else "Glint: off", x + 414, y, 64, 18) {
			item.glint = !item.glint
			rebuild()
		}
		info("Damage/speed: totals. Durability: uses, 0 = unbreakable. Mine Spd: iron pick = 6.", x, y + 22)
		y += 44

		if (item.baseDummyItem in CONSUMABLE_DUMMIES) {
			section(if (item.baseDummyItem == "dummy_drink") "Drink" else "Food", x, y - 8)
			intField("Nutrition", item.nutrition, x, y + 6, 64) { item.nutrition = it }
			doubleField("Saturation", item.saturation, x + 74, y + 6, 70) { item.saturation = it }
			textField("Effect ID (blank = none)", item.effect, x + 154, y + 6, 190) { item.effect = it }
			intField("Seconds", item.effectDurationSeconds, x + 354, y + 6, 64) { item.effectDurationSeconds = it }
			intField("Level - 1", item.effectAmplifier, x + 428, y + 6, 64) { item.effectAmplifier = it }
			if (item.baseDummyItem == "dummy_drink") {
				button(if (item.returnsBottle) "Bottle: yes" else "Bottle: no", x + 502, y + 6, 82, 18) {
					item.returnsBottle = !item.returnsBottle
					rebuild()
				}
			}
			info("Example: minecraft:bad_omen, 120 seconds, level - 1 = 0.", x, y + 30)
			y += 54
		}

		section("Enchantments", x, y - 8)
		button("Add", x + 96, y - 12, 44, 16) {
			enchantRows.add(EnchantRow("minecraft:unbreaking", 1))
			syncEnchantments()
			rebuild()
		}
		y += 6
		enchantRows.take(5).forEachIndexed { index, row ->
			textField("", row.id, x, y + index * 24, 220) {
				row.id = it
				syncEnchantments()
			}
			intField("", row.level, x + 228, y + index * 24, 44) {
				row.level = it
				syncEnchantments()
			}
			button("Pick", x + 280, y + index * 24, 44, 18) {
				row.id = nextFrom(row.id, COMMON_ENCHANTMENTS)
				syncEnchantments()
				rebuild()
			}
			button("X", x + 330, y + index * 24, 20, 18) {
				enchantRows.removeAt(index)
				syncEnchantments()
				rebuild()
			}
		}
		if (enchantRows.isEmpty()) {
			info("No enchantments. Add real ids like minecraft:sharpness; they fully work in game.", x, y + 4)
		}
		y += (enchantRows.size.coerceIn(1, 5)) * 24 + 8

		button("Save", x, height - 28, 80, 20) {
			saveQuest()
		}
		button("Back", x + 88, height - 28, 80, 20) {
			onClose()
		}
	}

	private fun saveQuest() {
		syncEnchantments()
		QuestEditorClientNetworking.save(
			QuestEditorNetworking.SAVE_KIND_QUEST,
			QuestEditorClientNetworking.gson.toJson(quest.normalize()),
		)
		status = "Saving quest ${quest.id}..."
	}

	private fun syncEnchantments() {
		item.enchantments = enchantRows
			.filter { it.id.isNotBlank() }
			.associate { it.id to it.level }
			.toMutableMap()
	}

	override fun render(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
		renderBackground(graphics)
		graphics.drawString(font, title.string, 14, 12, 0xFFFFFF)
		labels.forEach { label -> graphics.drawString(font, label.text, label.x, label.y, label.color) }
		if (status.isNotBlank()) {
			graphics.drawString(font, status.take(120), 182, height - 22, 0xFFD37A)
		}
		super.render(graphics, mouseX, mouseY, partialTick)
	}

	private fun textField(label: String, value: String, x: Int, y: Int, w: Int, setter: (String) -> Unit) {
		if (label.isNotBlank()) {
			labels.add(Label(label, x, y - 11, 0xFFB9C7D5.toInt()))
		}
		val box = EditBox(font, x, y, w.coerceAtLeast(40), 18, Component.literal(label))
		box.setMaxLength(4096)
		box.setValue(value)
		box.setResponder(setter)
		addRenderableWidget(box)
	}

	private fun intField(label: String, value: Int, x: Int, y: Int, w: Int, setter: (Int) -> Unit) {
		textField(label, value.toString(), x, y, w) { text -> text.toIntOrNull()?.let(setter) }
	}

	private fun doubleField(label: String, value: Double, x: Int, y: Int, w: Int, setter: (Double) -> Unit) {
		textField(label, "%.2f".format(value), x, y, w) { text -> text.toDoubleOrNull()?.let(setter) }
	}

	private fun button(label: String, x: Int, y: Int, w: Int, h: Int, onPress: () -> Unit) {
		addRenderableWidget(
			Button.builder(Component.literal(label)) { onPress() }
				.bounds(x, y, w.coerceAtLeast(20), h)
				.build(),
		)
	}

	private fun section(text: String, x: Int, y: Int) {
		labels.add(Label(text, x, y, 0xFFFFD37A.toInt()))
	}

	private fun info(text: String, x: Int, y: Int) {
		labels.add(Label(text, x, y, 0xFFE6E6E6.toInt()))
	}

	private fun nextFrom(current: String, options: List<String>): String {
		if (options.isEmpty()) {
			return current
		}
		val index = options.indexOf(current)
		return options[(index + 1).coerceAtLeast(0) % options.size]
	}

	companion object {
		private val DUMMY_ITEMS = listOf(
			"dummy_item", "dummy_key", "dummy_tool", "dummy_weapon", "dummy_food", "dummy_drink", "dummy_block_item",
			"dummy_torch", "dummy_stairs", "dummy_wall", "dummy_fence", "dummy_door", "dummy_slab", "dummy_carpet",
			"dummy_helmet", "dummy_chestplate", "dummy_leggings", "dummy_boots",
		)
		private val ARMOR_DUMMIES = setOf("dummy_helmet", "dummy_chestplate", "dummy_leggings", "dummy_boots")
		private val CONSUMABLE_DUMMIES = setOf("dummy_food", "dummy_drink")
		private val ITEM_BEHAVIORS = listOf("", "advance_stage_on_use", "complete_objective_on_use", "unlock_anchor")
		private val CLEANUP_MODES = listOf("remove_on_complete", "strip_tags_on_complete", "keep_as_reward", "keep", "keep_with_tags")
		private val COMMON_ENCHANTMENTS = listOf(
			"minecraft:sharpness", "minecraft:smite", "minecraft:knockback", "minecraft:fire_aspect",
			"minecraft:looting", "minecraft:sweeping", "minecraft:unbreaking", "minecraft:efficiency",
			"minecraft:fortune", "minecraft:silk_touch", "minecraft:protection", "minecraft:blast_protection",
			"minecraft:projectile_protection", "minecraft:fire_protection", "minecraft:thorns",
			"minecraft:respiration", "minecraft:aqua_affinity", "minecraft:feather_falling", "minecraft:mending",
		)
	}
}

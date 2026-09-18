package quest_framework.flood.item

import net.minecraft.ChatFormatting
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.NbtUtils
import net.minecraft.nbt.StringTag
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.Container
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.item.ArmorItem
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import quest_framework.flood.quest.QuestEngine
import quest_framework.flood.quest.QuestRegistry
import quest_framework.flood.registry.ModItems
import java.util.UUID

/**
 * Converts [QuestItemDefinition] data into real ItemStacks and is the sole
 * interpreter of Quest Framework item NBT.
 *
 * Keeping stack creation, identity checks, insertion/removal, cleanup, and use
 * behavior together prevents commands, rewards, and containers from assigning
 * subtly different metadata to the same authored item.
 */
object QuestItemService {
	const val QUEST_ID_TAG = "QuestFrameworkQuestId"
	const val ITEM_ID_TAG = "QuestFrameworkItemId"
	const val BEHAVIOR_TAG = "QuestFrameworkBehavior"
	const val TEXTURE_TAG = "QuestFrameworkTexture"
	const val MINING_SPEED_TAG = "QuestFrameworkMiningSpeed"
	const val BLOCK_SHAPE_TAG = "QuestFrameworkBlockShape"
	const val NUTRITION_TAG = "QuestFrameworkNutrition"
	const val SATURATION_TAG = "QuestFrameworkSaturation"
	const val EFFECT_TAG = "QuestFrameworkEffect"
	const val EFFECT_DURATION_TAG = "QuestFrameworkEffectDuration"
	const val EFFECT_AMPLIFIER_TAG = "QuestFrameworkEffectAmplifier"
	const val RETURNS_BOTTLE_TAG = "QuestFrameworkReturnsBottle"
	private const val CLEANUP_TAG = "QuestFrameworkCleanup"
	private const val TARGET_PLACE_TAG = "QuestFrameworkTargetPlace"
	private const val TARGET_ANCHOR_TAG = "QuestFrameworkTargetAnchor"

	fun createStack(questId: String, definition: QuestItemDefinition, count: Int = 1): ItemStack {
		val item = baseItem(definition)
		val stack = ItemStack(item, count.coerceIn(1, 64))
		stack.setHoverName(Component.literal(definition.displayName).withStyle(ChatFormatting.GOLD))

		// These identity tags are the join between a registered shell ItemStack and
		// its data-defined quest/item record.
		val tag = stack.orCreateTag
		tag.putString(QUEST_ID_TAG, questId)
		tag.putString(ITEM_ID_TAG, definition.id)
		tag.putString(BEHAVIOR_TAG, definition.behavior)
		tag.putString(CLEANUP_TAG, definition.cleanup)
		tag.putString(TARGET_PLACE_TAG, definition.targetPlace)
		tag.putString(TARGET_ANCHOR_TAG, definition.targetAnchor)
		if (definition.textureVersion > 0) {
			tag.putString(TEXTURE_TAG, "$questId/${definition.id}")
		}
		if (definition.blockShape.isNotBlank() && definition.baseDummyItem == "dummy_block_item") {
			tag.putString(BLOCK_SHAPE_TAG, definition.blockShape)
		}
		writeCombatAttributes(tag, item, definition)
		writeDurability(tag, item, definition)
		if (definition.miningSpeed > 0.0) {
			tag.putFloat(MINING_SPEED_TAG, definition.miningSpeed.toFloat())
		}
		if (definition.baseDummyItem == "dummy_food" || definition.baseDummyItem == "dummy_drink") {
			tag.putInt(NUTRITION_TAG, definition.nutrition)
			tag.putFloat(SATURATION_TAG, definition.saturation.toFloat())
			tag.putString(EFFECT_TAG, definition.effect)
			tag.putInt(EFFECT_DURATION_TAG, definition.effectDurationSeconds * 20)
			tag.putInt(EFFECT_AMPLIFIER_TAG, definition.effectAmplifier)
			tag.putBoolean(RETURNS_BOTTLE_TAG, definition.returnsBottle)
		}
		writeEnchantments(tag, definition)
		writeLore(tag, definition)
		return stack
	}

	fun isQuestItem(stack: ItemStack): Boolean =
		stack.tag?.contains(QUEST_ID_TAG) == true && stack.tag?.contains(ITEM_ID_TAG) == true

	fun questId(stack: ItemStack): String =
		stack.tag?.getString(QUEST_ID_TAG).orEmpty()

	fun itemId(stack: ItemStack): String =
		stack.tag?.getString(ITEM_ID_TAG).orEmpty()

	fun behavior(stack: ItemStack): String =
		stack.tag?.getString(BEHAVIOR_TAG).orEmpty()

	fun questItemTooltip(stack: ItemStack): List<Component> {
		val questId = questId(stack)
		val itemId = itemId(stack)
		return listOf(Component.literal("Quest item: $questId/$itemId").withStyle(ChatFormatting.DARK_GRAY))
	}

	fun describeStack(stack: ItemStack): String {
		if (stack.isEmpty) {
			return "Held item is empty."
		}

		val itemKey = BuiltInRegistries.ITEM.getKey(stack.item)
		if (!isQuestItem(stack)) {
			return "Held item: $itemKey x${stack.count}; no Quest Framework tags."
		}

		return "Held item: $itemKey x${stack.count}; quest=${questId(stack)}, item=${itemId(stack)}, behavior=${behavior(stack).ifBlank { "none" }}, cleanup=${cleanupMode(stack).ifBlank { "remove_on_complete" }}."
	}

	fun playerHasQuestItem(player: ServerPlayer, questId: String, itemId: String): Boolean =
		countQuestItem(player, questId, itemId) > 0

	fun countQuestItem(player: ServerPlayer, questId: String, itemId: String): Int =
		playerInventoryStacks(player).sumOf { stack ->
			if (isQuestItem(stack) && questId(stack) == questId && itemId(stack) == itemId) {
				stack.count
			} else {
				0
			}
		}

	fun countQuestItem(container: Container, questId: String, itemId: String): Int {
		var count = 0
		for (slot in 0 until container.containerSize) {
			val stack = container.getItem(slot)
			if (isQuestItem(stack) && questId(stack) == questId && itemId(stack) == itemId) {
				count += stack.count
			}
		}
		return count
	}

	fun removeQuestItem(player: ServerPlayer, questId: String, itemId: String, requestedCount: Int): Int {
		var remaining = requestedCount.coerceAtLeast(0)
		var removed = 0
		if (remaining == 0) {
			return 0
		}

		playerInventoryStacks(player).forEach { stack ->
			if (remaining <= 0) {
				return@forEach
			}
			if (isQuestItem(stack) && questId(stack) == questId && itemId(stack) == itemId) {
				val toRemove = minOf(stack.count, remaining)
				stack.shrink(toRemove)
				remaining -= toRemove
				removed += toRemove
			}
		}
		return removed
	}

	fun removeQuestItem(container: Container, questId: String, itemId: String, requestedCount: Int): Int {
		var remaining = requestedCount.coerceAtLeast(0)
		var removed = 0
		if (remaining == 0) {
			return 0
		}

		for (slot in 0 until container.containerSize) {
			if (remaining <= 0) {
				break
			}
			val stack = container.getItem(slot)
			if (isQuestItem(stack) && questId(stack) == questId && itemId(stack) == itemId) {
				val toRemove = minOf(stack.count, remaining)
				stack.shrink(toRemove)
				remaining -= toRemove
				removed += toRemove
				if (stack.isEmpty) {
					container.setItem(slot, ItemStack.EMPTY)
				}
			}
		}
		if (removed > 0) {
			container.setChanged()
		}
		return removed
	}

	fun insertQuestItem(container: Container, questId: String, definition: QuestItemDefinition, requestedCount: Int): Int {
		var remaining = requestedCount.coerceAtLeast(0)
		var inserted = 0
		while (remaining > 0) {
			val stack = createStack(questId, definition, minOf(remaining, 64))
			val before = stack.count
			insertStack(container, stack)
			inserted += before - stack.count
			remaining -= before - stack.count
			if (stack.count == before) {
				break
			}
		}
		container.setChanged()
		return inserted
	}

	fun cleanupQuestItems(container: Container, questId: String): Int {
		var changed = 0
		for (slot in 0 until container.containerSize) {
			val stack = container.getItem(slot)
			if (isQuestItem(stack) && questId(stack) == questId) {
				when (cleanupMode(stack)) {
					"strip_tags_on_complete", "strip_quest_tags", "keep_as_reward" -> {
						stripQuestTags(stack)
						changed += stack.count
					}
					"keep", "keep_with_tags" -> Unit
					else -> {
						changed += stack.count
						container.setItem(slot, ItemStack.EMPTY)
					}
				}
			}
		}
		if (changed > 0) {
			container.setChanged()
		}
		return changed
	}

	fun removeAllQuestItems(container: Container, questId: String): Int {
		var removed = 0
		for (slot in 0 until container.containerSize) {
			val stack = container.getItem(slot)
			if (isQuestItem(stack) && questId(stack) == questId) {
				removed += stack.count
				container.setItem(slot, ItemStack.EMPTY)
			}
		}
		if (removed > 0) {
			container.setChanged()
		}
		return removed
	}

	fun cleanupQuestItems(player: ServerPlayer, questId: String) {
		playerInventoryStacks(player).forEach { stack ->
			if (isQuestItem(stack) && questId(stack) == questId) {
				when (cleanupMode(stack)) {
					"strip_tags_on_complete", "strip_quest_tags", "keep_as_reward" -> stripQuestTags(stack)
					"keep", "keep_with_tags" -> Unit
					else -> stack.shrink(stack.count)
				}
			}
		}
	}

	fun handleUse(player: ServerPlayer, stack: ItemStack) {
		// The quest engine decides whether the use satisfies the active objective;
		// this service only interprets the stack and applies item-specific behavior.
		val questId = questId(stack)
		val itemId = itemId(stack)
		val quest = QuestRegistry.find(questId)
		val item = quest?.item(itemId)
		if (quest == null || item == null) {
			player.sendSystemMessage(Component.literal("This quest item is no longer linked to a loaded quest.").withStyle(ChatFormatting.RED))
			return
		}

		if (QuestEngine.onItemUsed(player, questId, itemId)) {
			return
		}

		when (behavior(stack)) {
			"advance_stage_on_use", "complete_objective_on_use", "unlock_anchor", "place_at_anchor", "use_at_anchor" -> {
				player.sendSystemMessage(Component.literal("That quest item is not needed for your current objective.").withStyle(ChatFormatting.GRAY))
			}
			else -> {
				player.sendSystemMessage(Component.literal("Nothing happens.").withStyle(ChatFormatting.GRAY))
			}
		}
	}

	/** Applies per-stack food/drink data, reports a quest-item use, and consumes one item. */
	fun consume(player: ServerPlayer, stack: ItemStack, drink: Boolean): ItemStack {
		val tag = stack.tag
		val nutrition = tag?.getInt(NUTRITION_TAG)?.coerceIn(0, 20) ?: 0
		val saturation = tag?.getFloat(SATURATION_TAG)?.coerceIn(0f, 20f) ?: 0f
		if (nutrition > 0 || saturation > 0f) {
			player.foodData.eat(nutrition, saturation)
		}

		val effectId = tag?.getString(EFFECT_TAG).orEmpty()
		val effectLocation = ResourceLocation.tryParse(effectId)
		val effect = effectLocation?.let { BuiltInRegistries.MOB_EFFECT.getOptional(it).orElse(null) }
		if (effect != null) {
			val duration = (tag?.getInt(EFFECT_DURATION_TAG) ?: 1_200).coerceIn(1, 1_728_000)
			val amplifier = (tag?.getInt(EFFECT_AMPLIFIER_TAG) ?: 0).coerceIn(0, 255)
			player.addEffect(MobEffectInstance(effect, duration, amplifier))
		}

		if (isQuestItem(stack)) {
			QuestEngine.onItemUsed(player, questId(stack), itemId(stack))
		}

		if (player.abilities.instabuild) {
			return stack
		}
		stack.shrink(1)
		if (!drink || tag?.getBoolean(RETURNS_BOTTLE_TAG) == false) {
			return stack
		}

		val bottle = ItemStack(Items.GLASS_BOTTLE)
		if (stack.isEmpty) {
			return bottle
		}
		if (!player.inventory.add(bottle)) {
			player.drop(bottle, false)
		}
		return stack
	}

	fun consumableTooltip(stack: ItemStack): List<Component> {
		val tag = stack.tag ?: return emptyList()
		if (!tag.contains(NUTRITION_TAG) && !tag.contains(EFFECT_TAG)) return emptyList()
		val lines = mutableListOf<Component>()
		val nutrition = tag.getInt(NUTRITION_TAG)
		val saturation = tag.getFloat(SATURATION_TAG)
		if (nutrition > 0 || saturation > 0f) {
			lines += Component.literal("Food: $nutrition, saturation: ${"%.1f".format(saturation)}")
				.withStyle(ChatFormatting.BLUE)
		}
		val effectId = tag.getString(EFFECT_TAG)
		val location = ResourceLocation.tryParse(effectId)
		val effect = location?.let { BuiltInRegistries.MOB_EFFECT.getOptional(it).orElse(null) }
		if (effect != null) {
			val seconds = (tag.getInt(EFFECT_DURATION_TAG) / 20).coerceAtLeast(1)
			val level = tag.getInt(EFFECT_AMPLIFIER_TAG) + 1
			lines += Component.translatable(effect.descriptionId)
				.append(Component.literal(" $level (${seconds}s)"))
				.withStyle(ChatFormatting.DARK_PURPLE)
		}
		return lines
	}

	private fun dummyItem(id: String): Item = when (id) {
		"dummy_food" -> ModItems.DUMMY_FOOD
		"dummy_drink" -> ModItems.DUMMY_DRINK
		"dummy_key" -> ModItems.DUMMY_KEY
		"dummy_tool" -> ModItems.DUMMY_TOOL
		"dummy_weapon" -> ModItems.DUMMY_WEAPON
		"dummy_block_item" -> ModItems.DUMMY_BLOCK_ITEM
		"dummy_torch" -> ModItems.DUMMY_TORCH_ITEM
		"dummy_stairs" -> ModItems.DUMMY_STAIRS_ITEM
		"dummy_wall" -> ModItems.DUMMY_WALL_ITEM
		"dummy_fence" -> ModItems.DUMMY_FENCE_ITEM
		"dummy_door" -> ModItems.DUMMY_DOOR_ITEM
		"dummy_slab" -> ModItems.DUMMY_SLAB_ITEM
		"dummy_carpet" -> ModItems.DUMMY_CARPET_ITEM
		"dummy_helmet" -> ModItems.DUMMY_HELMET
		"dummy_chestplate" -> ModItems.DUMMY_CHESTPLATE
		"dummy_leggings" -> ModItems.DUMMY_LEGGINGS
		"dummy_boots" -> ModItems.DUMMY_BOOTS
		else -> ModItems.DUMMY_ITEM
	}

	private fun baseItem(definition: QuestItemDefinition): Item {
		val id = definition.baseItem.ifBlank { return dummyItem(definition.baseDummyItem) }
		val location = ResourceLocation.tryParse(id) ?: return dummyItem(definition.baseDummyItem)
		val item = BuiltInRegistries.ITEM.getOptional(location).orElse(Items.AIR)
		return item.takeUnless { it == Items.AIR } ?: dummyItem(definition.baseDummyItem)
	}

	private fun insertStack(container: Container, stack: ItemStack) {
		for (slot in 0 until container.containerSize) {
			if (stack.isEmpty) {
				return
			}
			val existing = container.getItem(slot)
			if (existing.isEmpty) {
				container.setItem(slot, stack.copy())
				stack.count = 0
				return
			}
			if (ItemStack.isSameItemSameTags(existing, stack) && existing.count < existing.maxStackSize) {
				val moved = minOf(stack.count, existing.maxStackSize - existing.count)
				existing.grow(moved)
				stack.shrink(moved)
				container.setItem(slot, existing)
			}
		}
	}

	private fun cleanupMode(stack: ItemStack): String =
		stack.tag?.getString(CLEANUP_TAG).orEmpty()

	private fun playerInventoryStacks(player: ServerPlayer): Sequence<ItemStack> =
		sequenceOf(
			player.inventory.items.asSequence(),
			player.inventory.armor.asSequence(),
			player.inventory.offhand.asSequence(),
		).flatten()

	private fun stripQuestTags(stack: ItemStack) {
		val tag = stack.tag ?: return
		tag.remove(QUEST_ID_TAG)
		tag.remove(ITEM_ID_TAG)
		tag.remove(BEHAVIOR_TAG)
		tag.remove(CLEANUP_TAG)
		tag.remove(TARGET_PLACE_TAG)
		tag.remove(TARGET_ANCHOR_TAG)
		tag.remove("display")
		if (tag.isEmpty) {
			stack.tag = null
		}
	}

	// Attack values are the totals shown in the tooltip; vanilla adds the player's
	// base 1.0 attack damage and 4.0 attack speed, so the modifiers subtract them.
	// Armor values go on the piece's own equipment slot so they apply when worn.
	private fun writeCombatAttributes(tag: CompoundTag, item: Item, definition: QuestItemDefinition) {
		val modifiers = ListTag()
		if (item is ArmorItem) {
			val slot = item.equipmentSlot.name.lowercase()
			if (definition.armor > 0.0) {
				modifiers.add(attributeModifier("generic.armor", "qf_armor", definition.armor, slot))
			}
			if (definition.armorToughness > 0.0) {
				modifiers.add(attributeModifier("generic.armor_toughness", "qf_toughness", definition.armorToughness, slot))
			}
		} else {
			if (definition.attackDamage > 0.0) {
				modifiers.add(attributeModifier("generic.attack_damage", "qf_attack_damage", definition.attackDamage - 1.0, "mainhand"))
			}
			if (definition.attackSpeed > 0.0) {
				modifiers.add(attributeModifier("generic.attack_speed", "qf_attack_speed", definition.attackSpeed - 4.0, "mainhand"))
			}
		}
		if (!modifiers.isEmpty()) {
			tag.put("AttributeModifiers", modifiers)
		}
	}

	private fun attributeModifier(attribute: String, name: String, amount: Double, slot: String): CompoundTag =
		CompoundTag().apply {
			putString("AttributeName", attribute)
			putString("Name", name)
			putDouble("Amount", amount)
			putInt("Operation", 0)
			putString("Slot", slot)
			put("UUID", NbtUtils.createUUID(UUID.nameUUIDFromBytes("$name-$slot".toByteArray())))
		}

	// "durability" is remaining uses out of the item's max; 0 means never breaks.
	// A finite lifespan is expressed as pre-applied Damage since max durability
	// cannot vary per stack in 1.20.1.
	private fun writeDurability(tag: CompoundTag, item: Item, definition: QuestItemDefinition) {
		if (item.maxDamage <= 0) {
			return
		}
		if (definition.durability > 0) {
			tag.putInt("Damage", (item.maxDamage - definition.durability).coerceIn(0, item.maxDamage - 1))
		} else {
			tag.putBoolean("Unbreakable", true)
			tag.putInt("HideFlags", tag.getInt("HideFlags") or 4)
		}
	}

	// Real enchantments work straight from NBT. With none configured, glint
	// falls back to an enchantment id that resolves to nothing, which gives the
	// foil shimmer without adding a tooltip line.
	private fun writeEnchantments(tag: CompoundTag, definition: QuestItemDefinition) {
		val enchantments = ListTag()
		definition.enchantments.forEach { (id, level) ->
			enchantments.add(CompoundTag().apply {
				putString("id", id)
				putShort("lvl", level.coerceIn(1, 255).toShort())
			})
		}
		if (enchantments.isEmpty() && definition.glint) {
			enchantments.add(CompoundTag().apply {
				putString("id", "quest_framework:glint")
				putShort("lvl", 1)
			})
		}
		if (!enchantments.isEmpty()) {
			tag.put("Enchantments", enchantments)
		}
	}

	private fun writeLore(tag: CompoundTag, definition: QuestItemDefinition) {
		if (definition.lore.isEmpty()) {
			return
		}

		val display = tag.getCompound("display")
		val lore = ListTag()
		definition.lore.forEach { line ->
			lore.add(StringTag.valueOf(Component.Serializer.toJson(Component.literal(line).withStyle(ChatFormatting.GRAY))))
		}
		display.put("Lore", lore)
		tag.put("display", display)
	}
}

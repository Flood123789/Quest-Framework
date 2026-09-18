package quest_framework.flood.item

import net.minecraft.network.chat.Component
import net.minecraft.sounds.SoundEvent
import net.minecraft.sounds.SoundEvents
import net.minecraft.world.item.ArmorItem
import net.minecraft.world.item.ArmorMaterial
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.crafting.Ingredient
import net.minecraft.world.level.Level

/**
 * Wearable dummy for AI-generated quest armor. The material contributes no
 * stats of its own; protection comes from the quest item definition's armor
 * attributes, and the worn look comes from the generated armor sheet.
 */
class DummyArmorItem(type: Type, properties: Properties) : ArmorItem(DummyArmorMaterial, type, properties) {
	override fun appendHoverText(stack: ItemStack, level: Level?, tooltip: MutableList<Component>, flag: TooltipFlag) {
		if (QuestItemService.isQuestItem(stack)) {
			QuestItemService.questItemTooltip(stack).forEach(tooltip::add)
		}
	}
}

/** Zero-stat material; authored attribute modifiers supply the real armor stats. */
object DummyArmorMaterial : ArmorMaterial {
	override fun getDurabilityForType(type: ArmorItem.Type): Int = 0

	override fun getDefenseForType(type: ArmorItem.Type): Int = 0

	override fun getEnchantmentValue(): Int = 9

	override fun getEquipSound(): SoundEvent = SoundEvents.ARMOR_EQUIP_LEATHER

	override fun getRepairIngredient(): Ingredient = Ingredient.EMPTY

	override fun getName(): String = "quest_dummy"

	override fun getToughness(): Float = 0f

	override fun getKnockbackResistance(): Float = 0f
}

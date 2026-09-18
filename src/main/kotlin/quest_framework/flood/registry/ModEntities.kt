package quest_framework.flood.registry

import net.fabricmc.fabric.api.`object`.builder.v1.entity.FabricDefaultAttributeRegistry
import net.fabricmc.fabric.api.`object`.builder.v1.entity.FabricEntityTypeBuilder
import net.minecraft.core.Registry
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.entity.EntityDimensions
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.MobCategory
import quest_framework.flood.QuestFramework
import quest_framework.flood.npc.PersonEntity

/** Fixed entity shells used by data-defined quest and background NPCs. */
object ModEntities {
	val PERSON: EntityType<PersonEntity> = FabricEntityTypeBuilder
		.create(MobCategory.CREATURE, ::PersonEntity)
		.dimensions(EntityDimensions.fixed(0.6f, 1.8f))
		.trackRangeBlocks(10)
		.build()

	fun register() {
		Registry.register(BuiltInRegistries.ENTITY_TYPE, QuestFramework.id("person"), PERSON)
		FabricDefaultAttributeRegistry.register(PERSON, PersonEntity.createAttributes())
	}
}

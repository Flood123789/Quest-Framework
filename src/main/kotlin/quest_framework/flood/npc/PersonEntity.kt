package quest_framework.flood.npc

import net.minecraft.nbt.CompoundTag
import net.minecraft.network.syncher.EntityDataAccessor
import net.minecraft.network.syncher.EntityDataSerializers
import net.minecraft.network.syncher.SynchedEntityData
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.Mob
import net.minecraft.world.entity.PathfinderMob
import net.minecraft.world.entity.ai.attributes.AttributeSupplier
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.entity.ai.goal.FloatGoal
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal
import net.minecraft.world.entity.ai.goal.RandomStrollGoal
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.Level

/**
 * General-purpose human-shaped NPC shell used by authored and generated NPCs.
 *
 * Quest services still own identity, dialogue, movement, and lifecycle. This
 * entity supplies ordinary mob navigation and a client-side player model.
 */
class PersonEntity(
	entityType: EntityType<out PersonEntity>,
	level: Level,
) : PathfinderMob(entityType, level) {
	init {
		navigation.setCanFloat(true)
	}

	override fun registerGoals() {
		goalSelector.addGoal(0, FloatGoal(this))
		goalSelector.addGoal(6, RandomStrollGoal(this, 0.8))
		goalSelector.addGoal(7, LookAtPlayerGoal(this, Player::class.java, 8.0f))
		goalSelector.addGoal(8, RandomLookAroundGoal(this))
	}

	override fun defineSynchedData() {
		super.defineSynchedData()
		entityData.define(SKIN_NAME, "")
	}

	fun skinName(): String = entityData.get(SKIN_NAME)

	fun setSkinName(value: String) {
		entityData.set(SKIN_NAME, PersonSkinNames.normalize(value))
	}

	override fun addAdditionalSaveData(tag: CompoundTag) {
		super.addAdditionalSaveData(tag)
		tag.putString("QuestFrameworkSkinName", skinName())
	}

	override fun readAdditionalSaveData(tag: CompoundTag) {
		super.readAdditionalSaveData(tag)
		setSkinName(tag.getString("QuestFrameworkSkinName"))
	}

	override fun removeWhenFarAway(distanceToClosestPlayer: Double): Boolean = false

	companion object {
		private val SKIN_NAME: EntityDataAccessor<String> =
			SynchedEntityData.defineId(PersonEntity::class.java, EntityDataSerializers.STRING)

		fun createAttributes(): AttributeSupplier.Builder =
			Mob.createMobAttributes()
				.add(Attributes.MAX_HEALTH, 20.0)
				.add(Attributes.MOVEMENT_SPEED, 0.30)
				.add(Attributes.FOLLOW_RANGE, 32.0)
				.add(Attributes.KNOCKBACK_RESISTANCE, 0.1)
	}
}

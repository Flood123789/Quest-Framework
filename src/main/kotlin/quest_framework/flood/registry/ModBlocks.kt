package quest_framework.flood.registry

import net.fabricmc.fabric.api.`object`.builder.v1.block.entity.FabricBlockEntityTypeBuilder
import net.minecraft.core.Registry
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockBehaviour
import quest_framework.flood.QuestFramework
import quest_framework.flood.block.QuestBlockEntity
import quest_framework.flood.block.QuestCarpetBlock
import quest_framework.flood.block.QuestCubeBlock
import quest_framework.flood.block.QuestDoorBlock
import quest_framework.flood.block.QuestFenceBlock
import quest_framework.flood.block.QuestSlabBlock
import quest_framework.flood.block.QuestStairsBlock
import quest_framework.flood.block.QuestTorchBlock
import quest_framework.flood.block.QuestWallBlock

/** Registers dynamic quest block shells and their shared block-entity type. */
object ModBlocks {
	val DUMMY_BLOCK: Block = QuestCubeBlock(BlockBehaviour.Properties.copy(Blocks.STONE))
	val DUMMY_TORCH_BLOCK: Block = QuestTorchBlock(BlockBehaviour.Properties.copy(Blocks.TORCH).lightLevel { 14 })
	val DUMMY_STAIRS_BLOCK: Block = QuestStairsBlock(Blocks.STONE.defaultBlockState(), BlockBehaviour.Properties.copy(Blocks.STONE_STAIRS))
	val DUMMY_WALL_BLOCK: Block = QuestWallBlock(BlockBehaviour.Properties.copy(Blocks.COBBLESTONE_WALL))
	val DUMMY_FENCE_BLOCK: Block = QuestFenceBlock(BlockBehaviour.Properties.copy(Blocks.OAK_FENCE))
	val DUMMY_DOOR_BLOCK: Block = QuestDoorBlock(BlockBehaviour.Properties.copy(Blocks.IRON_DOOR))
	val DUMMY_SLAB_BLOCK: Block = QuestSlabBlock(BlockBehaviour.Properties.copy(Blocks.STONE_SLAB))
	val DUMMY_CARPET_BLOCK: Block = QuestCarpetBlock(BlockBehaviour.Properties.copy(Blocks.WHITE_CARPET))

	val QUEST_BLOCK_ENTITY: BlockEntityType<QuestBlockEntity> = Registry.register(
		BuiltInRegistries.BLOCK_ENTITY_TYPE,
		QuestFramework.id("quest_block_entity"),
		FabricBlockEntityTypeBuilder.create(
			::QuestBlockEntity,
			DUMMY_BLOCK,
			DUMMY_TORCH_BLOCK,
			DUMMY_STAIRS_BLOCK,
			DUMMY_WALL_BLOCK,
			DUMMY_FENCE_BLOCK,
			DUMMY_DOOR_BLOCK,
			DUMMY_SLAB_BLOCK,
			DUMMY_CARPET_BLOCK
		).build()
	)

	fun register() {
		Registry.register(BuiltInRegistries.BLOCK, QuestFramework.id("dummy_block"), DUMMY_BLOCK)
		Registry.register(BuiltInRegistries.BLOCK, QuestFramework.id("dummy_torch"), DUMMY_TORCH_BLOCK)
		Registry.register(BuiltInRegistries.BLOCK, QuestFramework.id("dummy_stairs"), DUMMY_STAIRS_BLOCK)
		Registry.register(BuiltInRegistries.BLOCK, QuestFramework.id("dummy_wall"), DUMMY_WALL_BLOCK)
		Registry.register(BuiltInRegistries.BLOCK, QuestFramework.id("dummy_fence"), DUMMY_FENCE_BLOCK)
		Registry.register(BuiltInRegistries.BLOCK, QuestFramework.id("dummy_door"), DUMMY_DOOR_BLOCK)
		Registry.register(BuiltInRegistries.BLOCK, QuestFramework.id("dummy_slab"), DUMMY_SLAB_BLOCK)
		Registry.register(BuiltInRegistries.BLOCK, QuestFramework.id("dummy_carpet"), DUMMY_CARPET_BLOCK)
	}
}

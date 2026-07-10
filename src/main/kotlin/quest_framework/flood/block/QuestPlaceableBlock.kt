package quest_framework.flood.block

import net.minecraft.core.BlockPos
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.CarpetBlock
import net.minecraft.world.level.block.DoorBlock
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.FenceBlock
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.level.block.SlabBlock
import net.minecraft.world.level.block.StairBlock
import net.minecraft.world.level.block.WallBlock
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.BlockSetType
import quest_framework.flood.item.QuestItemService

internal fun populateBlockEntityFromStack(level: Level, pos: BlockPos, stack: ItemStack) {
	val be = level.getBlockEntity(pos) as? QuestBlockEntity ?: return
	be.questId = stack.tag?.getString(QuestItemService.QUEST_ID_TAG).orEmpty()
	be.itemId = stack.tag?.getString(QuestItemService.ITEM_ID_TAG).orEmpty()
	be.textureKey = stack.tag?.getString(QuestItemService.TEXTURE_TAG).orEmpty()
	be.blockShape = stack.tag?.getString(QuestItemService.BLOCK_SHAPE_TAG).orEmpty()
	be.setChanged()
	level.sendBlockUpdated(pos, level.getBlockState(pos), level.getBlockState(pos), 3)
}

internal fun cloneQuestBlockStack(level: BlockGetter, pos: BlockPos, baseItem: net.minecraft.world.item.Item): ItemStack {
	val be = level.getBlockEntity(pos) as? QuestBlockEntity ?: return ItemStack(baseItem)
	val stack = ItemStack(baseItem)
	val tag = stack.getOrCreateTag()
	if (be.questId.isNotEmpty()) tag.putString(QuestItemService.QUEST_ID_TAG, be.questId)
	if (be.itemId.isNotEmpty()) tag.putString(QuestItemService.ITEM_ID_TAG, be.itemId)
	if (be.textureKey.isNotEmpty()) tag.putString(QuestItemService.TEXTURE_TAG, be.textureKey)
	if (be.blockShape.isNotEmpty()) tag.putString(QuestItemService.BLOCK_SHAPE_TAG, be.blockShape)
	return stack
}

class QuestCubeBlock(properties: BlockBehaviour.Properties) : Block(properties), EntityBlock {
	override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = QuestBlockEntity(pos, state)
	override fun getRenderShape(state: BlockState): RenderShape = RenderShape.ENTITYBLOCK_ANIMATED
	override fun setPlacedBy(level: Level, pos: BlockPos, state: BlockState, placer: LivingEntity?, stack: ItemStack) {
		super.setPlacedBy(level, pos, state, placer, stack)
		populateBlockEntityFromStack(level, pos, stack)
	}
	override fun getCloneItemStack(level: BlockGetter, pos: BlockPos, state: BlockState): ItemStack =
		cloneQuestBlockStack(level, pos, asItem())
}

class QuestTorchBlock(properties: BlockBehaviour.Properties) : Block(properties), EntityBlock {
	override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = QuestBlockEntity(pos, state)
	override fun getRenderShape(state: BlockState): RenderShape = RenderShape.ENTITYBLOCK_ANIMATED
	override fun setPlacedBy(level: Level, pos: BlockPos, state: BlockState, placer: LivingEntity?, stack: ItemStack) {
		super.setPlacedBy(level, pos, state, placer, stack)
		populateBlockEntityFromStack(level, pos, stack)
	}
	override fun getCloneItemStack(level: BlockGetter, pos: BlockPos, state: BlockState): ItemStack =
		cloneQuestBlockStack(level, pos, asItem())
}

class QuestStairsBlock(baseState: BlockState, properties: BlockBehaviour.Properties) : StairBlock(baseState, properties), EntityBlock {
	override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = QuestBlockEntity(pos, state)
	override fun getRenderShape(state: BlockState): RenderShape = RenderShape.ENTITYBLOCK_ANIMATED
	override fun setPlacedBy(level: Level, pos: BlockPos, state: BlockState, placer: LivingEntity?, stack: ItemStack) {
		super.setPlacedBy(level, pos, state, placer, stack)
		populateBlockEntityFromStack(level, pos, stack)
	}
	override fun getCloneItemStack(level: BlockGetter, pos: BlockPos, state: BlockState): ItemStack =
		cloneQuestBlockStack(level, pos, asItem())
}

class QuestWallBlock(properties: BlockBehaviour.Properties) : WallBlock(properties), EntityBlock {
	override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = QuestBlockEntity(pos, state)
	override fun getRenderShape(state: BlockState): RenderShape = RenderShape.ENTITYBLOCK_ANIMATED
	override fun setPlacedBy(level: Level, pos: BlockPos, state: BlockState, placer: LivingEntity?, stack: ItemStack) {
		super.setPlacedBy(level, pos, state, placer, stack)
		populateBlockEntityFromStack(level, pos, stack)
	}
	override fun getCloneItemStack(level: BlockGetter, pos: BlockPos, state: BlockState): ItemStack =
		cloneQuestBlockStack(level, pos, asItem())
}

class QuestFenceBlock(properties: BlockBehaviour.Properties) : FenceBlock(properties), EntityBlock {
	override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = QuestBlockEntity(pos, state)
	override fun getRenderShape(state: BlockState): RenderShape = RenderShape.ENTITYBLOCK_ANIMATED
	override fun setPlacedBy(level: Level, pos: BlockPos, state: BlockState, placer: LivingEntity?, stack: ItemStack) {
		super.setPlacedBy(level, pos, state, placer, stack)
		populateBlockEntityFromStack(level, pos, stack)
	}
	override fun getCloneItemStack(level: BlockGetter, pos: BlockPos, state: BlockState): ItemStack =
		cloneQuestBlockStack(level, pos, asItem())
}

class QuestDoorBlock(properties: BlockBehaviour.Properties, type: BlockSetType = BlockSetType.IRON) : DoorBlock(properties, type), EntityBlock {
	override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = QuestBlockEntity(pos, state)
	override fun getRenderShape(state: BlockState): RenderShape = RenderShape.ENTITYBLOCK_ANIMATED
	override fun setPlacedBy(level: Level, pos: BlockPos, state: BlockState, placer: LivingEntity?, stack: ItemStack) {
		super.setPlacedBy(level, pos, state, placer, stack)
		populateBlockEntityFromStack(level, pos, stack)
	}
	override fun getCloneItemStack(level: BlockGetter, pos: BlockPos, state: BlockState): ItemStack =
		cloneQuestBlockStack(level, pos, asItem())
}

class QuestSlabBlock(properties: BlockBehaviour.Properties) : SlabBlock(properties), EntityBlock {
	override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = QuestBlockEntity(pos, state)
	override fun getRenderShape(state: BlockState): RenderShape = RenderShape.ENTITYBLOCK_ANIMATED
	override fun setPlacedBy(level: Level, pos: BlockPos, state: BlockState, placer: LivingEntity?, stack: ItemStack) {
		super.setPlacedBy(level, pos, state, placer, stack)
		populateBlockEntityFromStack(level, pos, stack)
	}
	override fun getCloneItemStack(level: BlockGetter, pos: BlockPos, state: BlockState): ItemStack =
		cloneQuestBlockStack(level, pos, asItem())
}

class QuestCarpetBlock(properties: BlockBehaviour.Properties) : CarpetBlock(properties), EntityBlock {
	override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = QuestBlockEntity(pos, state)
	override fun getRenderShape(state: BlockState): RenderShape = RenderShape.ENTITYBLOCK_ANIMATED
	override fun setPlacedBy(level: Level, pos: BlockPos, state: BlockState, placer: LivingEntity?, stack: ItemStack) {
		super.setPlacedBy(level, pos, state, placer, stack)
		populateBlockEntityFromStack(level, pos, stack)
	}
	override fun getCloneItemStack(level: BlockGetter, pos: BlockPos, state: BlockState): ItemStack =
		cloneQuestBlockStack(level, pos, asItem())
}

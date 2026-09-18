package quest_framework.flood.block

import net.minecraft.core.BlockPos
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.storage.loot.LootParams
import net.minecraft.world.level.storage.loot.parameters.LootContextParams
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
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf
import quest_framework.flood.item.QuestItemService

/** Copies dynamic item NBT into the newly placed block entity. */
internal fun populateBlockEntityFromStack(level: Level, pos: BlockPos, stack: ItemStack) {
	val be = level.getBlockEntity(pos) as? QuestBlockEntity ?: return
	be.questId = stack.tag?.getString(QuestItemService.QUEST_ID_TAG).orEmpty()
	be.itemId = stack.tag?.getString(QuestItemService.ITEM_ID_TAG).orEmpty()
	be.textureKey = stack.tag?.getString(QuestItemService.TEXTURE_TAG).orEmpty()
	be.blockShape = stack.tag?.getString(QuestItemService.BLOCK_SHAPE_TAG).orEmpty()
	be.itemTag = stack.tag?.copy() ?: net.minecraft.nbt.CompoundTag()
	be.setChanged()
	level.sendBlockUpdated(pos, level.getBlockState(pos), level.getBlockState(pos), 3)
}

/** Reconstructs the original quest item when the player uses pick-block. */
internal fun cloneQuestBlockStack(level: BlockGetter, pos: BlockPos, baseItem: net.minecraft.world.item.Item): ItemStack {
	val be = level.getBlockEntity(pos) as? QuestBlockEntity ?: return ItemStack(baseItem)
	val stack = ItemStack(baseItem)
	if (!be.itemTag.isEmpty) {
		stack.tag = be.itemTag.copy()
		return stack
	}
	val tag = stack.getOrCreateTag()
	if (be.questId.isNotEmpty()) tag.putString(QuestItemService.QUEST_ID_TAG, be.questId)
	if (be.itemId.isNotEmpty()) tag.putString(QuestItemService.ITEM_ID_TAG, be.itemId)
	if (be.textureKey.isNotEmpty()) tag.putString(QuestItemService.TEXTURE_TAG, be.textureKey)
	if (be.blockShape.isNotEmpty()) tag.putString(QuestItemService.BLOCK_SHAPE_TAG, be.blockShape)
	return stack
}

/** Default loot behavior: every generated block returns its exact authored item. */
internal fun questBlockDrops(builder: LootParams.Builder, baseItem: net.minecraft.world.item.Item): MutableList<ItemStack> {
	val be = builder.getOptionalParameter(LootContextParams.BLOCK_ENTITY) as? QuestBlockEntity
	val stack = ItemStack(baseItem)
	if (be != null) {
		if (!be.itemTag.isEmpty) {
			stack.tag = be.itemTag.copy()
		} else {
			val tag = stack.orCreateTag
			if (be.questId.isNotEmpty()) tag.putString(QuestItemService.QUEST_ID_TAG, be.questId)
			if (be.itemId.isNotEmpty()) tag.putString(QuestItemService.ITEM_ID_TAG, be.itemId)
			if (be.textureKey.isNotEmpty()) tag.putString(QuestItemService.TEXTURE_TAG, be.textureKey)
			if (be.blockShape.isNotEmpty()) tag.putString(QuestItemService.BLOCK_SHAPE_TAG, be.blockShape)
		}
	}
	return mutableListOf(stack)
}

/** Full-cube shell rendered with quest-authored texture metadata. */
class QuestCubeBlock(properties: BlockBehaviour.Properties) : Block(properties), EntityBlock {
	override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = QuestBlockEntity(pos, state)
	override fun getRenderShape(state: BlockState): RenderShape = RenderShape.ENTITYBLOCK_ANIMATED
	override fun setPlacedBy(level: Level, pos: BlockPos, state: BlockState, placer: LivingEntity?, stack: ItemStack) {
		super.setPlacedBy(level, pos, state, placer, stack)
		populateBlockEntityFromStack(level, pos, stack)
	}
	override fun getCloneItemStack(level: BlockGetter, pos: BlockPos, state: BlockState): ItemStack =
		cloneQuestBlockStack(level, pos, asItem())
	override fun getDrops(state: BlockState, builder: LootParams.Builder): MutableList<ItemStack> = questBlockDrops(builder, asItem())
}

/** Torch-sized shell rendered through the common quest block entity. */
class QuestTorchBlock(properties: BlockBehaviour.Properties) : Block(properties), EntityBlock {
	override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = QuestBlockEntity(pos, state)
	override fun getRenderShape(state: BlockState): RenderShape = RenderShape.ENTITYBLOCK_ANIMATED
	override fun setPlacedBy(level: Level, pos: BlockPos, state: BlockState, placer: LivingEntity?, stack: ItemStack) {
		super.setPlacedBy(level, pos, state, placer, stack)
		populateBlockEntityFromStack(level, pos, stack)
	}
	override fun getCloneItemStack(level: BlockGetter, pos: BlockPos, state: BlockState): ItemStack =
		cloneQuestBlockStack(level, pos, asItem())
	override fun getDrops(state: BlockState, builder: LootParams.Builder): MutableList<ItemStack> = questBlockDrops(builder, asItem())
}

/** Stair shell that retains vanilla collision while using dynamic rendering. */
class QuestStairsBlock(baseState: BlockState, properties: BlockBehaviour.Properties) : StairBlock(baseState, properties), EntityBlock {
	override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = QuestBlockEntity(pos, state)
	override fun getRenderShape(state: BlockState): RenderShape = RenderShape.ENTITYBLOCK_ANIMATED
	override fun setPlacedBy(level: Level, pos: BlockPos, state: BlockState, placer: LivingEntity?, stack: ItemStack) {
		super.setPlacedBy(level, pos, state, placer, stack)
		populateBlockEntityFromStack(level, pos, stack)
	}
	override fun getCloneItemStack(level: BlockGetter, pos: BlockPos, state: BlockState): ItemStack =
		cloneQuestBlockStack(level, pos, asItem())
	override fun getDrops(state: BlockState, builder: LootParams.Builder): MutableList<ItemStack> = questBlockDrops(builder, asItem())
}

/** Wall shell that retains vanilla connections while using dynamic rendering. */
class QuestWallBlock(properties: BlockBehaviour.Properties) : WallBlock(properties), EntityBlock {
	override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = QuestBlockEntity(pos, state)
	override fun getRenderShape(state: BlockState): RenderShape = RenderShape.ENTITYBLOCK_ANIMATED
	override fun setPlacedBy(level: Level, pos: BlockPos, state: BlockState, placer: LivingEntity?, stack: ItemStack) {
		super.setPlacedBy(level, pos, state, placer, stack)
		populateBlockEntityFromStack(level, pos, stack)
	}
	override fun getCloneItemStack(level: BlockGetter, pos: BlockPos, state: BlockState): ItemStack =
		cloneQuestBlockStack(level, pos, asItem())
	override fun getDrops(state: BlockState, builder: LootParams.Builder): MutableList<ItemStack> = questBlockDrops(builder, asItem())
}

/** Fence shell that retains vanilla connections while using dynamic rendering. */
class QuestFenceBlock(properties: BlockBehaviour.Properties) : FenceBlock(properties), EntityBlock {
	override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = QuestBlockEntity(pos, state)
	override fun getRenderShape(state: BlockState): RenderShape = RenderShape.ENTITYBLOCK_ANIMATED
	override fun setPlacedBy(level: Level, pos: BlockPos, state: BlockState, placer: LivingEntity?, stack: ItemStack) {
		super.setPlacedBy(level, pos, state, placer, stack)
		populateBlockEntityFromStack(level, pos, stack)
	}
	override fun getCloneItemStack(level: BlockGetter, pos: BlockPos, state: BlockState): ItemStack =
		cloneQuestBlockStack(level, pos, asItem())
	override fun getDrops(state: BlockState, builder: LootParams.Builder): MutableList<ItemStack> = questBlockDrops(builder, asItem())
}

/** Door shell whose two halves retain quest texture and shape metadata. */
class QuestDoorBlock(properties: BlockBehaviour.Properties, type: BlockSetType = BlockSetType.IRON) : DoorBlock(properties, type), EntityBlock {
	override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = QuestBlockEntity(pos, state)
	override fun getRenderShape(state: BlockState): RenderShape = RenderShape.ENTITYBLOCK_ANIMATED
	override fun setPlacedBy(level: Level, pos: BlockPos, state: BlockState, placer: LivingEntity?, stack: ItemStack) {
		super.setPlacedBy(level, pos, state, placer, stack)
		populateBlockEntityFromStack(level, pos, stack)
		val otherHalf = if (state.getValue(HALF) == DoubleBlockHalf.LOWER) pos.above() else pos.below()
		populateBlockEntityFromStack(level, otherHalf, stack)
	}
	override fun getCloneItemStack(level: BlockGetter, pos: BlockPos, state: BlockState): ItemStack =
		cloneQuestBlockStack(level, pos, asItem())
	override fun getDrops(state: BlockState, builder: LootParams.Builder): MutableList<ItemStack> = questBlockDrops(builder, asItem())
}

/** Slab shell that retains vanilla slab state while using dynamic rendering. */
class QuestSlabBlock(properties: BlockBehaviour.Properties) : SlabBlock(properties), EntityBlock {
	override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = QuestBlockEntity(pos, state)
	override fun getRenderShape(state: BlockState): RenderShape = RenderShape.ENTITYBLOCK_ANIMATED
	override fun setPlacedBy(level: Level, pos: BlockPos, state: BlockState, placer: LivingEntity?, stack: ItemStack) {
		super.setPlacedBy(level, pos, state, placer, stack)
		populateBlockEntityFromStack(level, pos, stack)
	}
	override fun getCloneItemStack(level: BlockGetter, pos: BlockPos, state: BlockState): ItemStack =
		cloneQuestBlockStack(level, pos, asItem())
	override fun getDrops(state: BlockState, builder: LootParams.Builder): MutableList<ItemStack> = questBlockDrops(builder, asItem())
}

/** Thin carpet shell rendered through the common quest block entity. */
class QuestCarpetBlock(properties: BlockBehaviour.Properties) : CarpetBlock(properties), EntityBlock {
	override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = QuestBlockEntity(pos, state)
	override fun getRenderShape(state: BlockState): RenderShape = RenderShape.ENTITYBLOCK_ANIMATED
	override fun setPlacedBy(level: Level, pos: BlockPos, state: BlockState, placer: LivingEntity?, stack: ItemStack) {
		super.setPlacedBy(level, pos, state, placer, stack)
		populateBlockEntityFromStack(level, pos, stack)
	}
	override fun getCloneItemStack(level: BlockGetter, pos: BlockPos, state: BlockState): ItemStack =
		cloneQuestBlockStack(level, pos, asItem())
	override fun getDrops(state: BlockState, builder: LootParams.Builder): MutableList<ItemStack> = questBlockDrops(builder, asItem())
}

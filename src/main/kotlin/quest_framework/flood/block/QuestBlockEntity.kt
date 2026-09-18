package quest_framework.flood.block

import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import quest_framework.flood.registry.ModBlocks

/**
 * Persists the quest item identity, dynamic texture key, and borrowed block
 * shape after a dummy quest block is placed into the world.
 */
class QuestBlockEntity(
	pos: BlockPos,
	state: BlockState,
) : BlockEntity(ModBlocks.QUEST_BLOCK_ENTITY, pos, state) {
	var questId: String = ""
	var itemId: String = ""
	var textureKey: String = ""
	var blockShape: String = ""
	var itemTag: CompoundTag = CompoundTag()

	override fun load(tag: CompoundTag) {
		super.load(tag)
		questId = tag.getString("QuestId")
		itemId = tag.getString("ItemId")
		textureKey = tag.getString("TextureKey")
		blockShape = tag.getString("BlockShape")
		itemTag = tag.getCompound("ItemTag").copy()
	}

	override fun saveAdditional(tag: CompoundTag) {
		super.saveAdditional(tag)
		tag.putString("QuestId", questId)
		tag.putString("ItemId", itemId)
		tag.putString("TextureKey", textureKey)
		tag.putString("BlockShape", blockShape)
		if (!itemTag.isEmpty) tag.put("ItemTag", itemTag.copy())
	}

	override fun getUpdatePacket(): Packet<ClientGamePacketListener>? =
		ClientboundBlockEntityDataPacket.create(this)

	override fun getUpdateTag(): CompoundTag = saveWithoutMetadata()
}

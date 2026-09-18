package quest_framework.flood.client

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.block.model.BakedQuad
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.util.RandomSource
import net.minecraft.world.level.block.state.BlockState
import quest_framework.flood.block.QuestBlockEntity

/** Renders a placed quest block using its stored shape and runtime texture. */
class QuestBlockEntityRenderer(context: BlockEntityRendererProvider.Context) : BlockEntityRenderer<QuestBlockEntity> {
	override fun render(
		blockEntity: QuestBlockEntity,
		partialTick: Float,
		poseStack: PoseStack,
		bufferSource: MultiBufferSource,
		combinedLight: Int,
		combinedOverlay: Int,
	) {
		val texture = resolveTexture(blockEntity)
		val shapeState = resolveShapeState(blockEntity)
		val model = Minecraft.getInstance().blockRenderer.blockModelShaper.getBlockModel(shapeState)
		val consumer = bufferSource.getBuffer(RenderType.entityCutout(texture))
		val pose = poseStack.last()
		val random = RandomSource.create(42L)
		val sides: List<Direction?> = Direction.entries + null

		sides.forEach { side ->
			random.setSeed(42L)
			model.getQuads(shapeState, side, random).forEach { quad ->
				emitRemappedQuad(pose, consumer, quad, combinedLight, combinedOverlay)
			}
		}
	}

	private fun resolveTexture(blockEntity: QuestBlockEntity): ResourceLocation {
		if (blockEntity.textureKey.isNotBlank()) {
			val cached = QuestTextureClientCache.location(blockEntity.textureKey)
			if (cached != null) return cached
		}
		return ResourceLocation("minecraft", "textures/block/stone.png")
	}

	private fun resolveShapeState(blockEntity: QuestBlockEntity): BlockState {
		if (blockEntity.blockShape.isNotBlank()) {
			val loc = ResourceLocation.tryParse(blockEntity.blockShape)
			if (loc != null) {
				val block = BuiltInRegistries.BLOCK.getOptional(loc).orElse(null)
				if (block != null) return block.defaultBlockState()
			}
		}
		return blockEntity.blockState
	}

	private fun emitRemappedQuad(
		pose: PoseStack.Pose,
		consumer: VertexConsumer,
		quad: BakedQuad,
		light: Int,
		overlay: Int,
	) {
		val sprite = quad.sprite
		val vertices = quad.vertices
		val stride = vertices.size / 4
		val normal = quad.direction
		for (vertex in 0 until 4) {
			val offset = vertex * stride
			val x = Float.fromBits(vertices[offset])
			val y = Float.fromBits(vertices[offset + 1])
			val z = Float.fromBits(vertices[offset + 2])
			val u = Float.fromBits(vertices[offset + 4])
			val v = Float.fromBits(vertices[offset + 5])
			val remappedU = ((u - sprite.u0) / (sprite.u1 - sprite.u0)).coerceIn(0f, 1f)
			val remappedV = ((v - sprite.v0) / (sprite.v1 - sprite.v0)).coerceIn(0f, 1f)
			consumer.vertex(pose.pose(), x, y, z)
				.color(255, 255, 255, 255)
				.uv(remappedU, remappedV)
				.overlayCoords(overlay)
				.uv2(light)
				.normal(pose.normal(), normal.stepX.toFloat(), normal.stepY.toFloat(), normal.stepZ.toFloat())
				.endVertex()
		}
	}
}

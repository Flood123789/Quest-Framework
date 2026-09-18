package quest_framework.flood.client

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.fabricmc.fabric.api.client.rendering.v1.ArmorRenderer
import net.fabricmc.fabric.api.client.rendering.v1.BuiltinItemRendererRegistry
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.block.model.BakedQuad
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.util.RandomSource
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.client.model.HumanoidModel
import net.minecraft.client.model.geom.ModelLayers
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.entity.ItemRenderer
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import quest_framework.flood.item.QuestItemService
import quest_framework.flood.registry.ModItems

/**
 * Renders the dummy quest items. When a stack carries a generated-texture tag
 * and the texture has been synced, that texture is drawn; otherwise a vanilla
 * texture matching the old baked models is used. Items draw as a flat sprite,
 * dummy blocks as a full cube.
 */
object QuestItemDynamicRenderer {
	private const val SPRITE_THICKNESS = 1f / 16f

	private fun vanillaItemTexture(name: String): ResourceLocation =
		ResourceLocation("minecraft", "textures/item/$name.png")

	fun register() {
		registerSprite(ModItems.DUMMY_ITEM, vanillaItemTexture("paper"))
		registerSprite(ModItems.DUMMY_KEY, vanillaItemTexture("iron_nugget"))
		registerSprite(ModItems.DUMMY_TOOL, vanillaItemTexture("iron_pickaxe"))
		registerSprite(ModItems.DUMMY_WEAPON, vanillaItemTexture("iron_sword"))
		registerSprite(ModItems.DUMMY_FOOD, vanillaItemTexture("apple"))
		registerSprite(ModItems.DUMMY_DRINK, vanillaItemTexture("honey_bottle"))
		registerSprite(ModItems.DUMMY_HELMET, vanillaItemTexture("iron_helmet"))
		registerSprite(ModItems.DUMMY_CHESTPLATE, vanillaItemTexture("iron_chestplate"))
		registerSprite(ModItems.DUMMY_LEGGINGS, vanillaItemTexture("iron_leggings"))
		registerSprite(ModItems.DUMMY_BOOTS, vanillaItemTexture("iron_boots"))
		registerCube(ModItems.DUMMY_BLOCK_ITEM, ResourceLocation("minecraft", "textures/block/bricks.png"))
		registerShape(ModItems.DUMMY_TORCH_ITEM, net.minecraft.world.level.block.Blocks.TORCH.defaultBlockState(), ResourceLocation("minecraft", "textures/block/torch.png"))
		registerShape(ModItems.DUMMY_STAIRS_ITEM, net.minecraft.world.level.block.Blocks.STONE_STAIRS.defaultBlockState(), ResourceLocation("minecraft", "textures/block/stone.png"))
		registerShape(ModItems.DUMMY_WALL_ITEM, net.minecraft.world.level.block.Blocks.COBBLESTONE_WALL.defaultBlockState(), ResourceLocation("minecraft", "textures/block/cobblestone.png"))
		registerShape(ModItems.DUMMY_FENCE_ITEM, net.minecraft.world.level.block.Blocks.OAK_FENCE.defaultBlockState(), ResourceLocation("minecraft", "textures/block/oak_planks.png"))
		registerShape(ModItems.DUMMY_DOOR_ITEM, net.minecraft.world.level.block.Blocks.IRON_DOOR.defaultBlockState(), ResourceLocation("minecraft", "textures/block/iron_block.png"))
		registerShape(ModItems.DUMMY_SLAB_ITEM, net.minecraft.world.level.block.Blocks.STONE_SLAB.defaultBlockState(), ResourceLocation("minecraft", "textures/block/stone.png"))
		registerShape(ModItems.DUMMY_CARPET_ITEM, net.minecraft.world.level.block.Blocks.WHITE_CARPET.defaultBlockState(), ResourceLocation("minecraft", "textures/block/white_wool.png"))
	}

	fun getArmorTexture(stack: ItemStack, slot: EquipmentSlot): ResourceLocation {
		val fallbackLayer1 = ResourceLocation("minecraft", "textures/models/armor/iron_layer_1.png")
		val fallbackLayer2 = ResourceLocation("minecraft", "textures/models/armor/iron_layer_2.png")
		val key = stack.tag?.getString(QuestItemService.TEXTURE_TAG).orEmpty()
		if (key.isNotBlank()) {
			val sheet = when (slot) {
				EquipmentSlot.LEGS ->
					QuestTextureClientCache.location("${key}_sheet_layer_2")
						?: QuestTextureClientCache.location("${key}_sheet_legs")
						?: QuestTextureClientCache.location("${key}_sheet")
				EquipmentSlot.FEET ->
					QuestTextureClientCache.location("${key}_sheet_feet")
						?: QuestTextureClientCache.location("${key}_sheet_layer_1")
						?: QuestTextureClientCache.location("${key}_sheet")
				else ->
					QuestTextureClientCache.location("${key}_sheet_layer_1")
						?: QuestTextureClientCache.location("${key}_sheet")
			}
			if (sheet != null) return sheet
		}
		return if (slot == EquipmentSlot.LEGS) fallbackLayer2 else fallbackLayer1
	}

	private fun registerSprite(item: Item, fallback: ResourceLocation) {
		BuiltinItemRendererRegistry.INSTANCE.register(item) { stack, _, poseStack, buffers, light, overlay ->
			val key = textureKey(stack)
			renderSprite(
				stack,
				poseStack,
				buffers,
				light,
				overlay,
				texture(key, fallback),
				key.takeIf { it.isNotBlank() }?.let(QuestTextureClientCache::alphaMask),
			)
		}
	}

	private fun registerCube(item: Item, fallback: ResourceLocation) {
		BuiltinItemRendererRegistry.INSTANCE.register(item) { stack, _, poseStack, buffers, light, overlay ->
			val shape = blockShape(stack)
			if (shape != null) {
				renderBlockShape(stack, poseStack, buffers, light, overlay, texture(stack, fallback), shape)
			} else {
				renderCube(stack, poseStack, buffers, light, overlay, texture(stack, fallback))
			}
		}
	}

	private fun registerShape(item: Item, defaultShape: BlockState, fallback: ResourceLocation) {
		BuiltinItemRendererRegistry.INSTANCE.register(item) { stack, _, poseStack, buffers, light, overlay ->
			val shape = blockShape(stack) ?: defaultShape
			renderBlockShape(stack, poseStack, buffers, light, overlay, texture(stack, fallback), shape)
		}
	}

	private fun blockShape(stack: ItemStack): BlockState? {
		val id = stack.tag?.getString(QuestItemService.BLOCK_SHAPE_TAG).orEmpty()
		if (id.isBlank()) {
			return null
		}
		val location = ResourceLocation.tryParse(id) ?: return null
		return BuiltInRegistries.BLOCK.getOptional(location)
			.map { it.defaultBlockState() }
			.filter { !it.isAir }
			.orElse(null)
	}

	// Draws the borrowed block model with every face's UVs remapped from its
	// original atlas sprite onto the generated texture, so any block shape
	// (stairs, walls, another mod's model) renders in the AI-generated skin.
	private fun renderBlockShape(
		stack: ItemStack,
		poseStack: PoseStack,
		buffers: MultiBufferSource,
		light: Int,
		overlay: Int,
		texture: ResourceLocation,
		state: BlockState,
	) {
		val model = Minecraft.getInstance().blockRenderer.blockModelShaper.getBlockModel(state)
		val consumer = buffer(buffers, stack, texture)
		val pose = poseStack.last()
		val random = RandomSource.create(42L)
		val sides: List<Direction?> = Direction.entries + null
		sides.forEach { side ->
			random.setSeed(42L)
			model.getQuads(state, side, random).forEach { quad ->
				emitRemappedQuad(pose, consumer, quad, light, overlay)
			}
		}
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

	private fun texture(stack: ItemStack, fallback: ResourceLocation): ResourceLocation {
		return texture(textureKey(stack), fallback)
	}

	private fun texture(key: String, fallback: ResourceLocation): ResourceLocation {
		if (key.isBlank()) {
			return fallback
		}
		return QuestTextureClientCache.location(key) ?: fallback
	}

	private fun textureKey(stack: ItemStack): String =
		stack.tag?.getString(QuestItemService.TEXTURE_TAG).orEmpty()

	private fun buffer(
		buffers: MultiBufferSource,
		stack: ItemStack,
		texture: ResourceLocation,
		noCull: Boolean = false,
	): VertexConsumer =
		ItemRenderer.getFoilBufferDirect(
			buffers,
			if (noCull) RenderType.entityCutoutNoCull(texture) else RenderType.entityCutout(texture),
			true,
			stack.hasFoil(),
		)

	// The pose is the unit cube the baked model would occupy: display transforms
	// were already applied and the origin sits at the model's min corner.
	private fun renderSprite(
		stack: ItemStack,
		poseStack: PoseStack,
		buffers: MultiBufferSource,
		light: Int,
		overlay: Int,
		texture: ResourceLocation,
		alphaMask: QuestTextureClientCache.AlphaMask?,
	) {
		val consumer = buffer(buffers, stack, texture, noCull = false)
		val zFront = 0.5f + SPRITE_THICKNESS / 2f
		val zBack = 0.5f - SPRITE_THICKNESS / 2f
		// Front (+z) then back (-z), with a thin shell around opaque edge
		// pixels so generated icons have the same visual weight as vanilla
		// generated item models.
		quad(
			poseStack, consumer, light, overlay,
			floatArrayOf(0f, 1f, zFront, 0f, 0f),
			floatArrayOf(0f, 0f, zFront, 0f, 1f),
			floatArrayOf(1f, 0f, zFront, 1f, 1f),
			floatArrayOf(1f, 1f, zFront, 1f, 0f),
			0f, 0f, 1f,
		)
		quad(
			poseStack, consumer, light, overlay,
			floatArrayOf(1f, 1f, zBack, 0f, 0f),
			floatArrayOf(1f, 0f, zBack, 0f, 1f),
			floatArrayOf(0f, 0f, zBack, 1f, 1f),
			floatArrayOf(0f, 1f, zBack, 1f, 0f),
			0f, 0f, -1f,
		)
		val mask = alphaMask?.takeIf { it.width in 1..64 && it.height in 1..64 }
		if (mask == null) {
			renderFullSpriteSides(poseStack, consumer, light, overlay, zFront, zBack)
		} else {
			renderPixelSides(poseStack, consumer, light, overlay, mask, zFront, zBack)
		}
	}

	private fun renderFullSpriteSides(
		poseStack: PoseStack,
		consumer: VertexConsumer,
		light: Int,
		overlay: Int,
		zFront: Float,
		zBack: Float,
	) {
		emitWestEdge(poseStack, consumer, light, overlay, 0f, 1f, 0f, zFront, zBack, 0f, 1f, 0f, 1f)
		emitEastEdge(poseStack, consumer, light, overlay, 1f, 1f, 0f, zFront, zBack, 0f, 1f, 0f, 1f)
		emitTopEdge(poseStack, consumer, light, overlay, 0f, 1f, 1f, zFront, zBack, 0f, 1f, 0f, 1f)
		emitBottomEdge(poseStack, consumer, light, overlay, 0f, 1f, 0f, zFront, zBack, 0f, 1f, 0f, 1f)
	}

	private fun renderPixelSides(
		poseStack: PoseStack,
		consumer: VertexConsumer,
		light: Int,
		overlay: Int,
		mask: QuestTextureClientCache.AlphaMask,
		zFront: Float,
		zBack: Float,
	) {
		val width = mask.width.toFloat()
		val height = mask.height.toFloat()
		for (y in 0 until mask.height) {
			for (x in 0 until mask.width) {
				if (!mask.isOpaque(x, y)) {
					continue
				}
				val x0 = x / width
				val x1 = (x + 1) / width
				val yTop = 1f - y / height
				val yBottom = 1f - (y + 1) / height
				val u0 = x / width
				val u1 = (x + 1) / width
				val v0 = y / height
				val v1 = (y + 1) / height
				if (!mask.isOpaque(x - 1, y)) {
					emitWestEdge(poseStack, consumer, light, overlay, x0, yTop, yBottom, zFront, zBack, u0, u1, v0, v1)
				}
				if (!mask.isOpaque(x + 1, y)) {
					emitEastEdge(poseStack, consumer, light, overlay, x1, yTop, yBottom, zFront, zBack, u0, u1, v0, v1)
				}
				if (!mask.isOpaque(x, y - 1)) {
					emitTopEdge(poseStack, consumer, light, overlay, x0, x1, yTop, zFront, zBack, u0, u1, v0, v1)
				}
				if (!mask.isOpaque(x, y + 1)) {
					emitBottomEdge(poseStack, consumer, light, overlay, x0, x1, yBottom, zFront, zBack, u0, u1, v0, v1)
				}
			}
		}
	}

	private fun emitWestEdge(
		poseStack: PoseStack,
		consumer: VertexConsumer,
		light: Int,
		overlay: Int,
		x: Float,
		yTop: Float,
		yBottom: Float,
		zFront: Float,
		zBack: Float,
		u0: Float,
		u1: Float,
		v0: Float,
		v1: Float,
	) {
		quad(
			poseStack, consumer, light, overlay,
			floatArrayOf(x, yTop, zBack, u0, v0),
			floatArrayOf(x, yBottom, zBack, u0, v1),
			floatArrayOf(x, yBottom, zFront, u1, v1),
			floatArrayOf(x, yTop, zFront, u1, v0),
			-1f, 0f, 0f,
		)
	}

	private fun emitEastEdge(
		poseStack: PoseStack,
		consumer: VertexConsumer,
		light: Int,
		overlay: Int,
		x: Float,
		yTop: Float,
		yBottom: Float,
		zFront: Float,
		zBack: Float,
		u0: Float,
		u1: Float,
		v0: Float,
		v1: Float,
	) {
		quad(
			poseStack, consumer, light, overlay,
			floatArrayOf(x, yTop, zFront, u0, v0),
			floatArrayOf(x, yBottom, zFront, u0, v1),
			floatArrayOf(x, yBottom, zBack, u1, v1),
			floatArrayOf(x, yTop, zBack, u1, v0),
			1f, 0f, 0f,
		)
	}

	private fun emitTopEdge(
		poseStack: PoseStack,
		consumer: VertexConsumer,
		light: Int,
		overlay: Int,
		x0: Float,
		x1: Float,
		y: Float,
		zFront: Float,
		zBack: Float,
		u0: Float,
		u1: Float,
		v0: Float,
		v1: Float,
	) {
		quad(
			poseStack, consumer, light, overlay,
			floatArrayOf(x0, y, zFront, u0, v0),
			floatArrayOf(x0, y, zBack, u0, v1),
			floatArrayOf(x1, y, zBack, u1, v1),
			floatArrayOf(x1, y, zFront, u1, v0),
			0f, 1f, 0f,
		)
	}

	private fun emitBottomEdge(
		poseStack: PoseStack,
		consumer: VertexConsumer,
		light: Int,
		overlay: Int,
		x0: Float,
		x1: Float,
		y: Float,
		zFront: Float,
		zBack: Float,
		u0: Float,
		u1: Float,
		v0: Float,
		v1: Float,
	) {
		quad(
			poseStack, consumer, light, overlay,
			floatArrayOf(x0, y, zBack, u0, v0),
			floatArrayOf(x0, y, zFront, u0, v1),
			floatArrayOf(x1, y, zFront, u1, v1),
			floatArrayOf(x1, y, zBack, u1, v0),
			0f, -1f, 0f,
		)
	}

	private fun renderCube(
		stack: ItemStack,
		poseStack: PoseStack,
		buffers: MultiBufferSource,
		light: Int,
		overlay: Int,
		texture: ResourceLocation,
	) {
		val consumer = buffer(buffers, stack, texture)
		// South +z
		quad(
			poseStack, consumer, light, overlay,
			floatArrayOf(0f, 1f, 1f, 0f, 0f),
			floatArrayOf(0f, 0f, 1f, 0f, 1f),
			floatArrayOf(1f, 0f, 1f, 1f, 1f),
			floatArrayOf(1f, 1f, 1f, 1f, 0f),
			0f, 0f, 1f,
		)
		// North -z
		quad(
			poseStack, consumer, light, overlay,
			floatArrayOf(1f, 1f, 0f, 0f, 0f),
			floatArrayOf(1f, 0f, 0f, 0f, 1f),
			floatArrayOf(0f, 0f, 0f, 1f, 1f),
			floatArrayOf(0f, 1f, 0f, 1f, 0f),
			0f, 0f, -1f,
		)
		// East +x
		quad(
			poseStack, consumer, light, overlay,
			floatArrayOf(1f, 1f, 1f, 0f, 0f),
			floatArrayOf(1f, 0f, 1f, 0f, 1f),
			floatArrayOf(1f, 0f, 0f, 1f, 1f),
			floatArrayOf(1f, 1f, 0f, 1f, 0f),
			1f, 0f, 0f,
		)
		// West -x
		quad(
			poseStack, consumer, light, overlay,
			floatArrayOf(0f, 1f, 0f, 0f, 0f),
			floatArrayOf(0f, 0f, 0f, 0f, 1f),
			floatArrayOf(0f, 0f, 1f, 1f, 1f),
			floatArrayOf(0f, 1f, 1f, 1f, 0f),
			-1f, 0f, 0f,
		)
		// Up +y
		quad(
			poseStack, consumer, light, overlay,
			floatArrayOf(0f, 1f, 0f, 0f, 0f),
			floatArrayOf(0f, 1f, 1f, 0f, 1f),
			floatArrayOf(1f, 1f, 1f, 1f, 1f),
			floatArrayOf(1f, 1f, 0f, 1f, 0f),
			0f, 1f, 0f,
		)
		// Down -y
		quad(
			poseStack, consumer, light, overlay,
			floatArrayOf(0f, 0f, 1f, 0f, 0f),
			floatArrayOf(0f, 0f, 0f, 0f, 1f),
			floatArrayOf(1f, 0f, 0f, 1f, 1f),
			floatArrayOf(1f, 0f, 1f, 1f, 0f),
			0f, -1f, 0f,
		)
	}

	private fun quad(
		poseStack: PoseStack,
		consumer: VertexConsumer,
		light: Int,
		overlay: Int,
		v0: FloatArray,
		v1: FloatArray,
		v2: FloatArray,
		v3: FloatArray,
		nx: Float,
		ny: Float,
		nz: Float,
	) {
		val pose = poseStack.last()
		for (vertex in arrayOf(v0, v1, v2, v3)) {
			consumer.vertex(pose.pose(), vertex[0], vertex[1], vertex[2])
				.color(255, 255, 255, 255)
				.uv(vertex[3], vertex[4])
				.overlayCoords(overlay)
				.uv2(light)
				.normal(pose.normal(), nx, ny, nz)
				.endVertex()
		}
	}
}

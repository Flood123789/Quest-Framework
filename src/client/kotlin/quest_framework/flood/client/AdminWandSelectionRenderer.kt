package quest_framework.flood.client

import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext
import net.minecraft.client.gui.Font
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.LevelRenderer
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.world.item.ItemStack
import net.minecraft.world.phys.AABB
import quest_framework.flood.admin.AdminWandItem
import quest_framework.flood.item.QuestItemContainerRegistry
import quest_framework.flood.npc.QuestNpcRegistry
import quest_framework.flood.place.PlaceRegistry
import quest_framework.flood.registry.ModItems

/** Draws selected positions, regions, entities, and editor labels in-world. */
object AdminWandSelectionRenderer {
	private const val LABEL_MAX_DISTANCE_SQR = 144.0 * 144.0
	private const val LABEL_BACKGROUND = 0x66000000
	private const val FULL_BRIGHT = 0xF000F0
	private var disabledAfterRenderError = false

	private data class OverlayLabel(
		val text: String,
		val x: Double,
		val y: Double,
		val z: Double,
		val backgroundColor: Int,
	)

	fun register() {
		WorldRenderEvents.AFTER_TRANSLUCENT.register(::render)
	}

	private fun render(context: WorldRenderContext) {
		if (disabledAfterRenderError) {
			return
		}
		try {
			renderSafely(context)
		} catch (exception: Exception) {
			disabledAfterRenderError = true
			quest_framework.flood.QuestFramework.LOGGER.error("Disabled admin wand editor overlay after render failure.", exception)
		}
	}

	private fun renderSafely(context: WorldRenderContext) {
		val minecraft = Minecraft.getInstance()
		val player = minecraft.player ?: return
		val level = minecraft.level ?: return
		val stack = selectedWand(player.mainHandItem, player.offhandItem) ?: return
		val tag = stack.tag
		val camera = context.camera().position
		val consumer = context.consumers()?.getBuffer(RenderType.lines()) ?: return
		val dimension = level.dimension().location().toString()
		val labels = mutableListOf<OverlayLabel>()

		if (tag != null && tag.getString(AdminWandItem.WAND_DIMENSION_TAG) == dimension) {
			val first = readBlockPos(tag.getIntArray(AdminWandItem.WAND_POS_1_TAG))
			if (first != null) {
				val second = readBlockPos(tag.getIntArray(AdminWandItem.WAND_POS_2_TAG)) ?: first
				renderBox(context, consumer, selectionBox(first, second).move(-camera.x, -camera.y, -camera.z), 0.15f, 0.85f, 1.0f)
				labels.add(OverlayLabel(
					"Selection",
					(first.x + second.x) / 2.0 + 0.5,
					maxOf(first.y, second.y).toDouble() + 1.35,
					(first.z + second.z) / 2.0 + 0.5,
					0x66D9FFFF,
				))
			}
		}

		if (overlayEnabled(stack)) {
			renderEditorOverlay(context, consumer, labels, dimension, camera.x, camera.y, camera.z)
		}
		labels.forEach { label ->
			renderLabel(minecraft, context, label.text, label.x, label.y, label.z, camera.x, camera.y, camera.z, label.backgroundColor)
		}
	}

	private fun renderEditorOverlay(
		context: WorldRenderContext,
		consumer: com.mojang.blaze3d.vertex.VertexConsumer,
		labels: MutableList<OverlayLabel>,
		dimension: String,
		cameraX: Double,
		cameraY: Double,
		cameraZ: Double,
	) {
		PlaceRegistry.all()
			.filter { it.dimension == dimension }
			.forEach { place ->
				val bounds = place.bounds.normalize()
				val box = AABB(
					bounds.min[0].toDouble(),
					bounds.min[1].toDouble(),
					bounds.min[2].toDouble(),
					bounds.max[0].toDouble() + 1.0,
					bounds.max[1].toDouble() + 1.0,
					bounds.max[2].toDouble() + 1.0,
				)
				renderBox(
					context,
					consumer,
					box.move(-cameraX, -cameraY, -cameraZ),
					0.25f,
					1.0f,
					0.45f,
				)
				labels.add(OverlayLabel(
					"Place: ${place.id} (${place.displayName})",
					box.center.x,
					box.maxY + 0.6,
					box.center.z,
					0x883BFF73.toInt(),
				))
				place.anchors.forEach { (anchorId, anchor) ->
					renderBlockBox(context, consumer, BlockPos(anchor.x, anchor.y, anchor.z), cameraX, cameraY, cameraZ, 1.0f, 0.9f, 0.2f)
					labels.add(OverlayLabel(
						"Anchor: ${place.id}.$anchorId",
						anchor.x + 0.5,
						anchor.y + 1.25,
						anchor.z + 0.5,
						0x88FFE566.toInt(),
					))
				}
			}

		QuestNpcRegistry.all()
			.flatMap { npc -> npc.movement.map { step -> npc to step } }
			.filter { (_, step) -> step.dimension == dimension }
			.forEach { (npc, step) ->
				val markerY = step.y + 0.15
				renderBox(
					context,
					consumer,
					AABB(step.x - 0.28, markerY, step.z - 0.28, step.x + 0.28, markerY + 0.75, step.z + 0.28)
						.move(-cameraX, -cameraY, -cameraZ),
					0.95f,
					0.25f,
					1.0f,
				)
				labels.add(OverlayLabel(
					"Node: ${npc.npcId}.${step.stage} #${step.order} ${step.name}",
					step.x,
					step.y + 1.35,
					step.z,
					0x88F25CFF.toInt(),
				))
			}

		val server = Minecraft.getInstance().singleplayerServer ?: return
		QuestItemContainerRegistry.all(server)
			.filter { it.dimension == dimension }
			.forEach { reference ->
				renderBlockBox(context, consumer, reference.pos(), cameraX, cameraY, cameraZ, 1.0f, 0.55f, 0.1f)
				labels.add(OverlayLabel(
					"Quest chest: ${reference.questId}/${reference.itemId} x${reference.count}",
					reference.x + 0.5,
					reference.y + 1.25,
					reference.z + 0.5,
					0x88FF9633.toInt(),
				))
			}
	}

	private fun overlayEnabled(stack: ItemStack): Boolean {
		val tag = stack.tag ?: return true
		return !tag.contains(AdminWandItem.WAND_SHOW_EDITOR_OVERLAY_TAG) ||
			tag.getBoolean(AdminWandItem.WAND_SHOW_EDITOR_OVERLAY_TAG)
	}

	private fun selectedWand(mainHand: ItemStack, offHand: ItemStack): ItemStack? =
		when {
			mainHand.`is`(ModItems.ADMIN_WAND) -> mainHand
			offHand.`is`(ModItems.ADMIN_WAND) -> offHand
			else -> null
		}

	private fun readBlockPos(values: IntArray): BlockPos? {
		if (values.size < 3) {
			return null
		}

		return BlockPos(values[0], values[1], values[2])
	}

	private fun renderBlockBox(
		context: WorldRenderContext,
		consumer: com.mojang.blaze3d.vertex.VertexConsumer,
		pos: BlockPos,
		cameraX: Double,
		cameraY: Double,
		cameraZ: Double,
		red: Float,
		green: Float,
		blue: Float,
	) {
		renderBox(
			context,
			consumer,
			AABB(pos).inflate(0.03).move(-cameraX, -cameraY, -cameraZ),
			red,
			green,
			blue,
		)
	}

	private fun renderBox(
		context: WorldRenderContext,
		consumer: com.mojang.blaze3d.vertex.VertexConsumer,
		box: AABB,
		red: Float,
		green: Float,
		blue: Float,
	) {
		LevelRenderer.renderLineBox(
			context.matrixStack(),
			consumer,
			box,
			red,
			green,
			blue,
			1.0f,
		)
	}

	private fun renderLabel(
		minecraft: Minecraft,
		context: WorldRenderContext,
		text: String,
		x: Double,
		y: Double,
		z: Double,
		cameraX: Double,
		cameraY: Double,
		cameraZ: Double,
		backgroundColor: Int,
	) {
		val dx = x - cameraX
		val dy = y - cameraY
		val dz = z - cameraZ
		if (dx * dx + dy * dy + dz * dz > LABEL_MAX_DISTANCE_SQR) {
			return
		}

		val consumers = context.consumers() as? MultiBufferSource.BufferSource ?: return
		val pose = context.matrixStack()
		val font = minecraft.font
		pose.pushPose()
		pose.translate(dx, dy, dz)
		pose.mulPose(context.camera().rotation())
		pose.scale(-0.025f, -0.025f, 0.025f)
		val width = font.width(text).toFloat()
		font.drawInBatch(
			Component.literal(text),
			-width / 2.0f,
			0.0f,
			0xFFFFFFFF.toInt(),
			false,
			pose.last().pose(),
			consumers,
			Font.DisplayMode.SEE_THROUGH,
			backgroundColor.takeIf { it != 0 } ?: LABEL_BACKGROUND,
			FULL_BRIGHT,
		)
		pose.popPose()
	}

	private fun selectionBox(first: BlockPos, second: BlockPos): AABB {
		val minX = minOf(first.x, second.x).toDouble()
		val minY = minOf(first.y, second.y).toDouble()
		val minZ = minOf(first.z, second.z).toDouble()
		val maxX = maxOf(first.x, second.x).toDouble() + 1.0
		val maxY = maxOf(first.y, second.y).toDouble() + 1.0
		val maxZ = maxOf(first.z, second.z).toDouble() + 1.0
		return AABB(minX, minY, minZ, maxX, maxY, maxZ)
	}
}

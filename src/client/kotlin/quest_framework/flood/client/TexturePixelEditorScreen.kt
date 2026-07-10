package quest_framework.flood.client

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.InventoryScreen
import net.minecraft.network.chat.Component
import net.minecraft.util.Mth
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.item.ItemStack
import org.joml.Quaternionf
import quest_framework.flood.item.QuestItemService
import quest_framework.flood.registry.ModItems
import quest_framework.flood.texture.ArmorSheetTemplate
import quest_framework.flood.texture.QuestTextureService
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

/**
 * Pixel editor for generated quest item textures. Handles square item icons
 * and 64x32 worn armor sheets ([sheet] mode); every paint stroke live-updates
 * the client's dynamic texture, so held items — and in sheet mode a rotating
 * armor stand preview — show the edit in real time. Save uploads the PNG to
 * the server, which re-syncs every client; Cancel rolls the preview back.
 */
class TexturePixelEditorScreen(
	private val parent: Screen?,
	private val questId: String,
	private val itemId: String,
	private val sheet: Boolean = false,
) : Screen(Component.literal(if (sheet) "Armor Sheet: $questId/$itemId" else "Texture Editor: $questId/$itemId")) {
	private var cols = 16
	private var rows = 16
	private var pixels = IntArray(cols * rows)
	private var originalPixels = IntArray(cols * rows)
	private var selectedColor = 0xFF000000.toInt()
	private var pickMode = false
	private var texturePalette: List<Int> = emptyList()
	private var pixelsLoaded = false
	private var uploaded = false
	private var pickButton: Button? = null
	private var previewStand: ArmorStand? = null

	private val textureKey: String =
		QuestTextureService.textureKey(questId, itemId) + if (sheet) "_sheet" else ""

	private val fixedPalette = listOf(
		0xFF000000.toInt(), 0xFF3F3F3F.toInt(), 0xFF7F7F7F.toInt(), 0xFFBFBFBF.toInt(),
		0xFFFFFFFF.toInt(), 0xFF6D4A2F.toInt(), 0xFFA5703F.toInt(), 0xFFD32F2F.toInt(),
		0xFFF57C00.toInt(), 0xFFFBC02D.toInt(), 0xFF4CAF50.toInt(), 0xFF2E7D32.toInt(),
		0xFF29B6F6.toInt(), 0xFF1565C0.toInt(), 0xFF7B1FA2.toInt(), 0xFFE91E63.toInt(),
	)

	override fun init() {
		if (!pixelsLoaded) {
			loadPixels()
			pixelsLoaded = true
			if (sheet) {
				pushPreview()
			}
		}
		if (sheet && previewStand == null) {
			previewStand = createPreviewStand()
		}

		val buttonY = (canvasY() + rows * cellSize() + 12).coerceAtMost(height - 24)
		addRenderableWidget(Button.builder(Component.literal("Save & Upload")) {
			save()
		}.bounds(canvasX(), buttonY, 100, 20).build())
		addRenderableWidget(Button.builder(Component.literal("Reset")) {
			pixels = originalPixels.copyOf()
			pushPreview()
		}.bounds(canvasX() + 108, buttonY, 60, 20).build())
		pickButton = addRenderableWidget(Button.builder(pickLabel()) {
			pickMode = !pickMode
			pickButton?.message = pickLabel()
		}.bounds(canvasX() + 176, buttonY, 70, 20).build())
		addRenderableWidget(Button.builder(Component.literal("Cancel")) {
			onClose()
		}.bounds(canvasX() + 254, buttonY, 60, 20).build())
	}

	override fun isPauseScreen(): Boolean = false

	override fun onClose() {
		if (!uploaded) {
			// Roll the live preview back to whatever the server last synced.
			QuestTextureClientCache.restore(textureKey)
			if (sheet) {
				QuestTextureClientCache.restore("${QuestTextureService.textureKey(questId, itemId)}_sheet_feet")
			}
		}
		minecraft?.setScreen(parent)
	}

	override fun render(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
		renderBackground(graphics)
		graphics.drawString(font, title.string, canvasX(), 12, 0xFFFFFF)
		graphics.drawString(font, "Left-click: paint   Right-click: erase   Pick: copy a canvas color", canvasX(), 24, 0xA0A0A0)

		drawCanvas(graphics, mouseX, mouseY)
		drawPalettes(graphics)
		if (sheet) {
			drawArmorStand(graphics)
		}
		super.render(graphics, mouseX, mouseY, partialTick)
	}

	override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
		if (super.mouseClicked(mouseX, mouseY, button)) {
			return true
		}
		if (handlePaletteClick(mouseX, mouseY)) {
			return true
		}
		return handleCanvas(mouseX, mouseY, button)
	}

	override fun mouseDragged(mouseX: Double, mouseY: Double, button: Int, dragX: Double, dragY: Double): Boolean {
		if (!pickMode && handleCanvas(mouseX, mouseY, button)) {
			return true
		}
		return super.mouseDragged(mouseX, mouseY, button, dragX, dragY)
	}

	private fun handleCanvas(mouseX: Double, mouseY: Double, button: Int): Boolean {
		val cell = cellSize()
		val x = ((mouseX - canvasX()) / cell).toInt()
		val y = ((mouseY - canvasY()) / cell).toInt()
		if (mouseX < canvasX() || mouseY < canvasY() || x !in 0 until cols || y !in 0 until rows) {
			return false
		}

		val index = y * cols + x
		when {
			pickMode -> {
				val picked = pixels[index]
				if ((picked ushr 24) and 0xFF >= 128) {
					selectedColor = picked
				}
				pickMode = false
				pickButton?.message = pickLabel()
			}
			button == 1 -> {
				pixels[index] = 0
				pushPreview()
			}
			else -> {
				pixels[index] = selectedColor
				pushPreview()
			}
		}
		return true
	}

	private fun handlePaletteClick(mouseX: Double, mouseY: Double): Boolean {
		allSwatches().forEach { (rect, color) ->
			val (sx, sy) = rect
			if (mouseX >= sx && mouseX < sx + SWATCH && mouseY >= sy && mouseY < sy + SWATCH) {
				selectedColor = color
				return true
			}
		}
		return false
	}

	private fun drawCanvas(graphics: GuiGraphics, mouseX: Int, mouseY: Int) {
		val cell = cellSize()
		val x0 = canvasX()
		val y0 = canvasY()
		graphics.fill(x0 - 1, y0 - 1, x0 + cols * cell + 1, y0 + rows * cell + 1, 0xFF000000.toInt())

		for (y in 0 until rows) {
			for (x in 0 until cols) {
				val px = x0 + x * cell
				val py = y0 + y * cell
				val checker = if ((x + y) % 2 == 0) 0xFF8B8B8B.toInt() else 0xFF6E6E6E.toInt()
				graphics.fill(px, py, px + cell, py + cell, checker)
				val color = pixels[y * cols + x]
				if ((color ushr 24) and 0xFF >= 128) {
					graphics.fill(px, py, px + cell, py + cell, color)
				}
			}
		}

		val hoverX = (mouseX - x0) / cell
		val hoverY = (mouseY - y0) / cell
		if (mouseX >= x0 && mouseY >= y0 && hoverX in 0 until cols && hoverY in 0 until rows) {
			val px = x0 + hoverX * cell
			val py = y0 + hoverY * cell
			graphics.fill(px, py, px + cell, py + 1, 0xFFFFFFFF.toInt())
			graphics.fill(px, py + cell - 1, px + cell, py + cell, 0xFFFFFFFF.toInt())
			graphics.fill(px, py, px + 1, py + cell, 0xFFFFFFFF.toInt())
			graphics.fill(px + cell - 1, py, px + cell, py + cell, 0xFFFFFFFF.toInt())
		}
	}

	private fun drawPalettes(graphics: GuiGraphics) {
		graphics.drawString(font, "Palette", paletteX(), canvasY() - 10, 0xFFD37A)
		allSwatches().forEach { (rect, color) ->
			val (sx, sy) = rect
			if (color == 0) {
				graphics.fill(sx, sy, sx + SWATCH, sy + SWATCH, 0xFF8B8B8B.toInt())
				graphics.fill(sx, sy, sx + SWATCH / 2, sy + SWATCH / 2, 0xFF6E6E6E.toInt())
				graphics.fill(sx + SWATCH / 2, sy + SWATCH / 2, sx + SWATCH, sy + SWATCH, 0xFF6E6E6E.toInt())
			} else {
				graphics.fill(sx, sy, sx + SWATCH, sy + SWATCH, color)
			}
			if (color == selectedColor) {
				graphics.fill(sx - 1, sy - 1, sx + SWATCH + 1, sy, 0xFFFFFFFF.toInt())
				graphics.fill(sx - 1, sy + SWATCH, sx + SWATCH + 1, sy + SWATCH + 1, 0xFFFFFFFF.toInt())
				graphics.fill(sx - 1, sy, sx, sy + SWATCH, 0xFFFFFFFF.toInt())
				graphics.fill(sx + SWATCH, sy, sx + SWATCH + 1, sy + SWATCH, 0xFFFFFFFF.toInt())
			}
		}
	}

	// Rotating dummy wearing the full set on the edited sheet, updating live.
	private fun drawArmorStand(graphics: GuiGraphics) {
		val stand = previewStand ?: return
		val angle = (System.currentTimeMillis() % 7200L) / 20f
		stand.yRot = angle
		stand.yBodyRot = angle
		stand.yHeadRot = angle
		val x = width - 70
		val y = canvasY() + 120
		graphics.drawString(font, "Preview", x - 22, canvasY() - 10, 0xFFD37A)
		val camera = Quaternionf().rotateX(Math.toRadians(20.0).toFloat())
		val pose = Quaternionf().rotateZ(Mth.PI)
		pose.mul(camera)
		InventoryScreen.renderEntityInInventory(graphics, x, y, 50, pose, camera, stand)
	}

	private fun createPreviewStand(): ArmorStand? {
		val level = Minecraft.getInstance().level ?: return null
		val stand = ArmorStand(level, 0.0, 0.0, 0.0)
		val baseKey = QuestTextureService.textureKey(questId, itemId)
		listOf(
			EquipmentSlot.HEAD to ModItems.DUMMY_HELMET,
			EquipmentSlot.CHEST to ModItems.DUMMY_CHESTPLATE,
			EquipmentSlot.LEGS to ModItems.DUMMY_LEGGINGS,
			EquipmentSlot.FEET to ModItems.DUMMY_BOOTS,
		).forEach { (slot, item) ->
			val stack = ItemStack(item)
			// All pieces point at the edited item's sheet so the whole dummy
			// reflects the canvas.
			stack.orCreateTag.putString(QuestItemService.TEXTURE_TAG, baseKey)
			stand.setItemSlot(slot, stack)
		}
		return stand
	}

	private fun pushPreview() {
		QuestTextureClientCache.preview(textureKey, pixels, cols, rows)
		if (sheet) {
			QuestTextureClientCache.preview("${QuestTextureService.textureKey(questId, itemId)}_sheet_feet", feetPixels(), cols, rows)
		}
	}

	private fun feetPixels(): IntArray {
		val copy = pixels.copyOf()
		fun clear(x0: Int, y0: Int, x1: Int, y1: Int) {
			for (y in y0 until y1.coerceAtMost(rows)) {
				for (x in x0 until x1.coerceAtMost(cols)) {
					copy[y * cols + x] = 0
				}
			}
		}
		if (cols == 64 && rows == 32) {
			clear(0, 20, 16, 26)
			clear(4, 16, 8, 20)
		}
		return copy
	}

	/** Swatch layout: transparent + fixed colors, then colors found in the texture. */
	private fun allSwatches(): List<Pair<Pair<Int, Int>, Int>> {
		val colors = listOf(0) + fixedPalette + texturePalette
		val perRow = 4
		return colors.mapIndexed { index, color ->
			val sx = paletteX() + (index % perRow) * (SWATCH + 3)
			val sy = canvasY() + (index / perRow) * (SWATCH + 3)
			(sx to sy) to color
		}
	}

	private fun loadPixels() {
		val bytes = QuestTextureClientCache.bytes(textureKey)
		val image = bytes?.let { runCatching { ImageIO.read(ByteArrayInputStream(it)) }.getOrNull() }
			?: if (sheet) ArmorSheetTemplate.templateImage() else null
		cols = (image?.width ?: 16).coerceIn(8, 64)
		rows = (image?.height ?: 16).coerceIn(8, 64)
		pixels = IntArray(cols * rows)
		if (image != null) {
			for (y in 0 until rows.coerceAtMost(image.height)) {
				for (x in 0 until cols.coerceAtMost(image.width)) {
					pixels[y * cols + x] = image.getRGB(x, y)
				}
			}
		}
		originalPixels = pixels.copyOf()

		texturePalette = pixels.asSequence()
			.filter { (it ushr 24) and 0xFF >= 128 }
			.groupingBy { it }
			.eachCount()
			.entries
			.sortedByDescending { it.value }
			.take(16)
			.map { it.key }
	}

	private fun save() {
		val image = BufferedImage(cols, rows, BufferedImage.TYPE_INT_ARGB)
		for (y in 0 until rows) {
			for (x in 0 until cols) {
				image.setRGB(x, y, pixels[y * cols + x])
			}
		}
		val output = ByteArrayOutputStream()
		ImageIO.write(image, "png", output)
		QuestEditorClientNetworking.uploadTexture(questId, itemId, output.toByteArray(), sheet)
		uploaded = true
		onClose()
	}

	private fun pickLabel(): Component = Component.literal(if (pickMode) "Pick: on" else "Pick: off")

	private fun cellSize(): Int {
		val maxWidth = (width - (if (sheet) 260 else 160)) / cols
		val maxHeight = (height - 130) / rows
		return minOf(maxWidth, maxHeight).coerceIn(4, 14)
	}

	private fun canvasX(): Int = 20

	private fun canvasY(): Int = 40

	private fun paletteX(): Int = canvasX() + cols * cellSize() + 16

	companion object {
		private const val SWATCH = 14
	}
}

package quest_framework.flood.texture

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

/**
 * Draws a neutral 64x32 humanoid armor layer sheet in code (helmet, body, arm,
 * and leg UV islands with per-face shading). Image models do not know
 * Minecraft's armor UV layout on their own, so this sheet is sent along as a
 * visual reference to repaint, and its alpha doubles as a mask that clips the
 * model's output back to the exact islands.
 */
object ArmorSheetTemplate {
	const val WIDTH = 64
	const val HEIGHT = 32

	private val image: BufferedImage by lazy {
		draw(includeHead = true, includeBody = true, includeArms = true, includeLegs = true)
	}
	private val leggingsImage: BufferedImage by lazy {
		draw(includeHead = false, includeBody = true, includeArms = false, includeLegs = true)
	}
	private val png: ByteArray by lazy {
		val output = ByteArrayOutputStream()
		ImageIO.write(image, "png", output)
		output.toByteArray()
	}
	private val referencePng: ByteArray by lazy { buildArmorReferencePng(image) }
	private val leggingsReferencePng: ByteArray by lazy { buildArmorReferencePng(leggingsImage) }

	fun templateImage(): BufferedImage = image

	fun templatePng(): ByteArray = png

	fun referencePng(): ByteArray = referencePng

	fun leggingsTemplateImage(): BufferedImage = leggingsImage

	fun leggingsReferencePng(): ByteArray = leggingsReferencePng

	// What actually gets sent to the image model: flattened and 16x
	// nearest-upscaled, because models redraw freely when the reference is too
	// small to read.
	fun buildReferencePng(sheet: BufferedImage, transparentColor: Int = 0xFFFFFFFF.toInt()): ByteArray {
		val upscaled = BufferedImage(sheet.width * 16, sheet.height * 16, BufferedImage.TYPE_INT_ARGB)
		for (y in 0 until upscaled.height) {
			for (x in 0 until upscaled.width) {
				val rgb = sheet.getRGB(x / 16, y / 16)
				upscaled.setRGB(x, y, if ((rgb ushr 24) and 0xFF < 128) transparentColor else rgb)
			}
		}
		val output = ByteArrayOutputStream()
		ImageIO.write(upscaled, "png", output)
		return output.toByteArray()
	}

	fun buildArmorReferencePng(sheet: BufferedImage): ByteArray =
		buildReferencePng(sheet, 0xFFFF00FF.toInt())

	private fun draw(
		includeHead: Boolean,
		includeBody: Boolean,
		includeArms: Boolean,
		includeLegs: Boolean,
	): BufferedImage {
		val sheet = BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB)

		// Cube unwraps: top, bottom on the upper row; right, front, left, back below.
		// Head 8x8x8 at (0,0); body 8x12x4 at (16,16); arm 4x12x4 at (40,16);
		// leg 4x12x4 at (0,16). The hat overlay region at (32,0) deliberately
		// stays empty like vanilla armor sheets: it renders as an inflated box
		// in front of the face, so any paint there looks glued to the player's face.
		if (includeHead) {
			drawBox(sheet, originX = 0, originY = 0, width = 8, height = 8, depth = 8)
		}
		if (includeBody) {
			drawBox(sheet, originX = 16, originY = 16, width = 8, height = 12, depth = 4)
		}
		if (includeArms) {
			drawBox(sheet, originX = 40, originY = 16, width = 4, height = 12, depth = 4)
		}
		if (includeLegs) {
			drawBox(sheet, originX = 0, originY = 16, width = 4, height = 12, depth = 4)
		}
		return sheet
	}

	private fun drawBox(sheet: BufferedImage, originX: Int, originY: Int, width: Int, height: Int, depth: Int) {
		val top = 0xFFB0B0B0.toInt()
		val bottom = 0xFF404040.toInt()
		val front = 0xFFE0E0E0.toInt()
		val back = 0xFF585858.toInt()
		val side = 0xFF888888.toInt()

		fillFace(sheet, originX + depth, originY, width, depth, top)
		fillFace(sheet, originX + depth + width, originY, width, depth, bottom)
		fillFace(sheet, originX, originY + depth, depth, height, side)
		fillFace(sheet, originX + depth, originY + depth, width, height, front)
		fillFace(sheet, originX + depth + width, originY + depth, depth, height, side)
		fillFace(sheet, originX + depth + width + depth, originY + depth, width, height, back)
	}

	private fun fillFace(sheet: BufferedImage, x0: Int, y0: Int, w: Int, h: Int, color: Int) {
		val border = 0xFF3E3E3E.toInt()
		for (y in y0 until y0 + h) {
			for (x in x0 until x0 + w) {
				val edge = x == x0 || y == y0 || x == x0 + w - 1 || y == y0 + h - 1
				sheet.setRGB(x, y, if (edge) border else color)
			}
		}
	}
}

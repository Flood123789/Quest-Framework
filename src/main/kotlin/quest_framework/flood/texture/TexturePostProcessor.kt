package quest_framework.flood.texture

import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

/**
 * Converts a large AI-generated icon into a crisp Minecraft-style texture:
 * flood-fills the background away from the edges, then area-averages the
 * remaining pixels down to the target resolution with a hard alpha cutoff.
 */
object TexturePostProcessor {
	private const val BACKGROUND_TOLERANCE = 90
	private const val CELL_COVERAGE_THRESHOLD = 0.35
	private const val ARMOR_BLANK_KEY = -65281

	fun process(imageBytes: ByteArray, resolution: Int, removeBackground: Boolean): ByteArray {
		val source = ImageIO.read(ByteArrayInputStream(imageBytes))
			?: throw IllegalStateException("Generated image could not be decoded")
		val image = toArgb(source)

		if (removeBackground && !hasTransparentBorder(image)) {
			floodKeyBackground(image)
		}

		val content = if (removeBackground) cropToContent(image) else image
		var result = downscale(content, resolution, resolution, removeBackground)
		if (removeBackground && isFullyTransparent(result)) {
			// Background keying ate the whole icon; fall back to an opaque tile
			// so the item never renders invisible.
			result = downscale(toArgb(source), resolution, resolution, keepAlpha = false)
		}

		return encode(result)
	}

	/**
	 * Converts a generated armor sheet to the template's exact dimensions and
	 * clips it to the template's UV islands: pixels the template leaves empty
	 * are forced transparent so stray paint never wraps onto the player model.
	 */
	fun processArmorSheet(
		imageBytes: ByteArray,
		template: BufferedImage,
		tintGrayLeftovers: Boolean = true,
		allowBlankTransparency: Boolean = false,
	): ByteArray {
		val source = ImageIO.read(ByteArrayInputStream(imageBytes))
			?: throw IllegalStateException("Generated armor sheet could not be decoded")
		val result = downscale(toArgb(source), template.width, template.height, keepAlpha = true)
		for (y in 0 until template.height) {
			for (x in 0 until template.width) {
				if (alpha(template.getRGB(x, y)) < 128) {
					result.setRGB(x, y, 0)
				} else if (allowBlankTransparency && isArmorBlankKey(result.getRGB(x, y))) {
					result.setRGB(x, y, 0)
				} else if (allowBlankTransparency && isWhiteBlank(result.getRGB(x, y)) && touchesTransparentTemplateEdge(template, x, y)) {
					result.setRGB(x, y, 0)
				}
			}
		}
		if (tintGrayLeftovers) {
			tintUnpaintedFaces(result)
		}
		return encode(result)
	}

	private fun touchesTransparentTemplateEdge(template: BufferedImage, x: Int, y: Int): Boolean {
		for (dy in -1..1) {
			for (dx in -1..1) {
				if (dx == 0 && dy == 0) {
					continue
				}
				val nx = x + dx
				val ny = y + dy
				if (nx !in 0 until template.width || ny !in 0 until template.height) {
					return true
				}
				if (alpha(template.getRGB(nx, ny)) < 128) {
					return true
				}
			}
		}
		return false
	}

	private fun isArmorBlankKey(rgb: Int): Boolean =
		alpha(rgb) < 128 || colorDistance(rgb, ARMOR_BLANK_KEY) <= 80

	private fun isWhiteBlank(rgb: Int): Boolean {
		if (alpha(rgb) < 128) {
			return true
		}
		val r = (rgb shr 16) and 0xFF
		val g = (rgb shr 8) and 0xFF
		val b = rgb and 0xFF
		return minOf(r, g, b) >= 248 && maxOf(r, g, b) - minOf(r, g, b) <= 4
	}

	// Image models sometimes leave a few template faces plain gray. When most
	// of the sheet was painted with a colored material, map the leftover gray
	// pixels onto the painted average color, keeping their shading, so no face
	// comes out untextured. A mostly-gray sheet is assumed intentional (iron).
	private fun tintUnpaintedFaces(sheet: BufferedImage) {
		var paintedR = 0L
		var paintedG = 0L
		var paintedB = 0L
		var painted = 0
		var opaque = 0
		for (y in 0 until sheet.height) {
			for (x in 0 until sheet.width) {
				val rgb = sheet.getRGB(x, y)
				if (alpha(rgb) < 128) {
					continue
				}
				opaque++
				if (!isTemplateGray(rgb)) {
					painted++
					paintedR += (rgb shr 16) and 0xFF
					paintedG += (rgb shr 8) and 0xFF
					paintedB += rgb and 0xFF
				}
			}
		}
		if (opaque == 0 || painted < opaque / 6) {
			return
		}

		val avgR = (paintedR / painted).toInt()
		val avgG = (paintedG / painted).toInt()
		val avgB = (paintedB / painted).toInt()
		val avgLuminance = ((avgR + avgG + avgB) / 3).coerceAtLeast(1)
		for (y in 0 until sheet.height) {
			for (x in 0 until sheet.width) {
				val rgb = sheet.getRGB(x, y)
				if (alpha(rgb) < 128 || !isTemplateGray(rgb)) {
					continue
				}
				val luminance = (((rgb shr 16) and 0xFF) + ((rgb shr 8) and 0xFF) + (rgb and 0xFF)) / 3
				val factor = (luminance.toDouble() / avgLuminance).coerceIn(0.2, 1.6)
				val r = (avgR * factor).toInt().coerceIn(0, 255)
				val g = (avgG * factor).toInt().coerceIn(0, 255)
				val b = (avgB * factor).toInt().coerceIn(0, 255)
				sheet.setRGB(x, y, (0xFF shl 24) or (r shl 16) or (g shl 8) or b)
			}
		}
	}

	private fun isTemplateGray(rgb: Int): Boolean {
		val r = (rgb shr 16) and 0xFF
		val g = (rgb shr 8) and 0xFF
		val b = rgb and 0xFF
		if (maxOf(r, g, b) - minOf(r, g, b) > 8) {
			return false
		}
		return r in 188..200 || r in 148..160 || r in 128..140 || r in 110..124 || r in 80..92
	}

	private fun encode(image: BufferedImage): ByteArray {
		val output = ByteArrayOutputStream()
		ImageIO.write(image, "png", output)
		return output.toByteArray()
	}

	private fun toArgb(source: BufferedImage): BufferedImage {
		val copy = BufferedImage(source.width, source.height, BufferedImage.TYPE_INT_ARGB)
		val graphics = copy.createGraphics()
		graphics.drawImage(source, 0, 0, null)
		graphics.dispose()
		return copy
	}

	private fun hasTransparentBorder(image: BufferedImage): Boolean {
		var transparent = 0
		var total = 0
		for (x in 0 until image.width) {
			for (y in intArrayOf(0, image.height - 1)) {
				total++
				if (alpha(image.getRGB(x, y)) < 128) {
					transparent++
				}
			}
		}
		for (y in 0 until image.height) {
			for (x in intArrayOf(0, image.width - 1)) {
				total++
				if (alpha(image.getRGB(x, y)) < 128) {
					transparent++
				}
			}
		}
		return transparent > total / 4
	}

	private fun floodKeyBackground(image: BufferedImage) {
		val width = image.width
		val height = image.height
		val background = averageBorderColor(image)
		val visited = BooleanArray(width * height)
		val queue = ArrayDeque<Int>()

		fun tryEnqueue(x: Int, y: Int) {
			if (x < 0 || y < 0 || x >= width || y >= height) {
				return
			}
			val index = y * width + x
			if (visited[index]) {
				return
			}
			visited[index] = true
			if (colorDistance(image.getRGB(x, y), background) <= BACKGROUND_TOLERANCE) {
				queue.add(index)
			}
		}

		for (x in 0 until width) {
			tryEnqueue(x, 0)
			tryEnqueue(x, height - 1)
		}
		for (y in 0 until height) {
			tryEnqueue(0, y)
			tryEnqueue(width - 1, y)
		}

		while (queue.isNotEmpty()) {
			val index = queue.removeFirst()
			val x = index % width
			val y = index / width
			image.setRGB(x, y, 0)
			tryEnqueue(x - 1, y)
			tryEnqueue(x + 1, y)
			tryEnqueue(x, y - 1)
			tryEnqueue(x, y + 1)
		}
	}

	// Crops to a padded square around the opaque pixels so the icon fills the
	// final texture the way vanilla item art does instead of floating in margin.
	private fun cropToContent(image: BufferedImage): BufferedImage {
		var minX = image.width
		var minY = image.height
		var maxX = -1
		var maxY = -1
		for (y in 0 until image.height) {
			for (x in 0 until image.width) {
				if (alpha(image.getRGB(x, y)) >= 128) {
					if (x < minX) minX = x
					if (x > maxX) maxX = x
					if (y < minY) minY = y
					if (y > maxY) maxY = y
				}
			}
		}
		if (maxX < 0 || (maxX - minX) < image.width / 8 || (maxY - minY) < image.height / 8) {
			return image
		}

		val pad = (maxOf(image.width, image.height) * 0.04).toInt().coerceAtLeast(2)
		val side = (maxOf(maxX - minX, maxY - minY) + 1 + pad * 2).coerceAtMost(minOf(image.width, image.height))
		val x0 = ((minX + maxX + 1) / 2 - side / 2).coerceIn(0, image.width - side)
		val y0 = ((minY + maxY + 1) / 2 - side / 2).coerceIn(0, image.height - side)
		return image.getSubimage(x0, y0, side, side)
	}

	private fun averageBorderColor(image: BufferedImage): Int {
		var r = 0L
		var g = 0L
		var b = 0L
		var count = 0L

		fun sample(x: Int, y: Int) {
			val rgb = image.getRGB(x, y)
			r += (rgb shr 16) and 0xFF
			g += (rgb shr 8) and 0xFF
			b += rgb and 0xFF
			count++
		}

		for (x in 0 until image.width) {
			sample(x, 0)
			sample(x, image.height - 1)
		}
		for (y in 0 until image.height) {
			sample(0, y)
			sample(image.width - 1, y)
		}

		return (((r / count).toInt() and 0xFF) shl 16) or
			(((g / count).toInt() and 0xFF) shl 8) or
			((b / count).toInt() and 0xFF)
	}

	private fun downscale(image: BufferedImage, outWidth: Int, outHeight: Int, keepAlpha: Boolean): BufferedImage {
		val result = BufferedImage(outWidth, outHeight, BufferedImage.TYPE_INT_ARGB)
		val cellWidth = image.width.toDouble() / outWidth
		val cellHeight = image.height.toDouble() / outHeight

		for (cellY in 0 until outHeight) {
			for (cellX in 0 until outWidth) {
				val startX = (cellX * cellWidth).toInt()
				val startY = (cellY * cellHeight).toInt()
				val endX = (((cellX + 1) * cellWidth).toInt()).coerceAtMost(image.width).coerceAtLeast(startX + 1)
				val endY = (((cellY + 1) * cellHeight).toInt()).coerceAtMost(image.height).coerceAtLeast(startY + 1)

				val centerX = (startX + endX) / 2
				val centerY = (startY + endY) / 2

				var opaque = 0
				var total = 0
				var bestRgb = 0
				var bestDistSq = Int.MAX_VALUE

				for (y in startY until endY) {
					for (x in startX until endX) {
						val rgb = image.getRGB(x, y)
						total++
						if (alpha(rgb) < 128) {
							continue
						}
						opaque++
						val dx = x - centerX
						val dy = y - centerY
						val distSq = dx * dx + dy * dy
						if (distSq < bestDistSq) {
							bestDistSq = distSq
							bestRgb = rgb
						}
					}
				}

				val visible = if (keepAlpha) opaque >= (total * CELL_COVERAGE_THRESHOLD).coerceAtLeast(1.0) else opaque > 0
				val pixel = if (!visible || opaque == 0) {
					0
				} else {
					(0xFF shl 24) or (bestRgb and 0xFFFFFF)
				}
				result.setRGB(cellX, cellY, pixel)
			}
		}

		return result
	}

	private fun isFullyTransparent(image: BufferedImage): Boolean {
		for (y in 0 until image.height) {
			for (x in 0 until image.width) {
				if (alpha(image.getRGB(x, y)) >= 128) {
					return false
				}
			}
		}
		return true
	}

	private fun colorDistance(rgb: Int, reference: Int): Int {
		val dr = ((rgb shr 16) and 0xFF) - ((reference shr 16) and 0xFF)
		val dg = ((rgb shr 8) and 0xFF) - ((reference shr 8) and 0xFF)
		val db = (rgb and 0xFF) - (reference and 0xFF)
		return kotlin.math.sqrt((dr * dr + dg * dg + db * db).toDouble()).toInt()
	}

	private fun alpha(rgb: Int): Int = (rgb ushr 24) and 0xFF
}

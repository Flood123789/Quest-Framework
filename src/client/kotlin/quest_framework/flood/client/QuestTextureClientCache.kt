package quest_framework.flood.client

import com.mojang.blaze3d.platform.NativeImage
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.resources.ResourceLocation
import quest_framework.flood.QuestFramework
import quest_framework.flood.texture.QuestTextureService
import java.io.ByteArrayInputStream

/**
 * Receives AI-generated texture PNGs from the server and registers them as
 * dynamic textures. Re-registering the same location replaces the pixels, so
 * a reroll updates every stack already in the world without a resource reload.
 */
object QuestTextureClientCache {
	data class AlphaMask(val width: Int, val height: Int, val opaque: BooleanArray) {
		fun isOpaque(x: Int, y: Int): Boolean =
			x in 0 until width && y in 0 until height && opaque[y * width + x]
	}

	private val locations = mutableMapOf<String, ResourceLocation>()
	private val rawBytes = mutableMapOf<String, ByteArray>()
	private val dimensions = mutableMapOf<String, Pair<Int, Int>>()
	private val alphaMasks = mutableMapOf<String, AlphaMask>()

	fun register() {
		ClientPlayNetworking.registerGlobalReceiver(QuestTextureService.TEXTURE_SYNC) { client, _, buf, _ ->
			val key = buf.readUtf(512)
			val bytes = buf.readByteArray()
			client.execute { accept(key, bytes) }
		}
		ClientPlayConnectionEvents.DISCONNECT.register { _, _ ->
			locations.clear()
			rawBytes.clear()
			dimensions.clear()
			alphaMasks.clear()
		}
	}

	fun location(key: String): ResourceLocation? = locations[key]

	fun size(key: String): Pair<Int, Int> = dimensions[key] ?: (16 to 16)

	fun alphaMask(key: String): AlphaMask? = alphaMasks[key]

	/** Raw PNG bytes of the synced texture, for the pixel editor. */
	fun bytes(key: String): ByteArray? = rawBytes[key]

	/**
	 * Live-updates the texture from editor pixels (ARGB, row-major) without
	 * touching the stored bytes, so the pixel editor can show its changes on
	 * held items and the armor stand preview in real time.
	 */
	fun preview(key: String, pixels: IntArray, width: Int, height: Int) {
		if (pixels.size < width * height) {
			return
		}
		val image = NativeImage(width, height, false)
		for (y in 0 until height) {
			for (x in 0 until width) {
				val argb = pixels[y * width + x]
				val abgr = (argb and 0xFF00FF00.toInt()) or
					((argb and 0xFF0000) ushr 16) or
					((argb and 0xFF) shl 16)
				image.setPixelRGBA(x, y, abgr)
			}
		}
		val location = locationFor(key)
		Minecraft.getInstance().textureManager.register(location, DynamicTexture(image))
		locations[key] = location
		dimensions[key] = width to height
		alphaMasks[key] = AlphaMask(width, height, BooleanArray(width * height) { index ->
			((pixels[index] ushr 24) and 0xFF) > 16
		})
	}

	/** Rolls a previewed texture back to the last server-synced pixels. */
	fun restore(key: String) {
		rawBytes[key]?.let { accept(key, it) }
	}

	private fun accept(key: String, bytes: ByteArray) {
		try {
			val image = NativeImage.read(ByteArrayInputStream(bytes))
			val location = locationFor(key)
			Minecraft.getInstance().textureManager.register(location, DynamicTexture(image))
			locations[key] = location
			rawBytes[key] = bytes
			dimensions[key] = image.width to image.height
			alphaMasks[key] = alphaMaskFrom(image)
		} catch (exception: Exception) {
			QuestFramework.LOGGER.warn("Failed to load synced quest texture $key", exception)
		}
	}

	private fun alphaMaskFrom(image: NativeImage): AlphaMask {
		val opaque = BooleanArray(image.width * image.height)
		for (y in 0 until image.height) {
			for (x in 0 until image.width) {
				opaque[y * image.width + x] = ((image.getPixelRGBA(x, y) ushr 24) and 0xFF) > 16
			}
		}
		return AlphaMask(image.width, image.height, opaque)
	}

	private fun locationFor(key: String): ResourceLocation {
		val safe = key.lowercase().replace(Regex("[^a-z0-9_.-]"), "_")
		return QuestFramework.id("dynamic/$safe")
	}
}

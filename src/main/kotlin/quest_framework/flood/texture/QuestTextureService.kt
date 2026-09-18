package quest_framework.flood.texture

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import quest_framework.flood.QuestFramework
import quest_framework.flood.config.ModConfig
import quest_framework.flood.item.QuestItemDefinition
import quest_framework.flood.llm.AiImageClient
import quest_framework.flood.quest.QuestDefinition
import quest_framework.flood.quest.QuestRegistry
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletionException
import java.util.concurrent.ConcurrentHashMap
import javax.imageio.ImageIO
import kotlin.io.path.extension
import kotlin.io.path.nameWithoutExtension
import kotlin.streams.asSequence

/** Searchable metadata for one archived texture version. */
class TextureLibraryEntry {
	var questId: String = ""
	var itemId: String = ""
	var version: Int = 0
	var subject: String = ""
	var block: Boolean = false
	var edited: Boolean = false
	var created: Long = 0
}

/**
 * Server-side store for AI-generated quest item textures.
 *
 * The active texture per item lives at textures/<quest>/<item>.png and is the
 * PNG pushed to clients under the key "questId/itemId". Every generation (and
 * hand edit) is also archived as textures/<quest>/versions/<item>_v<N>.png and
 * indexed in textures/texture-library.json, so rerolls never lose old art, old
 * versions can be re-applied, and new items with a similar subject can reuse
 * an existing texture instead of paying for a fresh generation.
 */
object QuestTextureService {
	val TEXTURE_SYNC: ResourceLocation = QuestFramework.id("texture_sync")

	private const val MAX_KEY_CHARS = 512
	private const val LIBRARY_FILE = "texture-library.json"
	private const val REUSE_MIN_SCORE = 0.65

	private val gson: Gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
	private val textures = ConcurrentHashMap<String, ByteArray>()
	private val pendingKeys = ConcurrentHashMap.newKeySet<String>()
	private var library = mutableListOf<TextureLibraryEntry>()
	private val armorDummies = setOf("dummy_helmet", "dummy_chestplate", "dummy_leggings", "dummy_boots")
	private val stopWords = setOf(
		"a", "an", "the", "of", "with", "and", "or", "for", "to", "in", "on", "at", "by",
		"item", "icon", "block", "texture", "quest", "made", "make", "makes", "from",
		"small", "little", "big", "old", "new", "edited", "style", "pixel", "art",
	)

	fun initialize() {
		textures.clear()
		val root = texturesDirectory()
		if (Files.exists(root)) {
			Files.list(root).use { questDirs ->
				questDirs.asSequence().filter { Files.isDirectory(it) }.forEach { questDir ->
					Files.list(questDir).use { files ->
						files.asSequence()
							.filter { Files.isRegularFile(it) && it.extension == "png" }
							.forEach { file ->
								val key = textureKey(questDir.fileName.toString(), file.nameWithoutExtension)
								runCatching {
									val bytes = Files.readAllBytes(file)
									val sanitized = sanitizeStoredArmorSheet(file.nameWithoutExtension, bytes)
									if (sanitized !== bytes && !sanitized.contentEquals(bytes)) {
										Files.write(file, sanitized)
									}
									textures[key] = sanitized
								}
									.onFailure { QuestFramework.LOGGER.warn("Failed to read quest texture $file", it) }
							}
					}
				}
			}
		}
		library = loadLibrary()
		if (textures.isNotEmpty()) {
			QuestFramework.LOGGER.info("Loaded ${textures.size} generated quest item texture(s), ${library.size} library entries.")
		}
	}

	fun register() {
		ServerPlayConnectionEvents.JOIN.register { handler, _, _ ->
			textures.forEach { (key, bytes) -> send(handler.player, key, bytes) }
		}
	}

	fun textureKey(questId: String, itemId: String): String = "${sanitize(questId)}/${sanitize(itemId)}"

	/**
	 * Kicks off async texture generation for one quest item. When [allowReuse]
	 * is set, a library texture with a similar subject is copied instead of
	 * calling the image model. The stored quest definition's version counters
	 * are updated on success and [onDone] receives a human-readable status
	 * either way (always on the server thread).
	 */
	fun generate(
		server: MinecraftServer,
		requester: ServerPlayer?,
		quest: QuestDefinition,
		item: QuestItemDefinition,
		allowReuse: Boolean = false,
		referenceImage: ByteArray? = null,
		iconReferenceImages: Map<String, ByteArray> = emptyMap(),
		onDone: ((String) -> Unit)? = null,
	) {
		// A reference that is a 64x32 layer sheet overrides the armor sheet
		// base; any other reference restyles the item icon in place.
		val reference = referenceImage
			?.let { bytes -> runCatching { ImageIO.read(ByteArrayInputStream(bytes)) }.getOrNull() }
			?.takeIf { it.width in 8..256 && it.height in 8..256 }
		val isArmor = item.baseDummyItem in armorDummies
		val sheetReference = reference
			?.takeIf { isArmor && it.width == ArmorSheetTemplate.WIDTH && it.height == ArmorSheetTemplate.HEIGHT }
		val iconReference = reference.takeIf { sheetReference == null }
		val iconReferences = iconReferenceImages.mapNotNull { (itemId, bytes) ->
			val image = runCatching { ImageIO.read(ByteArrayInputStream(bytes)) }.getOrNull()
				?.takeIf { it.width in 8..256 && it.height in 8..256 }
				?.takeUnless { it.width == ArmorSheetTemplate.WIDTH && it.height == ArmorSheetTemplate.HEIGHT }
			if (image == null) null else sanitize(itemId) to image
		}.toMap()

		if (item.textureSet.isNotBlank()) {
			generateSet(server, requester, quest, item.textureSet, sheetReference, iconReferences, onDone)
			return
		}
		generateSingle(
			server, requester, quest, item,
			subject = subjectFor(item),
			allowReuse = allowReuse && iconReference == null,
			withSheet = isArmor,
			iconReference = iconReferences[item.id] ?: iconReference,
			sheetReference = sheetReference,
			onDone = onDone,
		)
	}

	/**
	 * Generates matching textures for every dummy-based item sharing a
	 * textureSet: one icon per piece (with a shared style hint) plus a single
	 * worn armor sheet that all armor pieces of the set use, so a generated
	 * armor set looks like one set instead of four unrelated ones.
	 */
	fun generateSet(
		server: MinecraftServer,
		requester: ServerPlayer?,
		quest: QuestDefinition,
		setId: String,
		sheetReference: BufferedImage? = null,
		iconReferences: Map<String, BufferedImage> = emptyMap(),
		onDone: ((String) -> Unit)? = null,
	) {
		val members = quest.items.filter { it.textureSet == setId && it.baseItem.isBlank() }
		if (members.isEmpty()) {
			onDone?.invoke("Set '$setId' has no dummy-based items to texture.")
			return
		}
		val setSubject = members.firstOrNull { it.texturePrompt.isNotBlank() }?.texturePrompt
			?: setId.replace('_', ' ')

		members.forEach { member ->
			val pieceSubject = member.texturePrompt.takeIf { it.isNotBlank() && !it.equals(setSubject, ignoreCase = true) }
				?: "$setSubject ${pieceName(member.baseDummyItem)}"
			generateSingle(
				server, requester, quest, member,
				subject = "$pieceSubject, one piece of a matching '$setSubject' set with consistent material, colors, and style",
				allowReuse = false,
				withSheet = false,
				iconReference = iconReferences[member.id],
				onDone = onDone,
			)
		}

		val armorMembers = members.filter { it.baseDummyItem in armorDummies }
		if (armorMembers.isNotEmpty()) {
			generateArmorSheet(server, quest.id, armorMembers.map { it.id }, setSubject, sheetReference, onDone)
		}
	}

	private fun generateSingle(
		server: MinecraftServer,
		requester: ServerPlayer?,
		quest: QuestDefinition,
		item: QuestItemDefinition,
		subject: String,
		allowReuse: Boolean,
		withSheet: Boolean,
		iconReference: BufferedImage? = null,
		sheetReference: BufferedImage? = null,
		onDone: ((String) -> Unit)?,
	) {
		val key = textureKey(quest.id, item.id)
		if (!pendingKeys.add(key)) {
			onDone?.invoke("A texture for ${quest.id}/${item.id} is already being generated.")
			return
		}

		val isBlock = isBlockDummy(item.baseDummyItem)

		if (allowReuse) {
			val reused = findReusableTexture(quest.id, item.id, subject, isBlock)
			if (reused != null) {
				pendingKeys.remove(key)
				adoptTexture(server, quest.id, item.id, reused.second, subject, isBlock, edited = false)
				if (withSheet) {
					reuseOrGenerateArmorSheet(server, quest.id, item.id, subject, reused.first, onDone)
				}
				onDone?.invoke("Reused library texture '${reused.first.subject}' (${reused.first.questId}/${reused.first.itemId}) for ${item.id}.")
				return
			}
		}

		if (!AiImageClient.isConfigured()) {
			pendingKeys.remove(key)
			onDone?.invoke("Image generation is not configured. Set ai.imageGeneration in the config.")
			return
		}

		val resolution = ModConfig.current.ai.imageGeneration.textureResolution
		requester?.sendSystemMessage(Component.literal("Generating texture for ${quest.id}/${item.id}..."))

		val request = if (iconReference != null) {
			AiImageClient.generateImage(restylePrompt(subject), ArmorSheetTemplate.buildReferencePng(iconReference))
				.thenApply { bytes -> TexturePostProcessor.processArmorSheet(bytes, iconReference, tintGrayLeftovers = false) }
		} else {
			AiImageClient.generateImage(buildPrompt(subject, isBlock))
				.thenApply { bytes -> TexturePostProcessor.process(bytes, resolution, removeBackground = !isBlock) }
		}

		request.whenComplete { png, error ->
			server.execute {
				pendingKeys.remove(key)
				if (error != null) {
					val cause = (error as? CompletionException)?.cause ?: error
					QuestFramework.LOGGER.warn("Quest texture generation failed for $key", cause)
					onDone?.invoke("Texture generation failed for ${item.id}: ${cause.message ?: cause.javaClass.simpleName}")
					return@execute
				}
				val version = adoptTexture(server, quest.id, item.id, png, subject, isBlock, edited = false)
				onDone?.invoke("Generated texture v$version for ${quest.id}/${item.id}.")
				if (withSheet) {
					generateArmorSheet(server, quest.id, listOf(item.id), subject, sheetReference, onDone)
				}
			}
		}
	}

	// For restyling an existing texture pulled from vanilla or another mod:
	// same edit-in-place discipline as armor sheets, output clipped to the
	// reference's own alpha so the silhouette stays identical.
	private fun restylePrompt(subject: String): String =
		"Edit this image in place. It is a Minecraft texture. Repaint it as $subject in classic Minecraft " +
			"pixel art style: chunky pixels, flat shading, limited color palette. Keep the exact same layout, " +
			"silhouette, and proportions; the white background stays untouched; do not move, resize, add, or " +
			"remove any shapes. Never draw any text, letters, numbers, watermark, or border."

	private fun pieceName(baseDummyItem: String): String = when (baseDummyItem) {
		"dummy_helmet" -> "helmet"
		"dummy_chestplate" -> "chestplate"
		"dummy_leggings" -> "leggings"
		"dummy_boots" -> "boots"
		"dummy_weapon" -> "weapon"
		"dummy_tool" -> "tool"
		"dummy_key" -> "key"
		"dummy_block_item" -> "block"
		else -> "item"
	}

	/**
	 * Generates vanilla-style worn armor layers and applies them to every item
	 * in [itemIds]. Layer 1 is used for helmet/chest/boots, layer 2 is used for
	 * leggings, and the old "<item>_sheet" key is still written for backwards
	 * compatibility with already-generated armor.
	 */
	private fun generateArmorSheet(
		server: MinecraftServer,
		questId: String,
		itemIds: List<String>,
		subject: String,
		referenceOverride: BufferedImage? = null,
		onDone: ((String) -> Unit)?,
	) {
		val sheetKey = textureKey(questId, "${itemIds.first()}_sheet_layer_1")
		if (!pendingKeys.add(sheetKey)) {
			return
		}

		val (layer1Reference, layer1Mask) = referenceOverride
			?.let { ArmorSheetTemplate.buildArmorReferencePng(it) to it }
			?: armorReference(layer = 1)
		val (layer2Reference, layer2Mask) = armorReference(layer = 2)
		val layer1 = AiImageClient.generateImage(armorSheetPrompt(subject, layer = 1), layer1Reference)
			.thenApply { bytes -> TexturePostProcessor.processArmorSheet(bytes, layer1Mask, allowBlankTransparency = true) }
		val layer2 = AiImageClient.generateImage(armorSheetPrompt(subject, layer = 2), layer2Reference)
			.thenApply { bytes -> TexturePostProcessor.processArmorSheet(bytes, layer2Mask, allowBlankTransparency = true) }
		layer1.thenCombine(layer2) { layer1Png, layer2Png -> layer1Png to layer2Png }
			.whenComplete { sheets, error ->
				server.execute {
					pendingKeys.remove(sheetKey)
					if (error != null) {
						val cause = (error as? CompletionException)?.cause ?: error
						QuestFramework.LOGGER.warn("Armor sheet generation failed for $sheetKey", cause)
						onDone?.invoke("Worn armor layers failed for ${itemIds.joinToString()}: ${cause.message ?: cause.javaClass.simpleName}")
						return@execute
					}
					itemIds.forEach { itemId -> applySheetTextures(server, questId, itemId, sheets.first, sheets.second, allowBlankTransparency = true) }
					onDone?.invoke("Generated worn armor layers for $questId (${itemIds.joinToString()}).")
				}
			}
	}

	/**
	 * Admins can drop any 64x32 armor layer sheet at
	 * config/quest-framework/textures/armor_base.png (e.g. copied from a
	 * favorite resource pack) and the model will retexture that instead of the
	 * abstract code-drawn template — real armor shapes anchor the layout much
	 * better. Its alpha also becomes the clipping mask.
	 */
	private fun armorReference(layer: Int): Pair<ByteArray, BufferedImage> {
		val names = if (layer == 2) {
			listOf("armor_base_layer_2.png", "armor_base_leggings.png")
		} else {
			listOf("armor_base_layer_1.png", "armor_base.png")
		}
		names.forEach { name ->
			val custom = texturesDirectory().resolve(name)
			if (Files.exists(custom)) {
				val image = runCatching { ImageIO.read(custom.toFile()) }.getOrNull()
				if (image != null && image.width == ArmorSheetTemplate.WIDTH && image.height == ArmorSheetTemplate.HEIGHT) {
					return ArmorSheetTemplate.buildArmorReferencePng(image) to image
				}
				QuestFramework.LOGGER.warn("Ignoring $custom: it must be a ${ArmorSheetTemplate.WIDTH}x${ArmorSheetTemplate.HEIGHT} PNG")
			}
		}
		return if (layer == 2) {
			ArmorSheetTemplate.leggingsReferencePng() to ArmorSheetTemplate.leggingsTemplateImage()
		} else {
			ArmorSheetTemplate.referencePng() to ArmorSheetTemplate.templateImage()
		}
	}

	private fun reuseOrGenerateArmorSheet(
		server: MinecraftServer,
		questId: String,
		itemId: String,
		subject: String,
		source: TextureLibraryEntry,
		onDone: ((String) -> Unit)?,
	) {
		val sourceLayer1 = readActiveTexture(source.questId, "${source.itemId}_sheet_layer_1")
			?: readActiveTexture(source.questId, "${source.itemId}_sheet")
		val sourceLayer2 = readActiveTexture(source.questId, "${source.itemId}_sheet_layer_2")
			?: sourceLayer1
		if (sourceLayer1 != null && sourceLayer2 != null) {
			applySheetTextures(server, questId, itemId, sourceLayer1, sourceLayer2)
		} else {
			generateArmorSheet(server, questId, listOf(itemId), subject, onDone = onDone)
		}
	}

	/**
	 * Applies a worn sheet plus its derived boots variant. Boots sample the
	 * same leg UVs as leggings, so the variant clears the upper leg faces the
	 * way vanilla layer_1 art does — otherwise boots would cover the whole leg.
	 */
	private fun applySheetTextures(
		server: MinecraftServer,
		questId: String,
		itemId: String,
		layer1Png: ByteArray,
		layer2Png: ByteArray = layer1Png,
		allowBlankTransparency: Boolean = false,
	) {
		val layer1 = sanitizeStoredArmorSheet("${itemId}_sheet_layer_1", layer1Png, allowBlankTransparency)
		val layer2 = sanitizeStoredArmorSheet("${itemId}_sheet_layer_2", layer2Png, allowBlankTransparency)
		applyActiveTexture(server, questId, "${itemId}_sheet", layer1)
		applyActiveTexture(server, questId, "${itemId}_sheet_layer_1", layer1)
		applyActiveTexture(server, questId, "${itemId}_sheet_layer_2", layer2)
		applyActiveTexture(server, questId, "${itemId}_sheet_feet", bootsVariant(layer1))
	}

	private fun sanitizeStoredArmorSheet(name: String, png: ByteArray, allowBlankTransparency: Boolean = false): ByteArray {
		val isLayer1 = name.endsWith("_sheet") || name.endsWith("_sheet_layer_1")
		val isLayer2 = name.endsWith("_sheet_layer_2") || name.endsWith("_sheet_legs")
		val isFeet = name.endsWith("_sheet_feet")
		if (!isLayer1 && !isLayer2 && !isFeet) {
			return png
		}
		val mask = runCatching { armorReference(if (isLayer2) 2 else 1).second }.getOrNull() ?: return png
		val clipped = runCatching {
			TexturePostProcessor.processArmorSheet(png, mask, tintGrayLeftovers = false, allowBlankTransparency = allowBlankTransparency)
		}.getOrElse { return png }
		return if (isFeet) bootsVariant(clipped) else clipped
	}

	private fun bootsVariant(png: ByteArray): ByteArray {
		val image = runCatching { ImageIO.read(ByteArrayInputStream(png)) }.getOrNull() ?: return png
		val copy = reencodeToImage(image)
		// Leg faces run (0,20)-(16,32); keep the lower 6px as the boot and the
		// sole at (8,16)-(12,20), clear the thigh and the top face.
		clearRect(copy, 0, 20, 16, 26)
		clearRect(copy, 4, 16, 8, 20)
		val output = ByteArrayOutputStream()
		ImageIO.write(copy, "png", output)
		return output.toByteArray()
	}

	private fun clearRect(image: BufferedImage, x0: Int, y0: Int, x1: Int, y1: Int) {
		for (y in y0 until y1.coerceAtMost(image.height)) {
			for (x in x0 until x1.coerceAtMost(image.width)) {
				image.setRGB(x, y, 0)
			}
		}
	}

	private fun reencodeToImage(image: BufferedImage): BufferedImage {
		val copy = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_ARGB)
		val graphics = copy.createGraphics()
		graphics.drawImage(image, 0, 0, null)
		graphics.dispose()
		return copy
	}

	private fun armorSheetPrompt(subject: String, layer: Int): String {
		val visualLayout = if (layer == 2) {
			"REFERENCE IMAGE LAYOUT (layer_2.png - armor leggings layer):\n" +
				"- WAIST/BELT FRONT ARMOR PANEL (bright box at x=20..27, y=20..31): paint the front armor belt or leggings top here\n" +
				"- WAIST/BELT BACK AND SIDE ARMOR PANELS: paint matching armor material on x=16..19 and x=28..39\n" +
				"- LEG ARMOR PANELS: paint leggings armor material only inside x=0..15, y=16..31"
		} else {
			"REFERENCE IMAGE LAYOUT (layer_1.png - outer armor layer):\n" +
				"- TORSO CHEST FRONT ARMOR PANEL (bright rectangle at x=20..27, y=20..31): MUST contain only the front armor/clothing design, emblem, buttons, tie, or chestplate detail\n" +
				"- TORSO BACK AND SIDE ARMOR PANELS (darker rectangles at x=16..19 and x=28..39): paint matching back and side armor material\n" +
				"- HELMET FRONT ARMOR PANEL (bright rectangle at x=8..15, y=8..15): paint helmet, mask, visor, hood, or hat material only; never draw a face\n" +
				"- HELMET BACK/SIDES/TOP ARMOR PANELS (surrounding rectangles at x=0..31, y=0..15): paint matching helmet material\n" +
				"- ARM ARMOR PANELS (rectangles at x=40..55, y=16..31): paint sleeves, shoulder pads, or gauntlet material only; never draw hands\n" +
				"- BOOT ARMOR PANELS (rectangles at x=0..15, y=16..31): paint boots or greaves only"
		}
		return "You are repainting a Minecraft worn armor UV texture sheet (64x32 pixels) for armor themed as: '$subject'. This is NOT a player skin and NOT a picture of a person.\n\n" +
			"$visualLayout\n\n" +
			"CRITICAL INSTRUCTIONS:\n" +
			"1. Paint armor, costume fabric, metal, leather, trim, symbols, and panel details only. Do not paint any wearer.\n" +
			"2. Never draw skin, face, eyes, mouth, hair, ears, hands, fingers, arms as body parts, legs as body parts, or a full human/character silhouette.\n" +
			"3. Look at the reference image: keep every painted detail locked to the exact gray UV rectangles. Put the front chest design strictly inside [20..27, 20..31]; do not center it across x=28..35.\n" +
			"4. Fully repaint ALL gray rectangles shown in the reference image so every panel is textured as '$subject' armor. If the subject sounds like clothing, reinterpret it as clothing-styled armor panels with no person inside.\n" +
			"5. Keep all empty background, cutouts, gaps, and intentionally blank armor pixels bright magenta or transparent. The magenta is a transparency key, not paint. Never draw text, labels, borders, or watermarks."
	}

	/** Generates textures for every dummy-based item of a freshly drafted quest. */
	fun generateForDraftQuest(
		server: MinecraftServer,
		requester: ServerPlayer?,
		quest: QuestDefinition,
		onEachDone: ((String) -> Unit)? = null,
	): Int {
		val settings = ModConfig.current.ai.imageGeneration
		if (!settings.enabled || !settings.autoGenerateForDraftQuests) {
			return 0
		}
		val candidates = quest.items.filter { it.baseItem.isBlank() && it.textureVersion <= 0 }
		if (candidates.isEmpty()) {
			return 0
		}

		// Armor pieces the AI drafted without a set id get bundled into one
		// implicit set, so a drafted armor kit shares a single worn sheet
		// instead of generating near-identical sheets once per piece.
		val looseArmor = candidates.filter { it.textureSet.isBlank() && it.baseDummyItem in armorDummies }
		if (looseArmor.size > 1) {
			val taken = quest.items.flatMap { listOf(it.id, it.textureSet) }.filter { it.isNotBlank() }.toSet()
			var setId = "armor_set"
			var counter = 2
			while (setId in taken) {
				setId = "armor_set_${counter++}"
			}
			looseArmor.forEach { it.textureSet = setId }
			QuestRegistry.save(quest)
		}

		// One generation pass per set, then the loose singles.
		candidates.mapNotNull { it.textureSet.takeIf(String::isNotBlank) }.distinct().forEach { setId ->
			generateSet(server, requester, quest, setId, onDone = onEachDone)
		}
		candidates.filter { it.textureSet.isBlank() }.forEach { item ->
			generateSingle(
				server, requester, quest, item,
				subject = subjectFor(item),
				allowReuse = true,
				withSheet = item.baseDummyItem in armorDummies,
				onDone = onEachDone,
			)
		}
		return candidates.size
	}

	/**
	 * Steps the item's active texture backward/forward through its archived
	 * versions (wrapping) and broadcasts the selected one to all clients.
	 */
	fun cycleVersion(
		server: MinecraftServer,
		questId: String,
		itemId: String,
		direction: Int,
		onDone: (String) -> Unit,
	) {
		val stored = QuestRegistry.find(questId)
		val item = stored?.item(itemId)
		if (stored == null || item == null) {
			onDone("Cannot cycle texture: item $questId/$itemId is not saved yet.")
			return
		}
		val total = item.textureVersion
		if (total <= 0) {
			onDone("No generated textures for $questId/$itemId yet. Use Reroll first.")
			return
		}

		val current = item.activeTextureVersion.takeIf { it in 1..total } ?: total
		val step = if (direction >= 0) 1 else -1
		var target = current
		// Skip over versions whose archive file is missing (pre-archive textures).
		repeat(total) {
			target = ((target - 1 + step) + total) % total + 1
			val file = versionFile(questId, itemId, target)
			if (Files.exists(file)) {
				val bytes = runCatching { Files.readAllBytes(file) }.getOrNull()
				if (bytes != null) {
					applyActiveTexture(server, questId, itemId, bytes)
					item.activeTextureVersion = target
					QuestRegistry.save(stored)
					onDone("Showing texture v$target of $total for $questId/$itemId.")
					return
				}
			}
		}
		onDone("No archived texture versions found on disk for $questId/$itemId.")
	}

	/**
	 * Validates and applies a hand-edited texture uploaded from the pixel
	 * editor. Icon uploads are archived as a new version; sheet uploads
	 * replace the worn armor sheet and propagate to every set member.
	 */
	fun applyManualTexture(
		server: MinecraftServer,
		questId: String,
		itemId: String,
		png: ByteArray,
		sheet: Boolean,
		onDone: (String) -> Unit,
	) {
		val stored = QuestRegistry.find(questId)
		val item = stored?.item(itemId)
		if (stored == null || item == null) {
			onDone("Cannot save texture: item $questId/$itemId is not saved yet. Save the quest first.")
			return
		}

		val image = runCatching { ImageIO.read(ByteArrayInputStream(png)) }.getOrNull()
		if (image == null || image.width !in 8..64 || image.height !in 8..64) {
			onDone("Rejected uploaded texture: must be a PNG between 8x8 and 64x64.")
			return
		}
		// Re-encode so only clean pixel data ever reaches disk and other clients.
		val sanitized = reencode(image)

		if (sheet) {
			if (image.width != ArmorSheetTemplate.WIDTH || image.height != ArmorSheetTemplate.HEIGHT) {
				onDone("Rejected armor sheet: must be ${ArmorSheetTemplate.WIDTH}x${ArmorSheetTemplate.HEIGHT}.")
				return
			}
			val targets = if (item.textureSet.isNotBlank()) {
				stored.items.filter { it.textureSet == item.textureSet && it.baseDummyItem in armorDummies }.map { it.id }
			} else {
				listOf(item.id)
			}.ifEmpty { listOf(item.id) }
			targets.forEach { target -> applySheetTextures(server, questId, target, sanitized) }
			onDone("Saved edited armor sheet for $questId (${targets.joinToString()}).")
			return
		}

		val isBlock = isBlockDummy(item.baseDummyItem)
		val version = adoptTexture(server, questId, itemId, sanitized, subjectFor(item), isBlock, edited = true)
		onDone("Saved edited texture v$version for $questId/$itemId.")
	}

	/**
	 * Makes [png] the item's active texture: archives it as a new version,
	 * updates the stored definition, persists the library index, and pushes
	 * the bytes to every online player. Returns the new version number.
	 */
	private fun adoptTexture(
		server: MinecraftServer,
		questId: String,
		itemId: String,
		png: ByteArray,
		subject: String,
		isBlock: Boolean,
		edited: Boolean,
	): Int {
		val stored = QuestRegistry.find(questId)
		val storedItem = stored?.item(itemId)
		val version = (storedItem?.textureVersion ?: 0) + 1

		runCatching {
			val archive = versionFile(questId, itemId, version)
			Files.createDirectories(archive.parent)
			Files.write(archive, png)
		}.onFailure { QuestFramework.LOGGER.warn("Failed to archive quest texture $questId/$itemId v$version", it) }

		applyActiveTexture(server, questId, itemId, png)

		library.add(TextureLibraryEntry().apply {
			this.questId = sanitize(questId)
			this.itemId = sanitize(itemId)
			this.version = version
			this.subject = subject
			this.block = isBlock
			this.edited = edited
			this.created = System.currentTimeMillis()
		})
		saveLibrary()

		if (stored != null && storedItem != null) {
			storedItem.textureVersion = version
			storedItem.activeTextureVersion = version
			QuestRegistry.save(stored)
		}
		return version
	}

	private fun applyActiveTexture(server: MinecraftServer, questId: String, itemId: String, png: ByteArray) {
		val key = textureKey(questId, itemId)
		textures[key] = png
		runCatching {
			val file = activeFile(questId, itemId)
			Files.createDirectories(file.parent)
			Files.write(file, png)
		}.onFailure { QuestFramework.LOGGER.warn("Failed to persist quest texture $key", it) }
		server.playerList.players.forEach { player -> send(player, key, png) }
	}

	fun copyActiveTextures(
		server: MinecraftServer,
		sourceQuestId: String,
		sourceItemId: String,
		targetQuestId: String,
		targetItemId: String,
	): Int {
		var copiedVersion = 0
		val icon = readActiveTexture(sourceQuestId, sourceItemId)
		if (icon != null) {
			copiedVersion = 1
			runCatching {
				val archive = versionFile(targetQuestId, targetItemId, copiedVersion)
				Files.createDirectories(archive.parent)
				Files.write(archive, icon)
			}.onFailure { QuestFramework.LOGGER.warn("Failed to archive imported quest texture $targetQuestId/$targetItemId", it) }
			applyActiveTexture(server, targetQuestId, targetItemId, icon)
		}

		listOf("_sheet", "_sheet_layer_1", "_sheet_layer_2", "_sheet_feet").forEach { suffix ->
			readActiveTexture(sourceQuestId, sourceItemId + suffix)?.let { sheet ->
				applyActiveTexture(server, targetQuestId, targetItemId + suffix, sheet)
			}
		}

		if (copiedVersion > 0) {
			val stored = QuestRegistry.find(targetQuestId)
			val storedItem = stored?.item(targetItemId)
			if (stored != null && storedItem != null) {
				storedItem.textureVersion = copiedVersion
				storedItem.activeTextureVersion = copiedVersion
				QuestRegistry.save(stored)
				library.add(TextureLibraryEntry().apply {
					questId = sanitize(targetQuestId)
					itemId = sanitize(targetItemId)
					version = copiedVersion
					subject = subjectFor(storedItem)
					block = storedItem.baseDummyItem == "dummy_block_item"
					edited = false
					created = System.currentTimeMillis()
				})
				saveLibrary()
			}
		}
		return copiedVersion
	}

	private fun readActiveTexture(questId: String, itemId: String): ByteArray? =
		textures[textureKey(questId, itemId)]
			?: runCatching { Files.readAllBytes(activeFile(questId, itemId)) }.getOrNull()

	private fun findReusableTexture(
		questId: String,
		itemId: String,
		subject: String,
		isBlock: Boolean,
	): Pair<TextureLibraryEntry, ByteArray>? {
		val wanted = tokens(subject)
		if (wanted.isEmpty()) {
			return null
		}

		// Newest entries first so rerolled improvements win over early attempts.
		val ranked = library.asReversed()
			.filter { it.block == isBlock && !(it.questId == sanitize(questId) && it.itemId == sanitize(itemId)) }
			.mapNotNull { entry ->
				val have = tokens(entry.subject)
				if (have.isEmpty()) {
					return@mapNotNull null
				}
				val overlap = wanted.intersect(have).size.toDouble() / minOf(wanted.size, have.size)
				if (overlap >= REUSE_MIN_SCORE) entry to overlap else null
			}
			.sortedByDescending { it.second }

		for ((entry, _) in ranked) {
			val bytes = runCatching { Files.readAllBytes(versionFile(entry.questId, entry.itemId, entry.version)) }.getOrNull()
				?: runCatching { Files.readAllBytes(activeFile(entry.questId, entry.itemId)) }.getOrNull()
			if (bytes != null) {
				return entry to bytes
			}
		}
		return null
	}

	private fun tokens(text: String): Set<String> =
		text.lowercase()
			.split(Regex("[^a-z0-9]+"))
			.filter { it.length > 1 && it !in stopWords }
			.toSet()

	private fun subjectFor(item: QuestItemDefinition): String =
		item.texturePrompt.ifBlank {
			(item.displayName.ifBlank { item.id } + ". " + item.lore.joinToString(" ")).trim()
		}

	private fun buildPrompt(subject: String, isBlock: Boolean): String {
		// Random token nudges the model toward a different composition on reroll;
		// it is phrased as internal so the model does not paint the number.
		val seed = (10000..99999).random()
		val seedNote = "Uniqueness token to vary the design, internal only, never draw it: $seed."
		return if (isBlock) {
			"A single Minecraft block texture of $subject. Classic Minecraft pixel art style: " +
				"chunky pixels, flat shading, limited color palette, subtle noise like stone or planks. " +
				"The texture is seamless and fills the entire square canvas edge to edge. " +
				"Never draw any text, letters, numbers, watermark, border, or vignette. $seedNote"
		} else {
			"A single Minecraft 2D item sprite icon of $subject. Classic Minecraft pixel art style: " +
				"bold crisp dark outline, clean flat cel-shaded colors, high contrast graphic style, limited color palette. " +
				"The item is centered and fills most of the canvas, drawn on a plain solid bright magenta background. " +
				"Exactly one object, clean pixels without messy noise or blurring, no shadow on the background. " +
				"Never draw any text, letters, numbers, watermark, or border. $seedNote"
		}
	}

	private fun isBlockDummy(baseDummyItem: String): Boolean = baseDummyItem in setOf(
		"dummy_block_item", "dummy_torch", "dummy_stairs", "dummy_wall",
		"dummy_fence", "dummy_door", "dummy_slab", "dummy_carpet"
	)

	private fun reencode(image: BufferedImage): ByteArray {
		val copy = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_ARGB)
		val graphics = copy.createGraphics()
		graphics.drawImage(image, 0, 0, null)
		graphics.dispose()
		val output = ByteArrayOutputStream()
		ImageIO.write(copy, "png", output)
		return output.toByteArray()
	}

	private fun send(player: ServerPlayer, key: String, bytes: ByteArray) {
		val buf = PacketByteBufs.create()
		buf.writeUtf(key, MAX_KEY_CHARS)
		buf.writeByteArray(bytes)
		ServerPlayNetworking.send(player, TEXTURE_SYNC, buf)
	}

	private fun loadLibrary(): MutableList<TextureLibraryEntry> {
		val file = texturesDirectory().resolve(LIBRARY_FILE)
		if (Files.notExists(file)) {
			return mutableListOf()
		}
		return runCatching {
			Files.newBufferedReader(file, StandardCharsets.UTF_8).use { reader ->
				val type = object : TypeToken<MutableList<TextureLibraryEntry>>() {}.type
				gson.fromJson<MutableList<TextureLibraryEntry>>(reader, type) ?: mutableListOf()
			}
		}.onFailure { QuestFramework.LOGGER.warn("Failed to load texture library index", it) }
			.getOrDefault(mutableListOf())
	}

	private fun saveLibrary() {
		runCatching {
			val file = texturesDirectory().resolve(LIBRARY_FILE)
			Files.createDirectories(file.parent)
			Files.newBufferedWriter(file, StandardCharsets.UTF_8).use { writer ->
				gson.toJson(library, writer)
			}
		}.onFailure { QuestFramework.LOGGER.warn("Failed to save texture library index", it) }
	}

	private fun activeFile(questId: String, itemId: String): Path =
		texturesDirectory().resolve(sanitize(questId)).resolve("${sanitize(itemId)}.png")

	private fun versionFile(questId: String, itemId: String, version: Int): Path =
		texturesDirectory().resolve(sanitize(questId)).resolve("versions").resolve("${sanitize(itemId)}_v$version.png")

	private fun texturesDirectory(): Path =
		ModConfig.configDirectory.resolve(ModConfig.current.storage.texturesDirectory)

	private fun sanitize(id: String): String =
		id.trim().lowercase().replace(Regex("[^a-z0-9_.-]"), "_").ifBlank { "unnamed" }
}

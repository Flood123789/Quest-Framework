package quest_framework.flood.client

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs
import net.minecraft.client.Minecraft
import net.minecraft.resources.ResourceLocation
import quest_framework.flood.editor.QuestEditorNetworking
import quest_framework.flood.editor.QuestEditorDraftPreview
import quest_framework.flood.editor.QuestEditorSnapshot
import quest_framework.flood.item.QuestItemDefinition
import quest_framework.flood.quest.QuestDefinition
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO

/** Sends editor proposals and applies authoritative snapshots on the client. */
object QuestEditorClientNetworking {
	private const val MAX_PACKET_CHARS = 1_048_576

	val gson: Gson = GsonBuilder()
		.setPrettyPrinting()
		.disableHtmlEscaping()
		.create()

	fun register() {
		ClientPlayNetworking.registerGlobalReceiver(QuestEditorNetworking.EDITOR_SYNC) { client, _, buf, _ ->
			val json = buf.readUtf(MAX_PACKET_CHARS)
			val status = buf.readUtf(MAX_PACKET_CHARS)
			client.execute {
				val snapshot = gson.fromJson(json, QuestEditorSnapshot::class.java) ?: QuestEditorSnapshot()
				val current = client.screen
				if (current is QuestEditorScreen) {
					current.replaceSnapshot(snapshot, status)
				} else if (current !is TexturePixelEditorScreen && current !is QuestItemDetailScreen) {
					// Never steal the screen while the admin is in a sub-editor.
					client.setScreen(QuestEditorScreen(snapshot, status))
				}
			}
		}
		ClientPlayNetworking.registerGlobalReceiver(QuestEditorNetworking.EDITOR_DRAFT_PREVIEW) { client, _, buf, _ ->
			val json = buf.readUtf(MAX_PACKET_CHARS)
			val status = buf.readUtf(MAX_PACKET_CHARS)
			client.execute {
				val preview = gson.fromJson(json, QuestEditorDraftPreview::class.java) ?: QuestEditorDraftPreview()
				val current = client.screen
				if (current is QuestEditorScreen) {
					current.applyDraftPreview(preview, status)
				}
			}
		}
	}

	fun requestSync() {
		if (Minecraft.getInstance().connection == null) {
			return
		}
		ClientPlayNetworking.send(QuestEditorNetworking.EDITOR_REQUEST_SYNC, PacketByteBufs.empty())
	}

	fun save(kind: String, json: String) {
		if (Minecraft.getInstance().connection == null) {
			return
		}
		val buf = PacketByteBufs.create()
		buf.writeUtf(kind, MAX_PACKET_CHARS)
		buf.writeUtf(json, MAX_PACKET_CHARS)
		ClientPlayNetworking.send(QuestEditorNetworking.EDITOR_SAVE, buf)
	}

	fun rerollTexture(quest: QuestDefinition, item: QuestItemDefinition, prompt: String = item.texturePrompt) {
		if (Minecraft.getInstance().connection == null) {
			return
		}
		val explicitReference = readReferenceTexture(item.referenceTexture)
		val iconReferences = iconReferencesFor(quest, item, explicitReference)
		val buf = PacketByteBufs.create()
		buf.writeUtf(quest.id, MAX_PACKET_CHARS)
		buf.writeUtf(item.id, MAX_PACKET_CHARS)
		buf.writeUtf(prompt, MAX_PACKET_CHARS)
		buf.writeByteArray(explicitReference)
		buf.writeVarInt(iconReferences.size)
		iconReferences.forEach { (itemId, bytes) ->
			buf.writeUtf(itemId, MAX_PACKET_CHARS)
			buf.writeByteArray(bytes)
		}
		ClientPlayNetworking.send(QuestEditorNetworking.EDITOR_REROLL_TEXTURE, buf)
	}

	private fun iconReferencesFor(
		quest: QuestDefinition,
		item: QuestItemDefinition,
		explicitReference: ByteArray,
	): Map<String, ByteArray> {
		val members = if (item.textureSet.isBlank()) {
			listOf(item)
		} else {
			quest.items.filter { it.textureSet == item.textureSet && it.baseItem.isBlank() }
		}
		return members.mapNotNull { member ->
			val explicit = when {
				member === item && explicitReference.isNotEmpty() && !isArmorSheet(explicitReference) -> explicitReference
				member.referenceTexture.isNotBlank() -> readReferenceTexture(member.referenceTexture)
					.takeIf { it.isNotEmpty() && !isArmorSheet(it) }
				else -> null
			}
			val bytes = explicit
				?: readReferenceTexture(QuestTextureReferenceDefaults.forItem(member)).takeUnless(::isArmorSheet)
				?: ByteArray(0)
			if (bytes.isEmpty()) null else member.id to bytes
		}.toMap()
	}

	private fun isArmorSheet(bytes: ByteArray): Boolean {
		if (bytes.isEmpty()) {
			return false
		}
		return runCatching {
			ImageIO.read(ByteArrayInputStream(bytes))?.let { it.width == 64 && it.height == 32 } == true
		}.getOrDefault(false)
	}

	// The client reads reference textures because only it has the loaded
	// resource packs and mod assets; the server never ships textures.
	// Accepts "minecraft:textures/item/iron_sword.png" or the short
	// "somemod:item/ruby" form.
	private fun readReferenceTexture(path: String): ByteArray {
		val trimmed = path.trim().lowercase()
		if (trimmed.isBlank()) {
			return ByteArray(0)
		}
		val candidates = buildList {
			ResourceLocation.tryParse(trimmed)?.let(::add)
			if (!trimmed.substringAfter(':').startsWith("textures/")) {
				val namespace = trimmed.substringBefore(':', "minecraft")
				val file = trimmed.substringAfter(':').removeSuffix(".png")
				ResourceLocation.tryParse("$namespace:textures/$file.png")?.let(::add)
			}
		}
		for (location in candidates) {
			val bytes = runCatching {
				Minecraft.getInstance().resourceManager.getResource(location).map { resource ->
					resource.open().use { it.readBytes() }
				}.orElse(null)
			}.getOrNull()
			if (bytes != null && bytes.size in 1..60_000) {
				return bytes
			}
		}
		return ByteArray(0)
	}

	fun deleteQuest(questId: String) {
		if (Minecraft.getInstance().connection == null) {
			return
		}
		val buf = PacketByteBufs.create()
		buf.writeUtf(questId, MAX_PACKET_CHARS)
		ClientPlayNetworking.send(QuestEditorNetworking.EDITOR_DELETE_QUEST, buf)
	}

	fun importItem(targetQuestId: String, sourceQuestId: String, sourceItemId: String) {
		if (Minecraft.getInstance().connection == null) {
			return
		}
		val buf = PacketByteBufs.create()
		buf.writeUtf(targetQuestId, MAX_PACKET_CHARS)
		buf.writeUtf(sourceQuestId, MAX_PACKET_CHARS)
		buf.writeUtf(sourceItemId, MAX_PACKET_CHARS)
		ClientPlayNetworking.send(QuestEditorNetworking.EDITOR_IMPORT_ITEM, buf)
	}

	fun cycleTexture(questId: String, itemId: String, direction: Int) {
		if (Minecraft.getInstance().connection == null) {
			return
		}
		val buf = PacketByteBufs.create()
		buf.writeUtf(questId, MAX_PACKET_CHARS)
		buf.writeUtf(itemId, MAX_PACKET_CHARS)
		buf.writeVarInt(direction)
		ClientPlayNetworking.send(QuestEditorNetworking.EDITOR_CYCLE_TEXTURE, buf)
	}

	fun uploadTexture(questId: String, itemId: String, png: ByteArray, sheet: Boolean = false) {
		if (Minecraft.getInstance().connection == null) {
			return
		}
		val buf = PacketByteBufs.create()
		buf.writeUtf(questId, MAX_PACKET_CHARS)
		buf.writeUtf(itemId, MAX_PACKET_CHARS)
		buf.writeBoolean(sheet)
		buf.writeByteArray(png)
		ClientPlayNetworking.send(QuestEditorNetworking.EDITOR_UPLOAD_TEXTURE, buf)
	}

	fun generateQuest(json: String) {
		if (Minecraft.getInstance().connection == null) {
			return
		}
		val buf = PacketByteBufs.create()
		buf.writeUtf(json, MAX_PACKET_CHARS)
		ClientPlayNetworking.send(QuestEditorNetworking.EDITOR_GENERATE_QUEST, buf)
	}

	fun previewQuest(json: String) {
		if (Minecraft.getInstance().connection == null) {
			return
		}
		val buf = PacketByteBufs.create()
		buf.writeUtf(json, MAX_PACKET_CHARS)
		ClientPlayNetworking.send(QuestEditorNetworking.EDITOR_PREVIEW_QUEST, buf)
	}
}

package quest_framework.flood.llm

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import quest_framework.flood.config.ModConfig
import quest_framework.flood.config.Provider
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.Base64
import java.util.concurrent.CompletableFuture

/**
 * Generates raw PNG/JPEG bytes from a text prompt through either an
 * OpenRouter-style chat completion with image modalities (Gemini image models)
 * or an OpenAI-compatible /images/generations endpoint (gpt-image-1, dall-e).
 */
object AiImageClient {
	fun isConfigured(): Boolean {
		val ai = ModConfig.current.ai
		val settings = ai.imageGeneration
		if (!settings.enabled || settings.model.isBlank()) {
			return false
		}
		val provider = Provider.fromId(settings.selectedProvider(ai.provider))
		val baseUrl = resolveBaseUrl(provider)
		if (baseUrl.isBlank()) {
			return false
		}
		return provider != Provider.OPEN_ROUTER || resolveApiKey(provider).isNotBlank()
	}

	/**
	 * [referenceImage] is attached as an input image (image-to-image) so the
	 * model can repaint an exact layout, e.g. an armor sheet template. Only the
	 * chat endpoint supports it; the images endpoint fails fast if one is given.
	 */
	fun generateImage(prompt: String, referenceImage: ByteArray? = null): CompletableFuture<ByteArray> {
		val ai = ModConfig.current.ai
		val settings = ai.imageGeneration
		if (!settings.enabled) {
			return CompletableFuture.failedFuture(IllegalStateException("AI image generation is disabled in the config"))
		}

		val provider = Provider.fromId(settings.selectedProvider(ai.provider))
		val baseUrl = resolveBaseUrl(provider)
		if (baseUrl.isBlank()) {
			return CompletableFuture.failedFuture(IllegalStateException("No image generation base URL is configured"))
		}
		val apiKey = resolveApiKey(provider)
		if (provider == Provider.OPEN_ROUTER && apiKey.isBlank()) {
			return CompletableFuture.failedFuture(IllegalStateException("No OpenRouter API key is configured for image generation"))
		}

		return if (settings.endpoint == "images") {
			if (referenceImage != null) {
				CompletableFuture.failedFuture(
					IllegalStateException("Reference-image generation (armor sheets) needs endpoint \"chat_completions\", not \"images\""),
				)
			} else {
				requestImagesEndpoint(baseUrl, apiKey, settings.model, prompt, settings.size)
			}
		} else {
			requestChatEndpoint(baseUrl, apiKey, settings.model, prompt, referenceImage)
		}
	}

	private fun resolveBaseUrl(provider: Provider): String {
		val ai = ModConfig.current.ai
		val override = ai.imageGeneration.baseUrl
		if (override.isNotBlank()) {
			return override.trimEnd('/')
		}
		return when (provider) {
			Provider.OPEN_ROUTER -> ai.openRouter.baseUrl
			Provider.LOCAL -> ai.local.baseUrl
			Provider.DISABLED -> ""
		}.trimEnd('/')
	}

	private fun resolveApiKey(provider: Provider): String {
		val ai = ModConfig.current.ai
		val override = ai.imageGeneration.resolvedApiKey()
		if (override.isNotBlank()) {
			return override
		}
		return when (provider) {
			Provider.OPEN_ROUTER -> ai.openRouter.resolvedApiKey()
			Provider.LOCAL -> ai.local.resolvedApiKey()
			Provider.DISABLED -> ""
		}
	}

	private fun requestChatEndpoint(
		baseUrl: String,
		apiKey: String,
		model: String,
		prompt: String,
		referenceImage: ByteArray?,
	): CompletableFuture<ByteArray> {
		val body = JsonObject().apply {
			addProperty("model", model)
			add("modalities", JsonArray().apply {
				add("image")
				add("text")
			})
			add("messages", JsonArray().apply {
				add(JsonObject().apply {
					addProperty("role", "user")
					if (referenceImage == null) {
						addProperty("content", prompt)
					} else {
						add("content", JsonArray().apply {
							add(JsonObject().apply {
								addProperty("type", "text")
								addProperty("text", prompt)
							})
							add(JsonObject().apply {
								addProperty("type", "image_url")
								add("image_url", JsonObject().apply {
									addProperty("url", "data:image/png;base64," + Base64.getEncoder().encodeToString(referenceImage))
								})
							})
						})
					}
				})
			})
		}

		return send("$baseUrl/chat/completions", apiKey, body).thenApply(::parseChatImage)
	}

	private fun requestImagesEndpoint(
		baseUrl: String,
		apiKey: String,
		model: String,
		prompt: String,
		size: String,
	): CompletableFuture<ByteArray> {
		val body = JsonObject().apply {
			addProperty("model", model)
			addProperty("prompt", prompt)
			addProperty("n", 1)
			addProperty("size", size)
			// gpt-image-1 always returns base64 and rejects response_format;
			// dall-e models default to URLs unless asked for base64.
			if (model.contains("dall-e")) {
				addProperty("response_format", "b64_json")
			}
		}

		return send("$baseUrl/images/generations", apiKey, body).thenCompose(::parseImagesResponse)
	}

	private fun send(endpoint: String, apiKey: String, body: JsonObject): CompletableFuture<HttpResponse<String>> {
		val config = ModConfig.current
		val timeout = Duration.ofSeconds(config.ai.imageGeneration.requestTimeoutSeconds.coerceAtLeast(10).toLong())
		val requestBuilder = HttpRequest.newBuilder(URI.create(endpoint))
			.timeout(timeout)
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))

		if (apiKey.isNotBlank()) {
			requestBuilder.header("Authorization", "Bearer $apiKey")
		}
		if (Provider.fromId(config.ai.imageGeneration.selectedProvider(config.ai.provider)) == Provider.OPEN_ROUTER) {
			requestBuilder.header("X-OpenRouter-Title", config.ai.openRouter.appName)
			if (config.ai.openRouter.siteUrl.isNotBlank()) {
				requestBuilder.header("HTTP-Referer", config.ai.openRouter.siteUrl)
			}
		}

		return client(timeout).sendAsync(requestBuilder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
	}

	private fun client(timeout: Duration): HttpClient =
		HttpClient.newBuilder()
			.connectTimeout(timeout)
			.build()

	private fun parseChatImage(response: HttpResponse<String>): ByteArray {
		val root = parseBody(response)
		val message = root.getAsJsonArray("choices")
			?.firstOrNull()
			?.takeIf { it.isJsonObject }
			?.asJsonObject
			?.getAsJsonObject("message")
			?: throw IllegalStateException("Image response had no choices")

		val images = message.getAsJsonArray("images")
		val url = images
			?.firstOrNull()
			?.takeIf { it.isJsonObject }
			?.asJsonObject
			?.getAsJsonObject("image_url")
			?.get("url")
			?.takeIf { it.isJsonPrimitive }
			?.asString
			.orEmpty()

		if (url.isBlank()) {
			val text = message.get("content")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty().take(300)
			throw IllegalStateException(
				"Model returned no image. Make sure the configured model supports image output. Reply: ${text.ifBlank { "empty" }}",
			)
		}

		return decodeDataUri(url)
	}

	private fun parseImagesResponse(response: HttpResponse<String>): CompletableFuture<ByteArray> {
		val root = parseBody(response)
		val first = root.getAsJsonArray("data")
			?.firstOrNull()
			?.takeIf { it.isJsonObject }
			?.asJsonObject
			?: throw IllegalStateException("Image response had no data entries")

		first.get("b64_json")?.takeIf { it.isJsonPrimitive }?.asString?.let { encoded ->
			return CompletableFuture.completedFuture(Base64.getDecoder().decode(encoded))
		}

		val url = first.get("url")?.takeIf { it.isJsonPrimitive }?.asString
			?: throw IllegalStateException("Image response contained neither b64_json nor url")

		val timeout = Duration.ofSeconds(ModConfig.current.ai.imageGeneration.requestTimeoutSeconds.coerceAtLeast(10).toLong())
		val request = HttpRequest.newBuilder(URI.create(url)).timeout(timeout).GET().build()
		return client(timeout).sendAsync(request, HttpResponse.BodyHandlers.ofByteArray()).thenApply { download ->
			if (download.statusCode() !in 200..299) {
				throw IllegalStateException("Failed to download generated image: HTTP ${download.statusCode()}")
			}
			download.body()
		}
	}

	private fun parseBody(response: HttpResponse<String>): JsonObject {
		val root = try {
			JsonParser.parseString(response.body()).asJsonObject
		} catch (exception: Exception) {
			throw IllegalStateException("Image provider returned invalid JSON with HTTP ${response.statusCode()}", exception)
		}

		if (response.statusCode() !in 200..299) {
			val message = root.getAsJsonObject("error")
				?.get("message")
				?.takeIf { it.isJsonPrimitive }
				?.asString
				?: "HTTP ${response.statusCode()}"
			throw IllegalStateException("Image request failed: $message")
		}

		return root
	}

	private fun decodeDataUri(url: String): ByteArray {
		if (!url.startsWith("data:")) {
			throw IllegalStateException("Expected a data URI image but got: ${url.take(80)}")
		}
		val comma = url.indexOf(',')
		if (comma < 0) {
			throw IllegalStateException("Malformed data URI in image response")
		}
		return Base64.getDecoder().decode(url.substring(comma + 1))
	}
}

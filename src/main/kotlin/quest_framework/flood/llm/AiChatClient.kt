package quest_framework.flood.llm

import com.google.gson.JsonArray
import com.google.gson.JsonElement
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
import java.util.concurrent.CompletableFuture

/** Provider-neutral chat message sent to an OpenAI-compatible endpoint. */
data class AiMessage(
	val role: String,
	val content: String,
)

/** Normalized assistant text plus provider usage metadata. */
data class AiReply(
	val content: String,
	val model: String,
)

/** Asynchronous OpenAI-compatible chat client configured through [ModConfig]. */
object AiChatClient {
	fun complete(
		messages: List<AiMessage>,
		maxTokensOverride: Int? = null,
		modelOverride: String? = null,
		providerOverride: String? = null,
		temperatureOverride: Double? = null,
		responseFormat: JsonObject? = null,
		requireStructuredOutputs: Boolean = false,
	): CompletableFuture<AiReply> {
		val config = ModConfig.current
		var provider = Provider.fromId(providerOverride?.takeIf { it.isNotBlank() } ?: config.ai.provider)
		if (provider == Provider.DISABLED) {
			if (config.ai.openRouter.resolvedApiKey().isNotBlank()) {
				provider = Provider.OPEN_ROUTER
			} else if (config.ai.local.baseUrl.isNotBlank() && config.ai.local.baseUrl != "http://localhost:11434") {
				provider = Provider.LOCAL
			} else {
				return CompletableFuture.failedFuture(IllegalStateException("AI provider is disabled"))
			}
		}

		val baseUrl = when (provider) {
			Provider.OPEN_ROUTER -> config.ai.openRouter.baseUrl
			Provider.LOCAL -> config.ai.local.baseUrl
			Provider.DISABLED -> ""
		}.trimEnd('/')
		if (baseUrl.isBlank()) {
			return CompletableFuture.failedFuture(IllegalStateException("No AI base URL is configured"))
		}

		val apiKey = when (provider) {
			Provider.OPEN_ROUTER -> config.ai.openRouter.resolvedApiKey()
			Provider.LOCAL -> config.ai.local.resolvedApiKey()
			Provider.DISABLED -> ""
		}

		if (provider == Provider.OPEN_ROUTER && apiKey.isBlank()) {
			return CompletableFuture.failedFuture(IllegalStateException("No OpenRouter API key is configured"))
		}

		val endpoint = URI.create("$baseUrl/chat/completions")
		// Reasoning models (gpt-5 family) spend part of this budget on hidden
		// reasoning tokens before emitting visible content, so the ceiling must be
		// well above the size of the expected reply or the content comes back empty.
		val maxTokens = (maxTokensOverride ?: config.ai.maxResponseTokens).coerceIn(64, 32768)
		val model = modelOverride
			?.takeIf { it.isNotBlank() }
			?: when (provider) {
				Provider.OPEN_ROUTER -> config.ai.openRouter.model
				Provider.LOCAL -> config.ai.local.model
				Provider.DISABLED -> "disabled"
			}
		val temperature = (temperatureOverride ?: config.ai.temperature).coerceIn(0.0, 2.0)
		val body = JsonObject().apply {
			addProperty("model", model)
			addProperty("max_tokens", maxTokens)
			// require_parameters filters OpenRouter endpoints by every parameter in the
			// request; reasoning models such as openai/gpt-5 do not support temperature,
			// so sending it alongside require_parameters yields "No endpoints found".
			if (!(requireStructuredOutputs && provider == Provider.OPEN_ROUTER)) {
				addProperty("temperature", temperature)
			}
			if (responseFormat != null) {
				add("response_format", responseFormat)
			}
			if (requireStructuredOutputs && provider == Provider.OPEN_ROUTER) {
				add("provider", JsonObject().apply {
					addProperty("require_parameters", true)
				})
			}
			add("messages", JsonArray().apply {
				messages.forEach { message ->
					add(JsonObject().apply {
						addProperty("role", message.role)
						addProperty("content", message.content)
					})
				}
			})
		}

		val client = HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(config.ai.requestTimeoutSeconds.coerceAtLeast(1).toLong()))
			.build()

		val requestBuilder = HttpRequest.newBuilder(endpoint)
			.timeout(Duration.ofSeconds(config.ai.requestTimeoutSeconds.coerceAtLeast(1).toLong()))
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))

		if (apiKey.isNotBlank()) {
			requestBuilder.header("Authorization", "Bearer $apiKey")
		}

		if (provider == Provider.OPEN_ROUTER) {
			requestBuilder.header("X-OpenRouter-Title", config.ai.openRouter.appName)
			if (config.ai.openRouter.siteUrl.isNotBlank()) {
				requestBuilder.header("HTTP-Referer", config.ai.openRouter.siteUrl)
			}
		}

		return client.sendAsync(requestBuilder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
			.thenApply(::parseResponse)
	}

	private fun parseResponse(response: HttpResponse<String>): AiReply {
		val root = try {
			JsonParser.parseString(response.body()).asJsonObject
		} catch (exception: Exception) {
			throw IllegalStateException("AI provider returned invalid JSON with HTTP ${response.statusCode()}", exception)
		}

		if (response.statusCode() !in 200..299) {
			val error = root.getAsJsonObject("error")
			val message = error
				?.get("message")
				?.takeIf { it.isJsonPrimitive }
				?.asString
				?: "HTTP ${response.statusCode()}"
			// OpenRouter hides the upstream provider's error behind a generic
			// "Provider returned error" message; the detail lives in metadata.raw.
			val raw = error
				?.getAsJsonObject("metadata")
				?.get("raw")
				?.takeIf { it.isJsonPrimitive }
				?.asString
				?.take(500)
			val detail = if (raw.isNullOrBlank()) message else "$message ($raw)"
			throw IllegalStateException("AI request failed: $detail")
		}

		val choices = root.getAsJsonArray("choices")
		val firstChoice = choices?.firstOrNull()?.asJsonObject
		val message = firstChoice?.getAsJsonObject("message")
		val content = message?.get("content")?.let(::readContent)?.trim().orEmpty()
		if (content.isBlank()) {
			val finishReason = firstChoice?.get("finish_reason")
				?.takeIf { it.isJsonPrimitive }
				?.asString
				?: "unknown"
			throw IllegalStateException("AI provider returned an empty reply (finish_reason=$finishReason)")
		}

		return AiReply(
			content = content,
			model = root.get("model")?.asString ?: "unknown",
		)
	}

	private fun readContent(content: JsonElement): String {
		if (content.isJsonPrimitive) {
			return content.asString
		}

		if (!content.isJsonArray) {
			return ""
		}

		return content.asJsonArray
			.mapNotNull { part ->
				val json = part.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
				val type = json.get("type")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty().lowercase()
				if ("reason" in type || "thought" in type || "thinking" in type) {
					return@mapNotNull null
				}
				json.get("text")
					?.takeIf { it.isJsonPrimitive }
					?.asString
			}
			.joinToString("")
	}
}

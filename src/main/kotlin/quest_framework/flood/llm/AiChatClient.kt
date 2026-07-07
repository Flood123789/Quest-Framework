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

data class AiMessage(
	val role: String,
	val content: String,
)

data class AiReply(
	val content: String,
	val model: String,
)

object AiChatClient {
	fun complete(messages: List<AiMessage>): CompletableFuture<AiReply> {
		val config = ModConfig.current
		val provider = Provider.fromId(config.ai.provider)
		if (provider == Provider.DISABLED) {
			return CompletableFuture.failedFuture(IllegalStateException("AI provider is disabled"))
		}

		val baseUrl = config.ai.selectedBaseUrl().trimEnd('/')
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
		val body = JsonObject().apply {
			addProperty("model", config.ai.selectedModel())
			addProperty("max_tokens", config.ai.maxResponseTokens)
			addProperty("temperature", config.ai.temperature)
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
			val message = root.getAsJsonObject("error")
				?.get("message")
				?.takeIf { it.isJsonPrimitive }
				?.asString
				?: "HTTP ${response.statusCode()}"
			throw IllegalStateException("AI request failed: $message")
		}

		val choices = root.getAsJsonArray("choices")
		val message = choices?.firstOrNull()?.asJsonObject?.getAsJsonObject("message")
		val content = message?.get("content")?.let(::readContent)?.trim().orEmpty()
		if (content.isBlank()) {
			throw IllegalStateException("AI provider returned an empty reply")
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

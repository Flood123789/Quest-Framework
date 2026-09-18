package quest_framework.flood.config

/** Root object serialized to `quest-framework.json`. */
class QuestFrameworkConfig {
	var schemaVersion: Int = 1
	var ai: AiSettings = AiSettings()
	var authoring: AuthoringSettings = AuthoringSettings()
	var runtime: RuntimeSettings = RuntimeSettings()
	var storage: StorageSettings = StorageSettings()

	fun normalize(): QuestFrameworkConfig {
		if (schemaVersion < 1) {
			schemaVersion = 1
		}

		ai = ai.normalize()
		authoring = authoring.normalize()
		runtime = runtime.normalize()
		storage = storage.normalize()

		return this
	}
}

/** Shared AI provider settings plus specialized quest/image overrides. */
class AiSettings {
	var provider: String = Provider.DISABLED.id
	var requestTimeoutSeconds: Int = 45
	var maxResponseTokens: Int = 700
	var temperature: Double = 0.7
	var questGeneration: QuestGenerationAiSettings = QuestGenerationAiSettings()
	var imageGeneration: ImageGenerationAiSettings = ImageGenerationAiSettings()
	var openRouter: OpenRouterSettings = OpenRouterSettings()
	var local: LocalAiSettings = LocalAiSettings()

	fun normalize(): AiSettings {
		provider = Provider.fromId(provider).id
		requestTimeoutSeconds = requestTimeoutSeconds.coerceIn(5, 180)
		maxResponseTokens = maxResponseTokens.coerceIn(64, 4096)
		temperature = temperature.coerceIn(0.0, 2.0)
		questGeneration = questGeneration.normalize()
		imageGeneration = imageGeneration.normalize()
		openRouter = openRouter.normalize()
		local = local.normalize()
		return this
	}

	fun selectedModel(): String = when (Provider.fromId(provider)) {
		Provider.OPEN_ROUTER -> openRouter.model
		Provider.LOCAL -> local.model
		Provider.DISABLED -> "disabled"
	}

	fun selectedBaseUrl(): String = when (Provider.fromId(provider)) {
		Provider.OPEN_ROUTER -> openRouter.baseUrl
		Provider.LOCAL -> local.baseUrl
		Provider.DISABLED -> ""
	}
}

/** Optional provider/model overrides used only for structured quest drafting. */
class QuestGenerationAiSettings {
	var provider: String = Provider.OPEN_ROUTER.id
	var model: String = "openai/gpt-5"
	var maxResponseTokens: Int = 16384
	var temperature: Double = 0.35
	var useJsonSchema: Boolean = true
	var requireStructuredOutputs: Boolean = true
	var retryWithoutJsonSchema: Boolean = true

	fun normalize(): QuestGenerationAiSettings {
		provider = provider.trim().lowercase()
		if (provider.isNotBlank()) {
			provider = Provider.fromId(provider).id
		}
		model = if (provider.isBlank() && model.isBlank()) {
			""
		} else {
			model.ifBlank { "openai/gpt-5" }.trim()
		}
		maxResponseTokens = maxResponseTokens.coerceIn(1024, 32768)
		temperature = temperature.coerceIn(0.0, 2.0)
		return this
	}

	fun selectedProvider(defaultProvider: String): String =
		provider.ifBlank { Provider.fromId(defaultProvider).id }

	fun selectedModel(defaultModel: String): String =
		model.ifBlank { defaultModel }
}

/** Image-model selection and post-processing controls for generated textures. */
class ImageGenerationAiSettings {
	var enabled: Boolean = true
	var autoGenerateForDraftQuests: Boolean = true
	var provider: String = Provider.OPEN_ROUTER.id
	var model: String = "google/gemini-2.5-flash-image"
	// "chat_completions" sends an OpenRouter-style chat request with image modalities;
	// "images" posts to an OpenAI-compatible /images/generations endpoint (gpt-image-1).
	var endpoint: String = "chat_completions"
	var baseUrl: String = ""
	var apiKey: String = ""
	var apiKeyEnvVar: String = ""
	var size: String = "1024x1024"
	var textureResolution: Int = 16
	var requestTimeoutSeconds: Int = 120

	fun normalize(): ImageGenerationAiSettings {
		provider = provider.trim().lowercase()
		if (provider.isNotBlank()) {
			provider = Provider.fromId(provider).id
		}
		model = model.ifBlank { "google/gemini-2.5-flash-image" }.trim()
		endpoint = endpoint.trim().lowercase()
		if (endpoint != "images") {
			endpoint = "chat_completions"
		}
		baseUrl = baseUrl.trim().trimEnd('/')
		apiKey = apiKey.trim()
		apiKeyEnvVar = apiKeyEnvVar.trim()
		size = size.ifBlank { "1024x1024" }.trim()
		textureResolution = textureResolution.coerceIn(8, 64)
		requestTimeoutSeconds = requestTimeoutSeconds.coerceIn(10, 600)
		return this
	}

	fun selectedProvider(defaultProvider: String): String =
		provider.ifBlank { Provider.fromId(defaultProvider).id }

	fun resolvedApiKey(): String {
		if (apiKey.isNotBlank()) {
			return apiKey
		}

		if (apiKeyEnvVar.isBlank()) {
			return ""
		}

		return System.getenv(apiKeyEnvVar).orEmpty()
	}
}

/** OpenRouter credentials and the curated models exposed by authoring commands. */
class OpenRouterSettings {
	var baseUrl: String = "https://openrouter.ai/api/v1"
	var apiKey: String = ""
	var apiKeyEnvVar: String = "OPENROUTER_API_KEY"
	var model: String = "openrouter/free"
	var siteUrl: String = ""
	var appName: String = "Quest Framework"
	var preferJsonSchema: Boolean = true
	var enableResponseHealing: Boolean = true
	var paidQuestModels: MutableList<AiModelOption> = mutableListOf(
		AiModelOption(
			id = "openai/gpt-5",
			label = "OpenAI GPT-5",
			notes = "Paid OpenRouter model for quest generation and structured JSON output."
		)
	)
	var freeTextModels: MutableList<AiModelOption> = mutableListOf(
		AiModelOption(
			id = "openrouter/free",
			label = "OpenRouter Free Router",
			notes = "Routes to free models and can filter for request features such as structured outputs."
		),
		AiModelOption(
			id = "openai/gpt-oss-20b:free",
			label = "OpenAI gpt-oss 20B Free",
			notes = "Free text model advertising response_format and structured_outputs support."
		),
		AiModelOption(
			id = "qwen/qwen3-next-80b-a3b-instruct:free",
			label = "Qwen3 Next 80B A3B Instruct Free",
			notes = "Free instruct model advertising response_format and structured_outputs support."
		),
		AiModelOption(
			id = "google/gemma-4-26b-a4b-it:free",
			label = "Google Gemma 4 26B A4B IT Free",
			notes = "Free text model advertising response_format and structured_outputs support."
		),
		AiModelOption(
			id = "nvidia/nemotron-nano-9b-v2:free",
			label = "NVIDIA Nemotron Nano 9B V2 Free",
			notes = "Free text model advertising response_format and structured_outputs support."
		),
		AiModelOption(
			id = "nvidia/nemotron-3-super-120b-a12b:free",
			label = "NVIDIA Nemotron 3 Super Free",
			notes = "Free long-context text model advertising response_format and structured_outputs support."
		),
		AiModelOption(
			id = "liquid/lfm-2.5-1.2b-instruct:free",
			label = "LiquidAI LFM2.5 1.2B Instruct Free",
			notes = "Small free instruct model advertising structured_outputs support."
		)
	)

	fun normalize(): OpenRouterSettings {
		baseUrl = baseUrl.ifBlank { "https://openrouter.ai/api/v1" }.trimEnd('/')
		apiKey = apiKey.trim()
		apiKeyEnvVar = apiKeyEnvVar.ifBlank { "OPENROUTER_API_KEY" }.trim()
		model = model.ifBlank { "openrouter/free" }.trim()
		siteUrl = siteUrl.trim()
		appName = appName.ifBlank { "Quest Framework" }.trim()
		freeTextModels = freeTextModels
			.filter { it.id.isNotBlank() }
			.map { it.normalize() }
			.toMutableList()
		paidQuestModels = paidQuestModels
			.filter { it.id.isNotBlank() }
			.map { it.normalize() }
			.toMutableList()
		if (paidQuestModels.none { it.id == "openai/gpt-5" }) {
			paidQuestModels.add(
				AiModelOption(
					id = "openai/gpt-5",
					label = "OpenAI GPT-5",
					notes = "Paid OpenRouter model for quest generation and structured JSON output."
				)
			)
		}

		if (freeTextModels.none { it.id == model } && model.endsWith(":free")) {
			freeTextModels.add(
				AiModelOption(
					id = model,
					label = model,
					notes = "Custom free OpenRouter model selected by config."
				)
			)
		}

		return this
	}

	fun resolvedApiKey(): String {
		if (apiKey.isNotBlank()) {
			return apiKey
		}

		return System.getenv(apiKeyEnvVar).orEmpty()
	}

	fun hasApiKey(): Boolean = resolvedApiKey().isNotBlank()
}

/** A selectable model ID and its user-facing label. */
class AiModelOption(
	var id: String = "",
	var label: String = "",
	var notes: String = ""
) {
	fun normalize(): AiModelOption {
		id = id.trim()
		label = label.ifBlank { id }.trim()
		notes = notes.trim()
		return this
	}
}

/** Connection details for an OpenAI-compatible locally hosted endpoint. */
class LocalAiSettings {
	var baseUrl: String = "http://127.0.0.1:11434/v1"
	var apiKey: String = ""
	var apiKeyEnvVar: String = ""
	var model: String = "local-model"
	var compatibility: String = "openai_chat_completions"

	fun normalize(): LocalAiSettings {
		baseUrl = baseUrl.ifBlank { "http://127.0.0.1:11434/v1" }.trimEnd('/')
		apiKey = apiKey.trim()
		apiKeyEnvVar = apiKeyEnvVar.trim()
		model = model.ifBlank { "local-model" }.trim()
		compatibility = compatibility.ifBlank { "openai_chat_completions" }.trim()
		return this
	}

	fun resolvedApiKey(): String {
		if (apiKey.isNotBlank()) {
			return apiKey
		}

		if (apiKeyEnvVar.isBlank()) {
			return ""
		}

		return System.getenv(apiKeyEnvVar).orEmpty()
	}
}

/** Limits and defaults applied while authors create or validate content. */
class AuthoringSettings {
	var requireAdminApprovalForAiDrafts: Boolean = true
	var saveRejectedDrafts: Boolean = true
	var maxGeneratedBackgroundNpcs: Int = 12

	fun normalize(): AuthoringSettings {
		maxGeneratedBackgroundNpcs = maxGeneratedBackgroundNpcs.coerceIn(0, 128)
		return this
	}
}

/** Feature switches and proximity/time limits used while quests are running. */
class RuntimeSettings {
	var enableAiDialogue: Boolean = true
	var enableNpcMemory: Boolean = true
	var npcShortTermMemoryTurns: Int = 12
	var enableBackgroundNpcs: Boolean = true
	var perPlayerDialogueCooldownSeconds: Int = 3
	var npcConversationTimeoutSeconds: Int = 120
	var npcConversationRadiusBlocks: Double = 16.0
	var npcChatEscapePrefix: String = "!"
	var logAiRequests: Boolean = false

	fun normalize(): RuntimeSettings {
		npcShortTermMemoryTurns = npcShortTermMemoryTurns.coerceIn(0, 50)
		perPlayerDialogueCooldownSeconds = perPlayerDialogueCooldownSeconds.coerceIn(0, 60)
		npcConversationTimeoutSeconds = npcConversationTimeoutSeconds.coerceIn(10, 600)
		npcConversationRadiusBlocks = npcConversationRadiusBlocks.coerceIn(2.0, 64.0)
		npcChatEscapePrefix = npcChatEscapePrefix.ifBlank { "!" }.take(3)
		return this
	}
}

/** Configurable file and directory names below the mod's config root. */
class StorageSettings {
	var questsDirectory: String = "quests"
	var placesDirectory: String = "places"
	var archetypesDirectory: String = "archetypes"
	var generatedDirectory: String = "generated"
	var draftsDirectory: String = "drafts"
	var texturesDirectory: String = "textures"
	var usePerQuestFolders: Boolean = true
	var questDefinitionFileName: String = "quest.json"

	fun normalize(): StorageSettings {
		questsDirectory = safeDirectoryName(questsDirectory, "quests")
		placesDirectory = safeDirectoryName(placesDirectory, "places")
		archetypesDirectory = safeDirectoryName(archetypesDirectory, "archetypes")
		generatedDirectory = safeDirectoryName(generatedDirectory, "generated")
		draftsDirectory = safeDirectoryName(draftsDirectory, "drafts")
		texturesDirectory = safeDirectoryName(texturesDirectory, "textures")
		questDefinitionFileName = safeFileName(questDefinitionFileName, "quest.json")
		return this
	}

	private fun safeDirectoryName(value: String, fallback: String): String {
		val trimmed = value.trim().replace('\\', '/').trim('/')
		if (trimmed.isBlank() || trimmed.contains("..")) {
			return fallback
		}

		return trimmed
	}

	private fun safeFileName(value: String, fallback: String): String {
		val trimmed = value.trim()
		if (trimmed.isBlank() || trimmed.contains('/') || trimmed.contains('\\') || trimmed.contains("..")) {
			return fallback
		}

		return trimmed
	}
}

/** AI backends understood by the provider-neutral LLM clients. */
enum class Provider(val id: String) {
	DISABLED("disabled"),
	OPEN_ROUTER("openrouter"),
	LOCAL("local");

	companion object {
		fun fromId(id: String?): Provider {
			val normalized = id.orEmpty().trim().lowercase()
			return entries.firstOrNull { it.id == normalized } ?: DISABLED
		}
	}
}

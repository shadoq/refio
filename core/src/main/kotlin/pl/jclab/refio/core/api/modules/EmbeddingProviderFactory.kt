package pl.jclab.refio.core.api.modules

import io.ktor.client.HttpClient
import pl.jclab.refio.core.config.ConfigKeys
import pl.jclab.refio.core.errors.RefioError
import pl.jclab.refio.core.llm.adapters.InfergenicAdapter
import pl.jclab.refio.core.logging.dualLogger
import pl.jclab.refio.core.security.NetworkPolicy
import pl.jclab.refio.core.services.EmbeddingProvider
import pl.jclab.refio.core.services.OllamaEmbeddingProvider
import pl.jclab.refio.core.services.OpenAICompatibleEmbeddingProvider
import pl.jclab.refio.core.services.OpenAIEmbeddingProvider
import pl.jclab.refio.core.services.ConfigService

private val logger = dualLogger("EmbeddingProviderFactory")

/**
 * Resolves `"provider/model"` strings and produces the concrete [EmbeddingProvider].
 *
 * Kept as a small helper rather than inlined in CoreApiRouter so both RagModule
 * and direct callers share the same resolution rules.
 */
class EmbeddingProviderFactory(
    private val configService: ConfigService,
    /** Test seam: the HTTP client of the Infergenic provider. */
    private val httpClientOverride: HttpClient? = null,
) {

    private val networkPolicy = NetworkPolicy(configService)

    /**
     * Create a provider by the configured model string (supports "provider/model" or bare model).
     */
    fun create(model: String): EmbeddingProvider {
        val (providerId, _) = resolve(model)
        return forProvider(providerId)
    }

    /**
     * Parse "provider/model" or a bare model name.
     *
     * A bare name is accepted only when it names its provider unambiguously: a known Ollama
     * embedding model, or an OpenAI `text-embedding-*` model. Any other bare name is refused,
     * because guessing OpenAI for it would upload the indexed project to api.openai.com when the
     * user meant a local model.
     */
    fun resolve(model: String): Pair<String, String> {
        return if (model.contains("/")) {
            val parts = model.split("/", limit = 2)
            parts[0].lowercase() to parts[1]
        } else {
            val provider = when {
                model.startsWith("text-embedding") -> "openai"
                model in OLLAMA_DEFAULT_MODELS -> "ollama"
                else -> throw RefioError.ProviderNotConfigured(
                    model,
                    "a provider prefix in ${ConfigKeys.EMBEDDING_MODEL.key} - '$model' is not a known Ollama " +
                        "embedding model; write ollama/$model, openai/$model or $OPENAI_COMPATIBLE_ID/$model"
                )
            }
            provider to model
        }
    }

    fun forProvider(providerId: String): EmbeddingProvider {
        return when (providerId.lowercase()) {
            "ollama" -> {
                val ollamaEndpoint = configService.getTyped(ConfigKeys.PROVIDER_OLLAMA_ENDPOINT)
                OllamaEmbeddingProvider(ollamaEndpoint, networkPolicy)
            }
            "openai" -> OpenAIEmbeddingProvider(networkPolicy = networkPolicy)
            OPENAI_COMPATIBLE_ID -> openAICompatible()
            InfergenicAdapter.PROVIDER -> infergenic()
            // Never fall back to OpenAI here. A typo in `models.embedding_model` used to send the
            // indexed project content to api.openai.com with only a warning in the log.
            else -> throw RefioError.ProviderNotConfigured(
                providerId,
                "unknown embedding provider - use ollama, openai, ${InfergenicAdapter.PROVIDER} or $OPENAI_COMPATIBLE_ID"
            )
        }
    }

    private fun openAICompatible(): EmbeddingProvider {
        val baseUrl = configService.getTyped(ConfigKeys.PROVIDER_EMBEDDINGS_BASE_URL)
            ?: throw RefioError.ProviderNotConfigured(
                OPENAI_COMPATIBLE_ID,
                ConfigKeys.PROVIDER_EMBEDDINGS_BASE_URL.key
            )
        logger.info { "Using OpenAI-compatible embeddings at $baseUrl" }
        return OpenAICompatibleEmbeddingProvider(
            baseUrl = baseUrl,
            apiKey = configService.getTyped(ConfigKeys.PROVIDER_EMBEDDINGS_API_KEY),
            networkPolicy = networkPolicy,
        )
    }

    /**
     * The daemon's `/v1/embeddings`. Under no-egress only a daemon on this machine is allowed, as for
     * Infergenic conversation: one on another address runs on another machine.
     */
    private fun infergenic(): EmbeddingProvider {
        val daemon = InfergenicAdapter.endpoint(configService)
        logger.info { "Using Infergenic embeddings at $daemon" }
        return OpenAICompatibleEmbeddingProvider(
            baseUrl = InfergenicAdapter.compatibleBaseUrl(daemon),
            apiKey = configService.getTyped(ConfigKeys.PROVIDER_INFERGENIC_API_KEY),
            networkPolicy = networkPolicy,
            httpClientOverride = httpClientOverride,
            loopbackOnly = true,
            explainError = InfergenicAdapter::explainEmbeddingError,
        )
    }

    companion object {
        /** Provider id used in `models.embedding_model`, e.g. `openai_compatible/jina-embeddings-v5`. */
        const val OPENAI_COMPATIBLE_ID = "openai_compatible"

        private val OLLAMA_DEFAULT_MODELS = setOf(
            "nomic-embed-text",
            "mxbai-embed-large",
            "all-minilm",
            "all-MiniLM-L6-v2"
        )
    }
}

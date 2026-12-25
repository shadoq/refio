package pl.jclab.refio.core.llm.models

import pl.jclab.refio.core.llm.ModelCapability
import pl.jclab.refio.core.llm.ModelDefinition
import pl.jclab.refio.core.llm.ModelType

/**
 * Ollama Models Registry (local models)
 *
 * Updated: 2025-11-19
 * Source: https://ollama.com/library
 *
 * Note: These are common Ollama models. Users can pull custom models,
 * which will use the fallback configuration.
 */

internal val OLLAMA_MODELS = mapOf(
    // ═══════════════════════════════════════════════════════════════════
    // QWEN FAMILY
    // ═══════════════════════════════════════════════════════════════════

    // Qwen 3 - Latest generation with tool use
    "qwen3:0.6b" to ModelDefinition(
        id = "qwen3:0.6b",
        name = "Qwen 3 0.6B",
        provider = "ollama",
        description = "Ultra-lightweight model with tools and thinking",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 32_768,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwen3:1.7b" to ModelDefinition(
        id = "qwen3:1.7b",
        name = "Qwen 3 1.7B",
        provider = "ollama",
        description = "Compact model with tools and thinking",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 32_768,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwen3:4b" to ModelDefinition(
        id = "qwen3:4b",
        name = "Qwen 3 4B",
        provider = "ollama",
        description = "Balanced size with tools and thinking",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 32_768,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwen3:7b" to ModelDefinition(
        id = "qwen3:7b",
        name = "Qwen 3 7B",
        provider = "ollama",
        description = "Latest generation with tools, thinking, multi-capability",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 32_768,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwen3:8b" to ModelDefinition(
        id = "qwen3:8b",
        name = "Qwen 3 8B",
        provider = "ollama",
        description = "High-capability model with tools and thinking",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 32_768,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwen3:14b" to ModelDefinition(
        id = "qwen3:14b",
        name = "Qwen 3 14B",
        provider = "ollama",
        description = "Large model with enhanced reasoning",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 32_768,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwen3:30b" to ModelDefinition(
        id = "qwen3:30b",
        name = "Qwen 3 30B",
        provider = "ollama",
        description = "Very large model with superior reasoning",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 32_768,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwen3:32b" to ModelDefinition(
        id = "qwen3:32b",
        name = "Qwen 3 32B",
        provider = "ollama",
        description = "Flagship size with excellent performance",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 32_768,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwen3:235b" to ModelDefinition(
        id = "qwen3:235b",
        name = "Qwen 3 235B",
        provider = "ollama",
        description = "Massive model with state-of-the-art capabilities",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 32_768,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwen3-vl:2b" to ModelDefinition(
        id = "qwen3-vl:2b",
        name = "Qwen 3 VL 2B",
        provider = "ollama",
        description = "Compact vision-language model",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 32_768,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwen3-vl:4b" to ModelDefinition(
        id = "qwen3-vl:4b",
        name = "Qwen 3 VL 4B",
        provider = "ollama",
        description = "Balanced vision-language model",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 32_768,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwen3-vl:7b" to ModelDefinition(
        id = "qwen3-vl:7b",
        name = "Qwen 3 VL 7B",
        provider = "ollama",
        description = "Most powerful vision-language model in Qwen family",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 32_768,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwen3-vl:8b" to ModelDefinition(
        id = "qwen3-vl:8b",
        name = "Qwen 3 VL 8B",
        provider = "ollama",
        description = "High-performance vision-language model",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 32_768,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwen3-vl:30b" to ModelDefinition(
        id = "qwen3-vl:30b",
        name = "Qwen 3 VL 30B",
        provider = "ollama",
        description = "Large vision-language model with superior understanding",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 32_768,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwen3-vl:32b" to ModelDefinition(
        id = "qwen3-vl:32b",
        name = "Qwen 3 VL 32B",
        provider = "ollama",
        description = "Flagship vision model with excellent multimodal capabilities",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 32_768,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwen3-vl:235b" to ModelDefinition(
        id = "qwen3-vl:235b",
        name = "Qwen 3 VL 235B",
        provider = "ollama",
        description = "Massive vision-language model with state-of-the-art performance",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 32_768,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    //
    // Qwen 3.5 - Multimodal (vision+language), 256K context, tool use
    //
    "qwen3.5:0.8b" to ModelDefinition(
        id = "qwen3.5:0.8b",
        name = "Qwen 3.5 0.8B",
        provider = "ollama",
        description = "Ultra-lightweight multimodal model with 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwen3.5:2b" to ModelDefinition(
        id = "qwen3.5:2b",
        name = "Qwen 3.5 2B",
        provider = "ollama",
        description = "Compact multimodal model with 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwen3.5:4b" to ModelDefinition(
        id = "qwen3.5:4b",
        name = "Qwen 3.5 4B",
        provider = "ollama",
        description = "Balanced multimodal model with 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwen3.5:9b" to ModelDefinition(
        id = "qwen3.5:9b",
        name = "Qwen 3.5 9B",
        provider = "ollama",
        description = "High-capability multimodal model with 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwen3.5:27b" to ModelDefinition(
        id = "qwen3.5:27b",
        name = "Qwen 3.5 27B",
        provider = "ollama",
        description = "Large multimodal model with strong coding and reasoning",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwen3.5:35b" to ModelDefinition(
        id = "qwen3.5:35b",
        name = "Qwen 3.5 35B MoE (A3B)",
        provider = "ollama",
        description = "MoE multimodal model (35B total, 3B active) with 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwen3.5:122b" to ModelDefinition(
        id = "qwen3.5:122b",
        name = "Qwen 3.5 122B MoE (A10B)",
        provider = "ollama",
        description = "Large MoE multimodal model (122B total, 10B active) with 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    //
    // Qwen 3.6 - 35B MoE (3B active), 256K context, multimodal with tool use
    //
    "qwen3.6:latest" to ModelDefinition(
        id = "qwen3.6:latest",
        name = "Qwen 3.6 35B MoE (A3B)",
        provider = "ollama",
        description = "Latest Qwen 3.6 MoE (35B total, 3B active) multimodal model with 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwen3.6:35b-a3b" to ModelDefinition(
        id = "qwen3.6:35b-a3b",
        name = "Qwen 3.6 35B MoE (A3B)",
        provider = "ollama",
        description = "Qwen 3.6 MoE (35B total, 3B active) multimodal model with 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwen3.6:35b" to ModelDefinition(
        id = "qwen3.6:35b",
        name = "Qwen 3.6 35B MoE (A3B)",
        provider = "ollama",
        description = "Qwen 3.6 MoE (35B total, 3B active) multimodal model with 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),


    "qwen3.6:27b" to ModelDefinition(
        id = "qwen3.6:27b",
        name = "Qwen 3.6 27B",
        provider = "ollama",
        description = "Qwen 3.6 27B multimodal model with 256K context and native tool use",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    // Qwen 3.8 - 27B multimodal; thinking is on by default and tunable per request
    "qwen3.8:latest" to ModelDefinition(
        id = "qwen3.8:latest",
        name = "Qwen 3.8 27B",
        provider = "ollama",
        description = "Qwen 3.8 27B multimodal model with 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwen3.8:27b" to ModelDefinition(
        id = "qwen3.8:27b",
        name = "Qwen 3.8 27B",
        provider = "ollama",
        description = "Qwen 3.8 27B multimodal model with 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwen3.8:27b-mlx" to ModelDefinition(
        id = "qwen3.8:27b-mlx",
        name = "Qwen 3.8 27B (MLX)",
        provider = "ollama",
        description = "Qwen 3.8 27B multimodal model, MLX build for Apple silicon",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwen3-next:80b" to ModelDefinition(
        id = "qwen3-next:80b",
        name = "Qwen 3 Next 80B",
        provider = "ollama",
        description = "Qwen 3 Next 80B with native tool use and long context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "gpt-oss-safeguard:20b" to ModelDefinition(
        id = "gpt-oss-safeguard:20b",
        name = "GPT-OSS Safeguard 20B",
        provider = "ollama",
        description = "OpenAI gpt-oss-safeguard 20B with native tool use",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "gpt-oss-safeguard:120b" to ModelDefinition(
        id = "gpt-oss-safeguard:120b",
        name = "GPT-OSS Safeguard 120B",
        provider = "ollama",
        description = "OpenAI gpt-oss-safeguard 120B with native tool use",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "deepseek-v3.2:latest" to ModelDefinition(
        id = "deepseek-v3.2:latest",
        name = "DeepSeek V3.2",
        provider = "ollama",
        description = "DeepSeek V3.2 with native tool use and reasoning",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "kimi-k2-thinking:latest" to ModelDefinition(
        id = "kimi-k2-thinking:latest",
        name = "Kimi K2 Thinking",
        provider = "ollama",
        description = "Moonshot Kimi K2 Thinking with native tool use",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 200_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "minimax-m2:latest" to ModelDefinition(
        id = "minimax-m2:latest",
        name = "MiniMax M2",
        provider = "ollama",
        description = "MiniMax M2 with native tool use",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "nemotron-3-super:120b" to ModelDefinition(
        id = "nemotron-3-super:120b",
        name = "Nemotron 3 Super 120B",
        provider = "ollama",
        description = "NVIDIA Nemotron 3 Super 120B with native tool use",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "nemotron-3-nano:4b" to ModelDefinition(
        id = "nemotron-3-nano:4b",
        name = "Nemotron 3 Nano 4B",
        provider = "ollama",
        description = "NVIDIA Nemotron 3 Nano 4B with native tool use",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "nemotron-3-nano:30b" to ModelDefinition(
        id = "nemotron-3-nano:30b",
        name = "Nemotron 3 Nano 30B",
        provider = "ollama",
        description = "NVIDIA Nemotron 3 Nano 30B with native tool use",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    // Nemotron 3 Nano Omni — multimodal LLM that unifies video, audio, image,
    // and text understanding for Q&A, summarization, transcription, and
    // document-intelligence workflows. 33B params, 128K context.
    // Nemotron 3.5 Lightning - 30B MoE with 3B active parameters
    "nemotron-3.5-lightning:latest" to ModelDefinition(
        id = "nemotron-3.5-lightning:latest",
        name = "Nemotron 3.5 Lightning 30B",
        provider = "ollama",
        description = "NVIDIA Nemotron 3.5 Lightning MoE (30B total, 3B active) with 1M context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 1_000_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "nemotron-3.5-lightning:30b" to ModelDefinition(
        id = "nemotron-3.5-lightning:30b",
        name = "Nemotron 3.5 Lightning 30B",
        provider = "ollama",
        description = "NVIDIA Nemotron 3.5 Lightning MoE (30B total, 3B active) with 1M context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 1_000_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "nemotron-3.5-lightning:30b-mlx" to ModelDefinition(
        id = "nemotron-3.5-lightning:30b-mlx",
        name = "Nemotron 3.5 Lightning 30B (MLX)",
        provider = "ollama",
        description = "Nemotron 3.5 Lightning MoE, MLX build for Apple silicon with 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "nemotron3:33b" to ModelDefinition(
        id = "nemotron3:33b",
        name = "Nemotron 3 Nano Omni 33B",
        provider = "ollama",
        description = "NVIDIA Nemotron 3 Nano Omni 33B — multimodal (video/audio/image/text) with native tool use",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    // Muse Glimmer - 30B multimodal, tuned for tool use, long tasks and failure recovery
    "muse-glimmer:latest" to ModelDefinition(
        id = "muse-glimmer:latest",
        name = "Muse Glimmer 30B",
        provider = "ollama",
        description = "Muse Glimmer 30B multimodal model with 128K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "muse-glimmer:30b" to ModelDefinition(
        id = "muse-glimmer:30b",
        name = "Muse Glimmer 30B",
        provider = "ollama",
        description = "Muse Glimmer 30B multimodal model with 128K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "muse-glimmer:30b-mlx" to ModelDefinition(
        id = "muse-glimmer:30b-mlx",
        name = "Muse Glimmer 30B (MLX)",
        provider = "ollama",
        description = "Muse Glimmer 30B multimodal model, MLX build for Apple silicon",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwen3-coder:30b" to ModelDefinition(
        id = "qwen3-coder:30b",
        name = "Qwen 3 Coder 30B",
        provider = "ollama",
        description = "Performant long context model for agentic and coding tasks",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwen3-coder:480b" to ModelDefinition(
        id = "qwen3-coder:480b",
        name = "Qwen 3 Coder 480B",
        provider = "ollama",
        description = "Massive coding model with exceptional long context capabilities",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    // Qwen 3 Coder Next - 80B MoE (3B active), 256K context, agentic coding
    "qwen3-coder-next:latest" to ModelDefinition(
        id = "qwen3-coder-next:latest",
        name = "Qwen 3 Coder Next 80B MoE",
        provider = "ollama",
        description = "80B MoE (3B active) agentic coding model with 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    // Qwen 2.5 family
    "qwen2.5:7b" to ModelDefinition(
        id = "qwen2.5:7b",
        name = "Qwen 2.5 7B",
        provider = "ollama",
        description = "Multilingual support, 128K context, tool use",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwen2.5-coder:0.5b" to ModelDefinition(
        id = "qwen2.5-coder:0.5b",
        name = "Qwen 2.5 Coder 0.5B",
        provider = "ollama",
        description = "Code-specific with tool use, reasoning, and fixing",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 32_768,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwen2.5-coder:1.5b" to ModelDefinition(
        id = "qwen2.5-coder:1.5b",
        name = "Qwen 2.5 Coder 1.5B",
        provider = "ollama",
        description = "Code-specific with tool use, reasoning, and fixing",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 32_768,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwen2.5-coder:3b" to ModelDefinition(
        id = "qwen2.5-coder:3b",
        name = "Qwen 2.5 Coder 3B",
        provider = "ollama",
        description = "Code-specific with tool use, reasoning, and fixing",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 32_768,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwen2.5-coder:7b" to ModelDefinition(
        id = "qwen2.5-coder:7b",
        name = "Qwen 2.5 Coder 7B",
        provider = "ollama",
        description = "Code-specific with tool use, reasoning, and fixing",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwen2.5-coder:14b" to ModelDefinition(
        id = "qwen2.5-coder:14b",
        name = "Qwen 2.5 Coder 14B",
        provider = "ollama",
        description = "Code-specific with tool use, reasoning, and fixing",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwen2.5-coder:32b" to ModelDefinition(
        id = "qwen2.5-coder:32b",
        name = "Qwen 2.5 Coder 32B",
        provider = "ollama",
        description = "Code-specific with tool use, reasoning, and fixing",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    // ═══════════════════════════════════════════════════════════════════
    // DEEPSEEK FAMILY
    // ═══════════════════════════════════════════════════════════════════

    "deepseek-r1:1.5b" to ModelDefinition(
        id = "deepseek-r1:1.5b",
        name = "DeepSeek R1 1.5B",
        provider = "ollama",
        description = "Compact reasoning model with excellent efficiency",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.REASONING
        ),
        modelType = ModelType.TEXT,
        maxContext = 64_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "deepseek-r1:7b" to ModelDefinition(
        id = "deepseek-r1:7b",
        name = "DeepSeek R1 7B",
        provider = "ollama",
        description = "Open reasoning model approaching O3/Gemini 2.5 Pro performance",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.REASONING
        ),
        modelType = ModelType.TEXT,
        maxContext = 64_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "deepseek-r1:8b" to ModelDefinition(
        id = "deepseek-r1:8b",
        name = "DeepSeek R1 8B",
        provider = "ollama",
        description = "High-performance reasoning model",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.REASONING
        ),
        modelType = ModelType.TEXT,
        maxContext = 64_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "deepseek-r1:14b" to ModelDefinition(
        id = "deepseek-r1:14b",
        name = "DeepSeek R1 14B",
        provider = "ollama",
        description = "Large reasoning model with superior capabilities",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.REASONING
        ),
        modelType = ModelType.TEXT,
        maxContext = 64_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "deepseek-r1:32b" to ModelDefinition(
        id = "deepseek-r1:32b",
        name = "DeepSeek R1 32B",
        provider = "ollama",
        description = "Very large reasoning model with excellent performance",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.REASONING
        ),
        modelType = ModelType.TEXT,
        maxContext = 64_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "deepseek-r1:70b" to ModelDefinition(
        id = "deepseek-r1:70b",
        name = "DeepSeek R1 70B",
        provider = "ollama",
        description = "Flagship reasoning model with state-of-the-art capabilities",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.REASONING
        ),
        modelType = ModelType.TEXT,
        maxContext = 64_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "deepseek-r1:671b" to ModelDefinition(
        id = "deepseek-r1:671b",
        name = "DeepSeek R1 671B",
        provider = "ollama",
        description = "Massive MoE reasoning model rivaling closed-source models",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.REASONING
        ),
        modelType = ModelType.TEXT,
        maxContext = 64_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "deepseek-v3.1:671b" to ModelDefinition(
        id = "deepseek-v3.1:671b",
        name = "DeepSeek V3.1 Terminus 671B",
        provider = "ollama",
        description = "Hybrid thinking/non-thinking MoE model, 37B activated per token",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.REASONING,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "deepseek:7b" to ModelDefinition(
        id = "deepseek:7b",
        name = "DeepSeek 7B",
        provider = "ollama",
        description = "General tasks model",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION
        ),
        modelType = ModelType.TEXT,
        maxContext = 16_384,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        active = true
    ),

    // ═══════════════════════════════════════════════════════════════════
    // MISTRAL FAMILY
    // ═══════════════════════════════════════════════════════════════════

    "devstral-2:123b" to ModelDefinition(
        id = "devstral-2:123b",
        name = "Devstral 2 123B",
        provider = "ollama",
        description = "Excels at codebase exploration, multi-file editing, software agents",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "devstral-small-2:24b" to ModelDefinition(
        id = "devstral-small-2:24b",
        name = "Devstral Small 2 24B",
        provider = "ollama",
        description = "Smaller version with vision, tools for software engineering agents",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "devstral:24b" to ModelDefinition(
        id = "devstral:24b",
        name = "Devstral 24B",
        provider = "ollama",
        description = "Best open source model for coding agents with tool use",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "ministral-3:3b" to ModelDefinition(
        id = "ministral-3:3b",
        name = "Ministral 3 3B",
        provider = "ollama",
        description = "Ultra-compact edge model with vision and tools",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "ministral-3:8b" to ModelDefinition(
        id = "ministral-3:8b",
        name = "Ministral 3 8B",
        provider = "ollama",
        description = "Edge deployment, vision + tools, runs on laptops/tablets/phones",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "ministral-3:14b" to ModelDefinition(
        id = "ministral-3:14b",
        name = "Ministral 3 14B",
        provider = "ollama",
        description = "Larger edge model with enhanced vision and reasoning",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "mistral-small3.2:24b" to ModelDefinition(
        id = "mistral-small3.2:24b",
        name = "Mistral Small 3.2 24B",
        provider = "ollama",
        description = "Enhanced vision understanding and long context up to 128k",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    // Mistral Medium 3.5 — Mistral AI's first flagship model merging
    // instruction-following, reasoning, and coding in a single 128B-weight set.
    // Vision-capable, 256K context.
    "mistral-medium-3.5:latest" to ModelDefinition(
        id = "mistral-medium-3.5:latest",
        name = "Mistral Medium 3.5",
        provider = "ollama",
        description = "Mistral AI flagship 128B — instruction-following, reasoning, coding, vision, 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 262_144,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "mistral-medium-3.5:128b" to ModelDefinition(
        id = "mistral-medium-3.5:128b",
        name = "Mistral Medium 3.5 128B",
        provider = "ollama",
        description = "Mistral AI flagship 128B — instruction-following, reasoning, coding, vision, 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 262_144,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "mistral:7b" to ModelDefinition(
        id = "mistral:7b",
        name = "Mistral 7B",
        provider = "ollama",
        description = "General purpose with tool use",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 32_768,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "devstral:latest" to ModelDefinition(
        id = "devstral:latest",
        name = "Devstral",
        provider = "ollama",
        description = "Specialized coding model with tool use",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 32_768,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    // ═══════════════════════════════════════════════════════════════════
    // IBM GRANITE FAMILY
    // ═══════════════════════════════════════════════════════════════════
    // Enterprise-ready open foundation models (Apache 2.0). Multilingual,
    // coding, RAG, tool use, structured JSON output. Text-only, 128K context.

    "granite4.1:3b" to ModelDefinition(
        id = "granite4.1:3b",
        name = "IBM Granite 4.1 3B",
        provider = "ollama",
        description = "IBM Granite 4.1 3B — enterprise foundation model with tool use and structured JSON output",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "granite4.1:8b" to ModelDefinition(
        id = "granite4.1:8b",
        name = "IBM Granite 4.1 8B",
        provider = "ollama",
        description = "IBM Granite 4.1 8B — enterprise foundation model with tool use and structured JSON output",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "granite4.1:30b" to ModelDefinition(
        id = "granite4.1:30b",
        name = "IBM Granite 4.1 30B",
        provider = "ollama",
        description = "IBM Granite 4.1 30B — enterprise foundation model with tool use and structured JSON output",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    // ═══════════════════════════════════════════════════════════════════
    // LLAMA FAMILY
    // ═══════════════════════════════════════════════════════════════════

    "llama4:16x17b" to ModelDefinition(
        id = "llama4:16x17b",
        name = "Llama 4 16x17B",
        provider = "ollama",
        description = "Meta's latest multimodal MoE model with vision and tools",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "llama4:128x17b" to ModelDefinition(
        id = "llama4:128x17b",
        name = "Llama 4 128x17B",
        provider = "ollama",
        description = "Massive MoE variant with exceptional capabilities",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "llama3.1:8b" to ModelDefinition(
        id = "llama3.1:8b",
        name = "Llama 3.1 8B",
        provider = "ollama",
        description = "State-of-the-art Meta model with tool use",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "llama3.1:70b" to ModelDefinition(
        id = "llama3.1:70b",
        name = "Llama 3.1 70B",
        provider = "ollama",
        description = "Large variant with excellent performance",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "llama3.1:405b" to ModelDefinition(
        id = "llama3.1:405b",
        name = "Llama 3.1 405B",
        provider = "ollama",
        description = "Flagship model with state-of-the-art capabilities",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "llama3.2:1b" to ModelDefinition(
        id = "llama3.2:1b",
        name = "Llama 3.2 1B",
        provider = "ollama",
        description = "Ultra-compact model with tool use",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "llama3.2:3b" to ModelDefinition(
        id = "llama3.2:3b",
        name = "Llama 3.2 3B",
        provider = "ollama",
        description = "Small model with tool use, efficient for edge devices",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "llama3.2-vision:11b" to ModelDefinition(
        id = "llama3.2-vision:11b",
        name = "Llama 3.2 Vision 11B",
        provider = "ollama",
        description = "Image reasoning generative model",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "llama3.2-vision:90b" to ModelDefinition(
        id = "llama3.2-vision:90b",
        name = "Llama 3.2 Vision 90B",
        provider = "ollama",
        description = "Large vision model with superior image understanding",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "llama3:8b" to ModelDefinition(
        id = "llama3:8b",
        name = "Llama 3 8B",
        provider = "ollama",
        description = "Most capable openly available LLM (original)",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION
        ),
        modelType = ModelType.TEXT,
        maxContext = 8_192,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        active = true
    ),

    "llama3:70b" to ModelDefinition(
        id = "llama3:70b",
        name = "Llama 3 70B",
        provider = "ollama",
        description = "Large Llama 3 model with excellent performance",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION
        ),
        modelType = ModelType.TEXT,
        maxContext = 8_192,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        active = true
    ),

    // ═══════════════════════════════════════════════════════════════════
    // GEMMA FAMILY
    // ═══════════════════════════════════════════════════════════════════

    "gemma3:270m" to ModelDefinition(
        id = "gemma3:270m",
        name = "Gemma 3 270M",
        provider = "ollama",
        description = "Ultra-compact model for edge devices with vision",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "gemma3:1b" to ModelDefinition(
        id = "gemma3:1b",
        name = "Gemma 3 1B",
        provider = "ollama",
        description = "Compact model with vision for efficient deployment",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "gemma3:4b" to ModelDefinition(
        id = "gemma3:4b",
        name = "Gemma 3 4B",
        provider = "ollama",
        description = "Balanced model with vision capabilities",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "gemma3:12b" to ModelDefinition(
        id = "gemma3:12b",
        name = "Gemma 3 12B",
        provider = "ollama",
        description = "Most capable model that runs on single GPU, with vision",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "gemma3:27b" to ModelDefinition(
        id = "gemma3:27b",
        name = "Gemma 3 27B",
        provider = "ollama",
        description = "Large Gemma model with excellent vision understanding",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    // Gemma 4 - Latest generation with vision, audio, and function calling
    "gemma4:e2b" to ModelDefinition(
        id = "gemma4:e2b",
        name = "Gemma 4 E2B",
        provider = "ollama",
        description = "Edge model, 2.3B effective (5.1B with embeddings), multimodal with function calling",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.AUDIO,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "gemma4:e4b" to ModelDefinition(
        id = "gemma4:e4b",
        name = "Gemma 4 E4B",
        provider = "ollama",
        description = "Edge model, 4.5B effective (8B with embeddings), multimodal with function calling",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.AUDIO,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "gemma4:26b" to ModelDefinition(
        id = "gemma4:26b",
        name = "Gemma 4 26B MoE",
        provider = "ollama",
        description = "Mixture-of-Experts, 25.2B total / 3.8B active, vision with function calling",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "gemma4:31b" to ModelDefinition(
        id = "gemma4:31b",
        name = "Gemma 4 31B",
        provider = "ollama",
        description = "Dense 30.7B model, vision with function calling, 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    // MedGemma - Gemma 3 variants trained for medical text and image comprehension, 128K context
    "medgemma:latest" to ModelDefinition(
        id = "medgemma:latest",
        name = "MedGemma 4B",
        provider = "ollama",
        description = "Gemma 3 variant fine-tuned for medical text and image comprehension",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "medgemma:4b" to ModelDefinition(
        id = "medgemma:4b",
        name = "MedGemma 4B",
        provider = "ollama",
        description = "4B Gemma 3 variant for medical text and image comprehension",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "medgemma:27b" to ModelDefinition(
        id = "medgemma:27b",
        name = "MedGemma 27B",
        provider = "ollama",
        description = "27B Gemma 3 variant for medical text and image comprehension",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    // MedGemma 1.5 - updated MedGemma 4B with improved medical performance, 128K context
    "medgemma1.5:latest" to ModelDefinition(
        id = "medgemma1.5:latest",
        name = "MedGemma 1.5 4B",
        provider = "ollama",
        description = "Updated MedGemma 4B with improved medical text and image comprehension",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "medgemma1.5:4b" to ModelDefinition(
        id = "medgemma1.5:4b",
        name = "MedGemma 1.5 4B",
        provider = "ollama",
        description = "4B updated MedGemma with improved medical text and image comprehension",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "gemma2:2b" to ModelDefinition(
        id = "gemma2:2b",
        name = "Gemma 2 2B",
        provider = "ollama",
        description = "Compact high-performing model",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION
        ),
        modelType = ModelType.TEXT,
        maxContext = 8_192,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "gemma2:9b" to ModelDefinition(
        id = "gemma2:9b",
        name = "Gemma 2 9B",
        provider = "ollama",
        description = "High-performing and efficient model",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION
        ),
        modelType = ModelType.TEXT,
        maxContext = 8_192,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "gemma2:27b" to ModelDefinition(
        id = "gemma2:27b",
        name = "Gemma 2 27B",
        provider = "ollama",
        description = "Large Gemma 2 model with superior capabilities",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION
        ),
        modelType = ModelType.TEXT,
        maxContext = 8_192,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    // ═══════════════════════════════════════════════════════════════════
    // ZHIPU GLM FAMILY (Ollama cloud variants)
    // ═══════════════════════════════════════════════════════════════════

    // GLM-5.1 - next-generation flagship for agentic engineering with strong coding
    "glm-5.1:cloud" to ModelDefinition(
        id = "glm-5.1:cloud",
        name = "GLM-5.1 (Cloud)",
        provider = "ollama",
        description = "Flagship agentic engineering model with strong coding capabilities, 198K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 198_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    // ═══════════════════════════════════════════════════════════════════
    // MINIMAX FAMILY (Ollama cloud variants)
    // ═══════════════════════════════════════════════════════════════════

    // MiniMax M2.7 - coding, agentic workflows, and professional productivity
    "minimax-m2.7:cloud" to ModelDefinition(
        id = "minimax-m2.7:cloud",
        name = "MiniMax M2.7 (Cloud)",
        provider = "ollama",
        description = "MiniMax M2-series model for coding, agentic workflows, and professional productivity, 200K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 200_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "minimax-m3:cloud" to ModelDefinition(
        id = "minimax-m3:cloud",
        name = "MiniMax M3 (Cloud)",
        provider = "ollama",
        description = "MiniMax M3 model for coding and agentic workflows, 512K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 512_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "minimax-m2.5:cloud" to ModelDefinition(
        id = "minimax-m2.5:cloud",
        name = "MiniMax M2.5 (Cloud)",
        provider = "ollama",
        description = "MiniMax M2-series model for chat, coding, office work, and agentic tasks, 200K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 204_800,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "minimax-m2.1:cloud" to ModelDefinition(
        id = "minimax-m2.1:cloud",
        name = "MiniMax M2.1 (Cloud)",
        provider = "ollama",
        description = "MiniMax M2-series model for chat, coding, office work, and agentic tasks, 200K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 204_800,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    // ═══════════════════════════════════════════════════════════════════
    // ORNITH FAMILY (DeepReinforce, open weights)
    // ═══════════════════════════════════════════════════════════════════

    // Ornith 1.0 - reasoning + tool use, 256K context
    "ornith:9b" to ModelDefinition(
        id = "ornith:9b",
        name = "Ornith 1.0 9B",
        provider = "ollama",
        description = "Lightweight Ornith 1.0 open model with tools and thinking, 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 262_144,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "ornith:31b" to ModelDefinition(
        id = "ornith:31b",
        name = "Ornith 1.0 31B",
        provider = "ollama",
        description = "Mid-size Ornith 1.0 open model with tools and thinking, 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 262_144,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "ornith:35b" to ModelDefinition(
        id = "ornith:35b",
        name = "Ornith 1.0 35B",
        provider = "ollama",
        description = "Ornith 1.0 open model with tools and thinking, 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 262_144,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "ornith:397b" to ModelDefinition(
        id = "ornith:397b",
        name = "Ornith 1.0 397B",
        provider = "ollama",
        description = "Flagship Ornith 1.0 MoE open model with tools and thinking, 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 262_144,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    // Ollama library additions (ollama.com/search?c=local, 2026-12-05). Windows as published on each tag page.
    // Qwen 4 - 35B MoE (3B active), multimodal, thinking
    "qwen4:latest" to ModelDefinition(
        id = "qwen4:latest",
        name = "Qwen 4 35B-A3B",
        provider = "ollama",
        description = "Alibaba's Qwen 4 open MoE model (35B, 3B active) for coding and agents, 1M context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = 131_072,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "qwen4:35b-a3b" to ModelDefinition(
        id = "qwen4:35b-a3b",
        name = "Qwen 4 35B-A3B",
        provider = "ollama",
        description = "Alibaba's Qwen 4 open MoE model (35B, 3B active) for coding and agents, 1M context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = 131_072,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    // Muse Glimmer 1.5 (Meta) - 30B for coding and agents, fits a 24 GB GPU
    "muse-glimmer-1.5:latest" to ModelDefinition(
        id = "muse-glimmer-1.5:latest",
        name = "Muse Glimmer 1.5 30B",
        provider = "ollama",
        description = "Meta's open 30B model for coding and agents on a single 24 GB GPU, with vision and thinking, 1M context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "muse-glimmer-1.5:30b" to ModelDefinition(
        id = "muse-glimmer-1.5:30b",
        name = "Muse Glimmer 1.5 30B",
        provider = "ollama",
        description = "Meta's open 30B model for coding and agents on a single 24 GB GPU, with vision and thinking, 1M context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    // Mistral 5 (preview) - MoE models. The models read images, but the Ollama builds take text only.
    "mistral-5-nano:latest" to ModelDefinition(
        id = "mistral-5-nano:latest",
        name = "Mistral 5 Nano 95B-A7B",
        provider = "ollama",
        description = "Mistral's open MoE model (95B, 6.7B active) for coding and agents, with thinking, 1M context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 1_000_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "mistral-5-nano:95b-a7b" to ModelDefinition(
        id = "mistral-5-nano:95b-a7b",
        name = "Mistral 5 Nano 95B-A7B",
        provider = "ollama",
        description = "Mistral's open MoE model (95B, 6.7B active) for coding and agents, with thinking, 1M context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 1_000_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "mistral-5-flash:latest" to ModelDefinition(
        id = "mistral-5-flash:latest",
        name = "Mistral 5 Flash 422B-A24B",
        provider = "ollama",
        description = "Mistral's open MoE model (422B, 24.1B active) for agentic coding, with thinking, 1M context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 1_000_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "mistral-5-flash:422b-a24b" to ModelDefinition(
        id = "mistral-5-flash:422b-a24b",
        name = "Mistral 5 Flash 422B-A24B",
        provider = "ollama",
        description = "Mistral's open MoE model (422B, 24.1B active) for agentic coding, with thinking, 1M context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 1_000_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    // Ai2 vision models: no tool calling. MolmoWeb2 drives a browser from screenshots; Molmo 3 runs on Mac only for now.
    "molmoweb2:latest" to ModelDefinition(
        id = "molmoweb2:latest",
        name = "MolmoWeb2 4B",
        provider = "ollama",
        description = "Ai2's open 4B browser agent that completes website tasks from screenshots, 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "molmoweb2:2b" to ModelDefinition(
        id = "molmoweb2:2b",
        name = "MolmoWeb2 2B",
        provider = "ollama",
        description = "Ai2's open 2B browser agent that completes website tasks from screenshots, 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "molmoweb2:4b" to ModelDefinition(
        id = "molmoweb2:4b",
        name = "MolmoWeb2 4B",
        provider = "ollama",
        description = "Ai2's open 4B browser agent that completes website tasks from screenshots, 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "molmoweb2:9b" to ModelDefinition(
        id = "molmoweb2:9b",
        name = "MolmoWeb2 9B",
        provider = "ollama",
        description = "Ai2's open 9B browser agent that completes website tasks from screenshots, 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "molmoweb2:27b" to ModelDefinition(
        id = "molmoweb2:27b",
        name = "MolmoWeb2 27B",
        provider = "ollama",
        description = "Ai2's open 27B browser agent that completes website tasks from screenshots, 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "molmo3:latest" to ModelDefinition(
        id = "molmo3:latest",
        name = "Molmo 3 4B",
        provider = "ollama",
        description = "Ai2's fully open 4B vision-language model for multi-image, 3D and spatial understanding, 16K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 16_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "molmo3:4b" to ModelDefinition(
        id = "molmo3:4b",
        name = "Molmo 3 4B",
        provider = "ollama",
        description = "Ai2's fully open 4B vision-language model for multi-image, 3D and spatial understanding, 16K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 16_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "molmo3:8b" to ModelDefinition(
        id = "molmo3:8b",
        name = "Molmo 3 8B",
        provider = "ollama",
        description = "Ai2's fully open 8B vision-language model for multi-image, 3D and spatial understanding, 16K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 16_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    // Inkling 2 Mini (Thinking Machines) - 26B MoE (5.4B active) with looped layers
    "inkling-2-mini:latest" to ModelDefinition(
        id = "inkling-2-mini:latest",
        name = "Inkling 2 Mini 26B-A5B",
        provider = "ollama",
        description = "Thinking Machines' small open model (26B, 5.4B active) with vision and thinking, 1M context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "inkling-2-mini:26b-a5b" to ModelDefinition(
        id = "inkling-2-mini:26b-a5b",
        name = "Inkling 2 Mini 26B-A5B",
        provider = "ollama",
        description = "Thinking Machines' small open model (26B, 5.4B active) with vision and thinking, 1M context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    // Flint (Recursive) - 40B MoE (~2.5B active) for coding agents
    "flint-1.1:latest" to ModelDefinition(
        id = "flint-1.1:latest",
        name = "Flint 1.1 40B-A2B",
        provider = "ollama",
        description = "Recursive's MoE coding-agent model (39.8B, ~2.5B active), 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "flint-1.1:40b-a2b" to ModelDefinition(
        id = "flint-1.1:40b-a2b",
        name = "Flint 1.1 40B-A2B",
        provider = "ollama",
        description = "Recursive's MoE coding-agent model (39.8B, ~2.5B active), 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "flint:latest" to ModelDefinition(
        id = "flint:latest",
        name = "Flint 40B",
        provider = "ollama",
        description = "Recursive's MoE coding-agent model (39.8B, ~2.5B active), 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "flint:40b" to ModelDefinition(
        id = "flint:40b",
        name = "Flint 40B",
        provider = "ollama",
        description = "Recursive's MoE coding-agent model (39.8B, ~2.5B active), 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    // Ripple Preview - 65B dense agentic coding model. The tag page says 2M, the model card 1M: the smaller one is declared.
    "ripple-preview:latest" to ModelDefinition(
        id = "ripple-preview:latest",
        name = "Ripple Preview 65B",
        provider = "ollama",
        description = "65B dense model for agentic coding, 1M context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 1_000_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "ripple-preview:65b" to ModelDefinition(
        id = "ripple-preview:65b",
        name = "Ripple Preview 65B",
        provider = "ollama",
        description = "65B dense model for agentic coding, 1M context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 1_000_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    // MiMo V2.6 (Xiaomi) - 9B distill for code and agents
    "mimo-v2.6:latest" to ModelDefinition(
        id = "mimo-v2.6:latest",
        name = "MiMo V2.6 9B",
        provider = "ollama",
        description = "Xiaomi MiMo-V2.6 9B distilled model for code and agent workflows, 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "mimo-v2.6:9b" to ModelDefinition(
        id = "mimo-v2.6:9b",
        name = "MiMo V2.6 9B",
        provider = "ollama",
        description = "Xiaomi MiMo-V2.6 9B distilled model for code and agent workflows, 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    // Bonsai 2 (Prism ML) - ternary-weight vision models
    "bonsai-2:latest" to ModelDefinition(
        id = "bonsai-2:latest",
        name = "Bonsai 2 9B",
        provider = "ollama",
        description = "Prism ML Bonsai 2 9B ternary-weight vision model with tools and thinking, 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "bonsai-2:2b" to ModelDefinition(
        id = "bonsai-2:2b",
        name = "Bonsai 2 2B",
        provider = "ollama",
        description = "Prism ML Bonsai 2 2B ternary-weight vision model with tools and thinking, 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "bonsai-2:4b" to ModelDefinition(
        id = "bonsai-2:4b",
        name = "Bonsai 2 4B",
        provider = "ollama",
        description = "Prism ML Bonsai 2 4B ternary-weight vision model with tools and thinking, 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "bonsai-2:9b" to ModelDefinition(
        id = "bonsai-2:9b",
        name = "Bonsai 2 9B",
        provider = "ollama",
        description = "Prism ML Bonsai 2 9B ternary-weight vision model with tools and thinking, 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "bonsai-2:27b" to ModelDefinition(
        id = "bonsai-2:27b",
        name = "Bonsai 2 27B",
        provider = "ollama",
        description = "Prism ML Bonsai 2 27B ternary-weight vision model with tools and thinking, 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    // Ornith 1.5 - self-improving open models with vision (no :latest tag published)
    "ornith-1.5:9b" to ModelDefinition(
        id = "ornith-1.5:9b",
        name = "Ornith 1.5 9B",
        provider = "ollama",
        description = "Ornith 1.5 9B open model with vision, tools and thinking, 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "ornith-1.5:35b" to ModelDefinition(
        id = "ornith-1.5:35b",
        name = "Ornith 1.5 35B",
        provider = "ollama",
        description = "Ornith 1.5 35B open model with vision, tools and thinking, 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "ornith-1.5:122b" to ModelDefinition(
        id = "ornith-1.5:122b",
        name = "Ornith 1.5 122B",
        provider = "ollama",
        description = "Ornith 1.5 122B open model with vision, tools and thinking, 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "ornith-1.5:397b" to ModelDefinition(
        id = "ornith-1.5:397b",
        name = "Ornith 1.5 397B",
        provider = "ollama",
        description = "Ornith 1.5 397B open model with vision, tools and thinking, 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    // LFM3 (Liquid AI) - 1.7B tri-hybrid model for local agents
    "lfm3:latest" to ModelDefinition(
        id = "lfm3:latest",
        name = "LFM3 1.7B",
        provider = "ollama",
        description = "Liquid AI LFM3 1.7B tri-hybrid model for local agents, 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "lfm3:1.7b" to ModelDefinition(
        id = "lfm3:1.7b",
        name = "LFM3 1.7B",
        provider = "ollama",
        description = "Liquid AI LFM3 1.7B tri-hybrid model for local agents, 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    // LFM3 2B variants (Liquid AI). Omni and Audio also hear and speak, which Refio does not use. Their model
    // cards give 32K for input and output together; the 125K in the Ollama tag list would over-declare them.
    "lfm3-vl:latest" to ModelDefinition(
        id = "lfm3-vl:latest",
        name = "LFM3-VL 2B",
        provider = "ollama",
        description = "Liquid AI LFM3-VL 2B vision-language model with thinking for documents, charts and app screens, 125K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 125_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "lfm3-vl:2b" to ModelDefinition(
        id = "lfm3-vl:2b",
        name = "LFM3-VL 2B",
        provider = "ollama",
        description = "Liquid AI LFM3-VL 2B vision-language model with thinking for documents, charts and app screens, 125K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 125_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "lfm3-omni:latest" to ModelDefinition(
        id = "lfm3-omni:latest",
        name = "LFM3-Omni 2B",
        provider = "ollama",
        description = "Liquid AI LFM3-Omni 2B on-device model for text, images and speech, 32K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 32_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "lfm3-omni:2b" to ModelDefinition(
        id = "lfm3-omni:2b",
        name = "LFM3-Omni 2B",
        provider = "ollama",
        description = "Liquid AI LFM3-Omni 2B on-device model for text, images and speech, 32K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 32_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "lfm3-audio:latest" to ModelDefinition(
        id = "lfm3-audio:latest",
        name = "LFM3-Audio 2B",
        provider = "ollama",
        description = "Liquid AI LFM3-Audio 2B on-device model for text and speech, 32K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 32_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "lfm3-audio:2b" to ModelDefinition(
        id = "lfm3-audio:2b",
        name = "LFM3-Audio 2B",
        provider = "ollama",
        description = "Liquid AI LFM3-Audio 2B on-device model for text and speech, 32K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 32_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    // MedGemma 2 (Google) - health AI; e4b ships 128K, 26b ships 256K
    "medgemma2:latest" to ModelDefinition(
        id = "medgemma2:latest",
        name = "MedGemma 2 E4B",
        provider = "ollama",
        description = "Google's open health AI model (E4B) with vision, tools and thinking, 128K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "medgemma2:e4b" to ModelDefinition(
        id = "medgemma2:e4b",
        name = "MedGemma 2 E4B",
        provider = "ollama",
        description = "Google's open health AI model (E4B) with vision, tools and thinking, 128K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "medgemma2:26b" to ModelDefinition(
        id = "medgemma2:26b",
        name = "MedGemma 2 26B",
        provider = "ollama",
        description = "Google's open health AI model (26B MoE) with vision, tools and thinking, 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    // Decision models for the completion judge: they answer typed questions with probabilities through
    // the decision API. All but TEV1 cannot chat, so they carry only DECISION and stay out of chat lists.
    "d3:latest" to ModelDefinition(
        id = "d3:latest",
        name = "D3 4B",
        provider = "ollama",
        description = "D3 4B decision model: scored choices, yes/no answers and ratings from text, data and images",
        capabilities = listOf(
            ModelCapability.VISION,
            ModelCapability.DECISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = false,
        supportsFunctionCalling = false,
        active = true
    ),
    "d3:2b" to ModelDefinition(
        id = "d3:2b",
        name = "D3 2B",
        provider = "ollama",
        description = "D3 2B decision model: scored choices, yes/no answers and ratings from text, data and images",
        capabilities = listOf(
            ModelCapability.VISION,
            ModelCapability.DECISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = false,
        supportsFunctionCalling = false,
        active = true
    ),
    "d3:4b" to ModelDefinition(
        id = "d3:4b",
        name = "D3 4B",
        provider = "ollama",
        description = "D3 4B decision model: scored choices, yes/no answers and ratings from text, data and images",
        capabilities = listOf(
            ModelCapability.VISION,
            ModelCapability.DECISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = false,
        supportsFunctionCalling = false,
        active = true
    ),
    "d3:9b" to ModelDefinition(
        id = "d3:9b",
        name = "D3 9B",
        provider = "ollama",
        description = "D3 9B decision model: scored choices, yes/no answers and ratings from text, data and images",
        capabilities = listOf(
            ModelCapability.VISION,
            ModelCapability.DECISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = false,
        supportsFunctionCalling = false,
        active = true
    ),
    "d3:27b" to ModelDefinition(
        id = "d3:27b",
        name = "D3 27B",
        provider = "ollama",
        description = "D3 27B decision model: scored choices, yes/no answers and ratings from text, data and images",
        capabilities = listOf(
            ModelCapability.VISION,
            ModelCapability.DECISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = false,
        supportsFunctionCalling = false,
        active = true
    ),
    "d3.1-nano:latest" to ModelDefinition(
        id = "d3.1-nano:latest",
        name = "D3.1 Nano 2B",
        provider = "ollama",
        description = "Semantic Router Labs D3.1 Nano 2.2B decision model: choices, yes/no answers and ratings from text and images",
        capabilities = listOf(
            ModelCapability.VISION,
            ModelCapability.DECISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = false,
        supportsFunctionCalling = false,
        active = true
    ),
    "d3.1-nano:2b" to ModelDefinition(
        id = "d3.1-nano:2b",
        name = "D3.1 Nano 2B",
        provider = "ollama",
        description = "Semantic Router Labs D3.1 Nano 2.2B decision model: choices, yes/no answers and ratings from text and images",
        capabilities = listOf(
            ModelCapability.VISION,
            ModelCapability.DECISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = false,
        supportsFunctionCalling = false,
        active = true
    ),
    "pplx-decider-flash:latest" to ModelDefinition(
        id = "pplx-decider-flash:latest",
        name = "pplx-decider-flash 4B",
        provider = "ollama",
        description = "Perplexity's 4B decision model: choices, yes/no probabilities and scores from text, data and images",
        capabilities = listOf(
            ModelCapability.VISION,
            ModelCapability.DECISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = false,
        supportsFunctionCalling = false,
        active = true
    ),
    "pplx-decider-flash:4b" to ModelDefinition(
        id = "pplx-decider-flash:4b",
        name = "pplx-decider-flash 4B",
        provider = "ollama",
        description = "Perplexity's 4B decision model: choices, yes/no probabilities and scores from text, data and images",
        capabilities = listOf(
            ModelCapability.VISION,
            ModelCapability.DECISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = false,
        supportsFunctionCalling = false,
        active = true
    ),
    "nemotron-3.5-decision:latest" to ModelDefinition(
        id = "nemotron-3.5-decision:latest",
        name = "Nemotron 3.5 Decision 8B",
        provider = "ollama",
        description = "NVIDIA's open 8B decision model: choices, yes/no probabilities and scores from text",
        capabilities = listOf(
            ModelCapability.DECISION
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = false,
        supportsFunctionCalling = false,
        active = true
    ),
    "nemotron-3.5-decision:8b" to ModelDefinition(
        id = "nemotron-3.5-decision:8b",
        name = "Nemotron 3.5 Decision 8B",
        provider = "ollama",
        description = "NVIDIA's open 8B decision model: choices, yes/no probabilities and scores from text",
        capabilities = listOf(
            ModelCapability.DECISION
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = false,
        supportsFunctionCalling = false,
        active = true
    ),
    "autotrust-jev:latest" to ModelDefinition(
        id = "autotrust-jev:latest",
        name = "AutoTrust JEV 9B",
        provider = "ollama",
        description = "AutoTrust JEV 9B decision model: choices, yes/no probabilities and ratings",
        capabilities = listOf(
            ModelCapability.DECISION
        ),
        modelType = ModelType.TEXT,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = false,
        supportsFunctionCalling = false,
        active = true
    ),
    "autotrust-jev:9b" to ModelDefinition(
        id = "autotrust-jev:9b",
        name = "AutoTrust JEV 9B",
        provider = "ollama",
        description = "AutoTrust JEV 9B decision model: choices, yes/no probabilities and ratings",
        capabilities = listOf(
            ModelCapability.DECISION
        ),
        modelType = ModelType.TEXT,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = false,
        supportsFunctionCalling = false,
        active = true
    ),
    "autotrust-jev:27b-vl" to ModelDefinition(
        id = "autotrust-jev:27b-vl",
        name = "AutoTrust JEV 27B VL",
        provider = "ollama",
        description = "AutoTrust JEV 27B VL decision model: choices, yes/no probabilities and ratings",
        capabilities = listOf(
            ModelCapability.VISION,
            ModelCapability.DECISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = false,
        supportsFunctionCalling = false,
        active = true
    ),
    "autotrust-jev:35b" to ModelDefinition(
        id = "autotrust-jev:35b",
        name = "AutoTrust JEV 35B",
        provider = "ollama",
        description = "AutoTrust JEV 35B decision model: choices, yes/no probabilities and ratings",
        capabilities = listOf(
            ModelCapability.VISION,
            ModelCapability.DECISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = false,
        supportsFunctionCalling = false,
        active = true
    ),
    // TEV1 (Together AI) - decision model for fast classification that also chats with tools and thinking
    "tev1:latest" to ModelDefinition(
        id = "tev1:latest",
        name = "TEV1 4B",
        provider = "ollama",
        description = "Together AI TEV1 4B decision model for fast classification",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.DECISION
        ),
        modelType = ModelType.TEXT,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        active = true
    ),
    "tev1:0.8b" to ModelDefinition(
        id = "tev1:0.8b",
        name = "TEV1 0.8B",
        provider = "ollama",
        description = "Together AI TEV1 0.8B decision model for fast classification",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.DECISION
        ),
        modelType = ModelType.TEXT,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        active = true
    ),
    "tev1:4b" to ModelDefinition(
        id = "tev1:4b",
        name = "TEV1 4B",
        provider = "ollama",
        description = "Together AI TEV1 4B decision model for fast classification",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.DECISION
        ),
        modelType = ModelType.TEXT,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        active = true
    ),

    // ═══════════════════════════════════════════════════════════════════
    // 2026 CLOUD/OPEN ADDITIONS (models.dev)
    // ═══════════════════════════════════════════════════════════════════

    // GLM-5.2 (Zhipu AI) - flagship agentic engineering with vision, 1M context
    "glm-5.2:cloud" to ModelDefinition(
        id = "glm-5.2:cloud",
        name = "GLM-5.2 (Cloud)",
        provider = "ollama",
        description = "Flagship agentic engineering model with vision and strong coding, 1M context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    // Kimi K2.7 Code (Moonshot AI) - agentic coding with vision, 256K context
    "kimi-k2.7-code:cloud" to ModelDefinition(
        id = "kimi-k2.7-code:cloud",
        name = "Kimi K2.7 Code (Cloud)",
        provider = "ollama",
        description = "Moonshot AI agentic coding model with vision, 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 262_144,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "kimi-k2.7-code-highspeed:cloud" to ModelDefinition(
        id = "kimi-k2.7-code-highspeed:cloud",
        name = "Kimi K2.7 Code Highspeed (Cloud)",
        provider = "ollama",
        description = "Latency-optimized Moonshot AI Kimi K2.7 Code variant with vision, 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 262_144,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    // Kimi K2.6 (Moonshot AI) - multimodal agent for visual understanding, coding, planning
    "kimi-k2.6:cloud" to ModelDefinition(
        id = "kimi-k2.6:cloud",
        name = "Kimi K2.6 (Cloud)",
        provider = "ollama",
        description = "Moonshot AI multimodal agent model for visual understanding, coding, and planning, 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 262_144,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "kimi-k2.5:cloud" to ModelDefinition(
        id = "kimi-k2.5:cloud",
        name = "Kimi K2.5 (Cloud)",
        provider = "ollama",
        description = "Moonshot AI multimodal agent model for visual understanding, coding, and planning, 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 262_144,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    // Mistral Large 3 (Mistral AI) - flagship for advanced reasoning, coding, multilingual work
    "mistral-large-3:cloud" to ModelDefinition(
        id = "mistral-large-3:cloud",
        name = "Mistral Large 3 (Cloud)",
        provider = "ollama",
        description = "Flagship Mistral model for advanced reasoning, coding, and multilingual work with vision, 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 262_144,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    // DeepSeek V4 (DeepSeek) - reasoning + vision, 1M context
    "deepseek-v4-pro:cloud" to ModelDefinition(
        id = "deepseek-v4-pro:cloud",
        name = "DeepSeek V4 Pro (Cloud)",
        provider = "ollama",
        description = "DeepSeek V4 Pro reasoning model with vision, 1M context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "deepseek-v4-flash:cloud" to ModelDefinition(
        id = "deepseek-v4-flash:cloud",
        name = "DeepSeek V4 Flash (Cloud)",
        provider = "ollama",
        description = "Fast DeepSeek V4 reasoning model with vision, 1M context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    // Step 3.7 Flash (StepFun) - reasoning, 256K context
    "step-3.7-flash:cloud" to ModelDefinition(
        id = "step-3.7-flash:cloud",
        name = "Step 3.7 Flash (Cloud)",
        provider = "ollama",
        description = "StepFun Step 3.7 Flash reasoning model, 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    // Nemotron 3 Ultra 550B A55B (NVIDIA) - reasoning, 1M context
    "nemotron-3-ultra:550b" to ModelDefinition(
        id = "nemotron-3-ultra:550b",
        name = "Nemotron 3 Ultra 550B A55B",
        provider = "ollama",
        description = "NVIDIA Nemotron 3 Ultra MoE reasoning model, 1M context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 1_000_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    // Nemotron 3 Nano Omni 30B A3B Reasoning (NVIDIA) - reasoning, 256K context
    "nemotron-3-nano-omni:30b" to ModelDefinition(
        id = "nemotron-3-nano-omni:30b",
        name = "Nemotron 3 Nano Omni 30B A3B",
        provider = "ollama",
        description = "NVIDIA Nemotron 3 Nano Omni reasoning model, 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    // MiMo V2.5 Pro UltraSpeed (Xiaomi) - reasoning, 1M context
    "mimo-v2.5-pro:cloud" to ModelDefinition(
        id = "mimo-v2.5-pro:cloud",
        name = "MiMo V2.5 Pro UltraSpeed (Cloud)",
        provider = "ollama",
        description = "Xiaomi MiMo V2.5 Pro low-latency reasoning model, 1M context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 1_048_576,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    // Cloud additions (models.dev ollama-cloud, 2026-12-05; tags checked on ollama.com)
    "kimi-k3:cloud" to ModelDefinition(
        id = "kimi-k3:cloud",
        name = "Kimi K3 (Cloud)",
        provider = "ollama",
        description = "Moonshot AI open-weight native multimodal agentic model, 1M context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "kimi-k3.1-pro:cloud" to ModelDefinition(
        id = "kimi-k3.1-pro:cloud",
        name = "Kimi K3.1 Pro (Cloud)",
        provider = "ollama",
        description = "Moonshot AI 3T-class multimodal agentic model for coding and research, 1M context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "deepseek-v4.1-flash:cloud" to ModelDefinition(
        id = "deepseek-v4.1-flash:cloud",
        name = "DeepSeek V4.1 Flash (Cloud)",
        provider = "ollama",
        description = "DeepSeek V4.1 Flash with image input, fast and high-throughput, 1M context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "mimo-v2.6-flash:cloud" to ModelDefinition(
        id = "mimo-v2.6-flash:cloud",
        name = "MiMo V2.6 Flash (Cloud)",
        provider = "ollama",
        description = "Xiaomi MiMo-V2.6 Flash (309B, 15B active) omnimodal model, 1M context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "mimo-v2.6-pro:cloud" to ModelDefinition(
        id = "mimo-v2.6-pro:cloud",
        name = "MiMo V2.6 Pro (Cloud)",
        provider = "ollama",
        description = "Xiaomi flagship MiMo-V2.6 Pro (1.02T, 42B active) omnimodal model, 1M context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "mistral-large-4:cloud" to ModelDefinition(
        id = "mistral-large-4:cloud",
        name = "Mistral Large 4 (Cloud)",
        provider = "ollama",
        description = "Mistral open-weight multimodal MoE (1.05T, 52B active), 1M context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "beam:cloud" to ModelDefinition(
        id = "beam:cloud",
        name = "Beam 1.0 (Cloud)",
        provider = "ollama",
        description = "Reflection's open MoE model (501B, 23B active) for agentic tool use and coding, 1M context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 1_000_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "muse-spark-open:cloud" to ModelDefinition(
        id = "muse-spark-open:cloud",
        name = "Muse Spark Open (Cloud)",
        provider = "ollama",
        description = "Meta's multimodal MoE (816B, 42B active) for coding and long-horizon agentic work, 1M context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "minimax-m3.1-flash:cloud" to ModelDefinition(
        id = "minimax-m3.1-flash:cloud",
        name = "MiniMax M3.1 Flash (Cloud)",
        provider = "ollama",
        description = "MiniMax M3.1 Flash for agentic tasks, coding and computer use, 1M context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "hy4:cloud" to ModelDefinition(
        id = "hy4:cloud",
        name = "Hy4 (Cloud)",
        provider = "ollama",
        description = "Tencent's 770B open-weight model for coding, office work and research with image input, 1M context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "inkling-2-small:cloud" to ModelDefinition(
        id = "inkling-2-small:cloud",
        name = "Inkling 2 Small (Cloud)",
        provider = "ollama",
        description = "Thinking Machines' MoE (594B, 17B active) with image input for agentic coding, 1M context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "glm-5.4:cloud" to ModelDefinition(
        id = "glm-5.4:cloud",
        name = "GLM-5.4 (Cloud)",
        provider = "ollama",
        description = "Z.ai flagship GLM-5.4 on a Loop Transformer architecture with image input, 1M context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = true,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),
    "ergo:cloud" to ModelDefinition(
        id = "ergo:cloud",
        name = "Ergo 1.0 (Cloud)",
        provider = "ollama",
        description = "Amazon's frontier open-weights model for software engineering and agentic workflows, 1M context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 1_000_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    // ═══════════════════════════════════════════════════════════════════
    // LIQUID AI FAMILY
    // ═══════════════════════════════════════════════════════════════════

    // LFM2 - 24B MoE (2B active), 32K context, hybrid architecture for on-device deployment
    "lfm2:24b" to ModelDefinition(
        id = "lfm2:24b",
        name = "LFM2 24B MoE",
        provider = "ollama",
        description = "24B MoE (2B active) hybrid model for efficient on-device deployment",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION
        ),
        modelType = ModelType.TEXT,
        maxContext = 32_768,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    // ═══════════════════════════════════════════════════════════════════
    // REASONING MODELS
    // ═══════════════════════════════════════════════════════════════════

    // Nemotron Cascade 2 - NVIDIA 30B MoE (3B active), 256K context, reasoning
    "nemotron-cascade-2:30b" to ModelDefinition(
        id = "nemotron-cascade-2:30b",
        name = "Nemotron Cascade 2 30B MoE",
        provider = "ollama",
        description = "NVIDIA 30B MoE (3B active) reasoning model with 256K context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.REASONING
        ),
        modelType = ModelType.TEXT,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "gpt-oss:20b" to ModelDefinition(
        id = "gpt-oss:20b",
        name = "GPT-OSS 20B",
        provider = "ollama",
        description = "OpenAI's open-weight reasoning model for agentic tasks",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.REASONING,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "gpt-oss:120b" to ModelDefinition(
        id = "gpt-oss:120b",
        name = "GPT-OSS 120B",
        provider = "ollama",
        description = "Large OpenAI open-weight reasoning model",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.REASONING,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "qwq:32b" to ModelDefinition(
        id = "qwq:32b",
        name = "QwQ 32B",
        provider = "ollama",
        description = "Reasoning model from Qwen series with tool use",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.REASONING,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 32_768,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "phi4-reasoning:14b" to ModelDefinition(
        id = "phi4-reasoning:14b",
        name = "Phi-4 Reasoning 14B",
        provider = "ollama",
        description = "Rivals much larger models on complex reasoning tasks",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.REASONING
        ),
        modelType = ModelType.TEXT,
        maxContext = 16_384,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "phi4:14b" to ModelDefinition(
        id = "phi4:14b",
        name = "Phi-4 14B",
        provider = "ollama",
        description = "State-of-the-art 14B model from Microsoft",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION
        ),
        modelType = ModelType.TEXT,
        maxContext = 16_384,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = false,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    "magistral:24b" to ModelDefinition(
        id = "magistral:24b",
        name = "Magistral 24B",
        provider = "ollama",
        description = "Small, efficient reasoning model with tool use",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.REASONING,
            ModelCapability.TOOL_USE
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = true,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf("temperature" to 0.7),
        active = true
    ),

    // ═══════════════════════════════════════════════════════════════════
    // EMBEDDING MODELS
    // ═══════════════════════════════════════════════════════════════════

    "nomic-embed-text:latest" to ModelDefinition(
        id = "nomic-embed-text:latest",
        name = "Nomic Embed Text",
        provider = "ollama",
        description = "High-performing embedding with large token context window",
        capabilities = listOf(ModelCapability.EMBEDDINGS),
        modelType = ModelType.EMBEDDING,
        maxContext = 8_192,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = false,
        supportsFunctionCalling = false,
        active = true
    ),

    "mxbai-embed-large:latest" to ModelDefinition(
        id = "mxbai-embed-large:latest",
        name = "mxbai Embed Large",
        provider = "ollama",
        description = "State-of-the-art large embedding model from mixedbread.ai",
        capabilities = listOf(ModelCapability.EMBEDDINGS),
        modelType = ModelType.EMBEDDING,
        maxContext = 512,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = false,
        supportsFunctionCalling = false,
        active = true
    ),

    "bge-m3:latest" to ModelDefinition(
        id = "bge-m3:latest",
        name = "BGE-M3",
        provider = "ollama",
        description = "Multi-Functionality, Multi-Linguality, Multi-Granularity embedding",
        capabilities = listOf(ModelCapability.EMBEDDINGS),
        modelType = ModelType.EMBEDDING,
        maxContext = 8_192,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = false,
        supportsFunctionCalling = false,
        active = true
    ),

    "embeddinggemma:300m" to ModelDefinition(
        id = "embeddinggemma:300m",
        name = "Embedding Gemma 300M",
        provider = "ollama",
        description = "Compact 300M parameter embedding model from Google",
        capabilities = listOf(ModelCapability.EMBEDDINGS),
        modelType = ModelType.EMBEDDING,
        maxContext = 8_192,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = false,
        supportsFunctionCalling = false,
        active = true
    ),
    "embeddinggemma:latest" to ModelDefinition(
        id = "embeddinggemma:latest",
        name = "Embedding Gemma",
        provider = "ollama",
        description = "Embedding model from Google",
        capabilities = listOf(ModelCapability.EMBEDDINGS),
        modelType = ModelType.EMBEDDING,
        maxContext = 8_192,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = false,
        supportsFunctionCalling = false,
        active = true
    ),
    // EmbeddingGemma 2 (Google) - multimodal embeddings on the Gemma 4 architecture, 256K window per the tag page
    "embeddinggemma-2:latest" to ModelDefinition(
        id = "embeddinggemma-2:latest",
        name = "Embedding Gemma 2 740M",
        provider = "ollama",
        description = "EmbeddingGemma 2 740M embedding model from Google",
        capabilities = listOf(ModelCapability.EMBEDDINGS),
        modelType = ModelType.EMBEDDING,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = false,
        supportsFunctionCalling = false,
        active = true
    ),
    "embeddinggemma-2:270m" to ModelDefinition(
        id = "embeddinggemma-2:270m",
        name = "Embedding Gemma 2 270M",
        provider = "ollama",
        description = "EmbeddingGemma 2 270M embedding model from Google",
        capabilities = listOf(ModelCapability.EMBEDDINGS),
        modelType = ModelType.EMBEDDING,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = false,
        supportsFunctionCalling = false,
        active = true
    ),
    "embeddinggemma-2:440m" to ModelDefinition(
        id = "embeddinggemma-2:440m",
        name = "Embedding Gemma 2 440M",
        provider = "ollama",
        description = "EmbeddingGemma 2 440M embedding model from Google",
        capabilities = listOf(ModelCapability.EMBEDDINGS),
        modelType = ModelType.EMBEDDING,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = false,
        supportsFunctionCalling = false,
        active = true
    ),
    "embeddinggemma-2:570m" to ModelDefinition(
        id = "embeddinggemma-2:570m",
        name = "Embedding Gemma 2 570M",
        provider = "ollama",
        description = "EmbeddingGemma 2 570M embedding model from Google",
        capabilities = listOf(ModelCapability.EMBEDDINGS),
        modelType = ModelType.EMBEDDING,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = false,
        supportsFunctionCalling = false,
        active = true
    ),
    "embeddinggemma-2:740m" to ModelDefinition(
        id = "embeddinggemma-2:740m",
        name = "Embedding Gemma 2 740M",
        provider = "ollama",
        description = "EmbeddingGemma 2 740M embedding model from Google",
        capabilities = listOf(ModelCapability.EMBEDDINGS),
        modelType = ModelType.EMBEDDING,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = false,
        supportsFunctionCalling = false,
        active = true
    ),

    "embeddinggemma-biomed:latest" to ModelDefinition(
        id = "embeddinggemma-biomed:latest",
        name = "Embedding Gemma Biomed 740M",
        provider = "ollama",
        description = "Google DeepMind's embedding model for medical text and images, built on EmbeddingGemma 2",
        capabilities = listOf(
            ModelCapability.EMBEDDINGS
        ),
        modelType = ModelType.EMBEDDING,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = false,
        supportsFunctionCalling = false,
        active = true
    ),
    "embeddinggemma-biomed:740m" to ModelDefinition(
        id = "embeddinggemma-biomed:740m",
        name = "Embedding Gemma Biomed 740M",
        provider = "ollama",
        description = "Google DeepMind's embedding model for medical text and images, built on EmbeddingGemma 2",
        capabilities = listOf(
            ModelCapability.EMBEDDINGS
        ),
        modelType = ModelType.EMBEDDING,
        maxContext = 256_000,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = false,
        supportsFunctionCalling = false,
        active = true
    ),

    "qwen3-embedding:0.6b" to ModelDefinition(
        id = "qwen3-embedding:0.6b",
        name = "Qwen 3 Embedding 0.6B",
        provider = "ollama",
        description = "Ultra-compact text embedding model",
        capabilities = listOf(ModelCapability.EMBEDDINGS),
        modelType = ModelType.EMBEDDING,
        maxContext = 32_768,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = false,
        supportsFunctionCalling = false,
        active = true
    ),

    "qwen3-embedding:4b" to ModelDefinition(
        id = "qwen3-embedding:4b",
        name = "Qwen 3 Embedding 4B",
        provider = "ollama",
        description = "Balanced text embedding model",
        capabilities = listOf(ModelCapability.EMBEDDINGS),
        modelType = ModelType.EMBEDDING,
        maxContext = 32_768,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = false,
        supportsFunctionCalling = false,
        active = true
    ),

    "qwen3-embedding:8b" to ModelDefinition(
        id = "qwen3-embedding:8b",
        name = "Qwen 3 Embedding 8B",
        provider = "ollama",
        description = "High-performance text embedding model",
        capabilities = listOf(ModelCapability.EMBEDDINGS),
        modelType = ModelType.EMBEDDING,
        maxContext = 32_768,
        maxOutputTokens = null,
        costPer1MInput = 0.0,
        costPer1MOutput = 0.0,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = false,
        supportsFunctionCalling = false,
        active = true
    )
)

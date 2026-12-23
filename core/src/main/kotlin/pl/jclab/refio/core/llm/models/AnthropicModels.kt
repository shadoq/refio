package pl.jclab.refio.core.llm.models

import pl.jclab.refio.core.llm.ModelCapability
import pl.jclab.refio.core.llm.ModelDefinition
import pl.jclab.refio.core.llm.ModelType
import pl.jclab.refio.core.llm.levels

/**
 * Anthropic Models Registry
 *
 * Source: https://docs.anthropic.com/claude/docs/models-overview
 */
internal val ANTHROPIC_MODELS = mapOf(
    // Sonnet models (latest, most capable)
    "claude-sonnet-4-6" to ModelDefinition(
        id = "claude-sonnet-4-6",
        name = "Claude Sonnet 4.6",
        provider = "anthropic",
        description = "Best combination of speed and intelligence with extended and adaptive thinking, 1M context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 3.00,
        costPer1MOutput = 15.00,
        costPer1MCachedInput = 0.3,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        active = true
    ),

    "anthropic.claude-sonnet-4-6" to ModelDefinition(
        id = "anthropic.claude-sonnet-4-6",
        name = "Claude Sonnet 4.6 (Bedrock)",
        provider = "anthropic",
        description = "AWS Bedrock alias for Claude Sonnet 4.6",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = 64_000,
        costPer1MInput = 3.00,
        costPer1MOutput = 15.00,
        costPer1MCachedInput = 0.3,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        active = true
    ),

    "claude-sonnet-4-5-20250929" to ModelDefinition(
        id = "claude-sonnet-4-5-20250929",
        name = "Claude Sonnet 4.5",
        provider = "anthropic",
        description = "Smart Claude Sonnet 4.5 model for complex agents and coding",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 200_000,
        maxOutputTokens = 64_000,
        costPer1MInput = 3.00,
        costPer1MOutput = 15.00,
        costPer1MCachedInput = 0.3,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,  // Extended thinking mode
        active = true
    ),

    "claude-sonnet-4-5" to ModelDefinition(
        id = "claude-sonnet-4-5",
        name = "Claude Sonnet 4.5",
        provider = "anthropic",
        description = "Smart Claude Sonnet 4.5 model for complex agents and coding",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 200_000,
        maxOutputTokens = 64_000,
        costPer1MInput = 3.00,
        costPer1MOutput = 15.00,
        costPer1MCachedInput = 0.3,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        active = true
    ),

    "claude-sonnet-4-20250514" to ModelDefinition(
        id = "claude-sonnet-4-20250514",
        name = "Claude Sonnet 4.0",
        provider = "anthropic",
        description = "Legacy Claude Sonnet 4 model for complex tasks",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 200_000,
        maxOutputTokens = 64_000,
        costPer1MInput = 3.00,
        costPer1MOutput = 15.00,
        costPer1MCachedInput = 0.3,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        active = true
    ),

    "claude-sonnet-4-0" to ModelDefinition(
        id = "claude-sonnet-4-0",
        name = "Claude Sonnet 4.0",
        provider = "anthropic",
        description = "Legacy Claude Sonnet 4 model for complex tasks",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 200_000,
        maxOutputTokens = 64_000,
        costPer1MInput = 3.00,
        costPer1MOutput = 15.00,
        costPer1MCachedInput = 0.3,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        active = true
    ),

    "claude-3-7-sonnet-20250219" to ModelDefinition(
        id = "claude-3-7-sonnet-20250219",
        name = "Claude 3.7 Sonnet",
        provider = "anthropic",
        description = "Claude 3.7 Sonnet with extended thinking beta support",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 200_000,
        maxOutputTokens = 64_000,
        costPer1MInput = 3.00,
        costPer1MOutput = 15.00,
        costPer1MCachedInput = 0.3,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        active = true
    ),

    "claude-3-7-sonnet-latest" to ModelDefinition(
        id = "claude-3-7-sonnet-latest",
        name = "Claude 3.7 Sonnet (Latest)",
        provider = "anthropic",
        description = "Claude 3.7 Sonnet latest alias with extended thinking beta support",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 200_000,
        maxOutputTokens = 64_000,
        costPer1MInput = 3.00,
        costPer1MOutput = 15.00,
        costPer1MCachedInput = 0.3,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        active = true
    ),

    //
    // Opus models (premium intelligence)
    //
    // Thinking is always on and cannot be disabled; API default effort is medium. Cache reads are billed at 5% of input.
    "claude-opus-5-6" to ModelDefinition(
        id = "claude-opus-5-6",
        name = "Claude Opus 5.6",
        provider = "anthropic",
        description = "Claude Opus 5.6 for long-running agentic coding and knowledge work, 1M context with always-on adaptive thinking",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 4.00,
        costPer1MOutput = 20.00,
        costPer1MCachedInput = 0.2,
        supportsVision = true,
        supportsReasoning = false,
        reasoningLevels = levels("low,medium,high,xhigh,max"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        removeParams = listOf("temperature"),
        active = true
    ),
    // Thinking is always on and cannot be disabled; its depth follows output_config.effort
    // (API default medium). Cache reads are billed at 5% of input.
    "claude-opus-5-5" to ModelDefinition(
        id = "claude-opus-5-5",
        name = "Claude Opus 5.5",
        provider = "anthropic",
        description = "Claude Opus 5.5 for long-running agentic coding and knowledge work, 1M context with always-on adaptive thinking",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 4.00,
        costPer1MOutput = 20.00,
        costPer1MCachedInput = 0.2,
        supportsVision = true,
        supportsReasoning = false,
        reasoningLevels = levels("low,medium,high,xhigh,max"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        removeParams = listOf("temperature"),
        active = true
    ),
    // Thinks by default at high effort; thinking OFF maps to the lowest effort.
    "claude-opus-5" to ModelDefinition(
        id = "claude-opus-5",
        name = "Claude Opus 5",
        provider = "anthropic",
        description = "Claude Opus 5 (legacy), 1M context with adaptive thinking on by default",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 5.00,
        costPer1MOutput = 25.00,
        costPer1MCachedInput = 0.5,
        supportsVision = true,
        supportsReasoning = false,
        reasoningLevels = levels("none,low,medium,high,xhigh,max"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        removeParams = listOf("temperature"),
        active = true
    ),
    "claude-opus-4-8" to ModelDefinition(
        id = "claude-opus-4-8",
        name = "Claude Opus 4.8",
        provider = "anthropic",
        description = "Most capable Claude model for complex reasoning and agentic coding, 1M context with adaptive thinking",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 5.00,
        costPer1MOutput = 25.00,
        costPer1MCachedInput = 0.5,
        supportsVision = true,
        supportsReasoning = false,
        reasoningLevels = levels("none,low,medium,high,xhigh,max"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        removeParams = listOf("temperature"),
        active = true
    ),
    // Fable 5.2 (models.dev, 2026-11-20): thinking depth is set by effort only.
    "claude-fable-5-2" to ModelDefinition(
        id = "claude-fable-5-2",
        name = "Claude Fable 5.2",
        provider = "anthropic",
        description = "Claude Fable 5.2, 1M context model for demanding reasoning and long-horizon agentic work",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 8.00,
        costPer1MOutput = 40.00,
        costPer1MCachedInput = 0.2,
        supportsVision = true,
        supportsReasoning = true,
        reasoningLevels = levels("low,medium,high,xhigh,max"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        removeParams = listOf("temperature"),
        active = true
    ),
    // Fable 5.1 (models.dev, 2026-11-20): thinking depth is set by effort only.
    "claude-fable-5-1" to ModelDefinition(
        id = "claude-fable-5-1",
        name = "Claude Fable 5.1",
        provider = "anthropic",
        description = "Claude Fable 5.1, 1M context model for demanding reasoning and long-horizon agentic work",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 10.00,
        costPer1MOutput = 50.00,
        costPer1MCachedInput = 0.25,
        supportsVision = true,
        supportsReasoning = true,
        reasoningLevels = levels("low,medium,high,xhigh,max"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        removeParams = listOf("temperature"),
        active = true
    ),
    "claude-fable-5" to ModelDefinition(
        id = "claude-fable-5",
        name = "Claude Fable 5",
        provider = "anthropic",
        description = "Claude Fable 5 — 1M context model with reasoning and agentic coding",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 10.00,
        costPer1MOutput = 50.00,
        costPer1MCachedInput = 1.0,
        supportsVision = true,
        supportsReasoning = true,
        reasoningLevels = levels("low,medium,high,xhigh,max"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        removeParams = listOf("temperature"),
        active = true
    ),
    // Thinking is always on and cannot be disabled; API default effort is medium. Cache reads are billed at 5% of input.
    "claude-sonnet-5-6" to ModelDefinition(
        id = "claude-sonnet-5-6",
        name = "Claude Sonnet 5.6",
        provider = "anthropic",
        description = "Claude Sonnet 5.6, best mix of speed and intelligence, 1M context with always-on adaptive thinking",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 2.00,
        costPer1MOutput = 10.00,
        costPer1MCachedInput = 0.1,
        supportsVision = true,
        supportsReasoning = false,
        reasoningLevels = levels("low,medium,high,xhigh,max"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        removeParams = listOf("temperature"),
        active = true
    ),
    // Thinks by default at high effort; thinking OFF maps to the lowest effort.
    "claude-sonnet-5-5" to ModelDefinition(
        id = "claude-sonnet-5-5",
        name = "Claude Sonnet 5.5",
        provider = "anthropic",
        description = "Claude Sonnet 5.5, fast Sonnet tier with 1M context and adaptive thinking",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 2.00,
        costPer1MOutput = 10.00,
        costPer1MCachedInput = 0.1,
        supportsVision = true,
        supportsReasoning = false,
        reasoningLevels = levels("low,medium,high,xhigh,max"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        removeParams = listOf("temperature"),
        active = true
    ),
    // Thinks by default at high effort; thinking OFF maps to the lowest effort.
    "claude-sonnet-5" to ModelDefinition(
        id = "claude-sonnet-5",
        name = "Claude Sonnet 5",
        provider = "anthropic",
        description = "Best balance of speed and intelligence in the Sonnet tier, near-Opus coding and agentic quality, 1M context with adaptive thinking",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 2.00,
        costPer1MOutput = 10.00,
        costPer1MCachedInput = 0.2,
        supportsVision = true,
        supportsReasoning = false,
        reasoningLevels = levels("none,low,medium,high,xhigh,max"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        removeParams = listOf("temperature"),
        active = true
    ),
    "claude-mythos-5" to ModelDefinition(
        id = "claude-mythos-5",
        name = "Claude Mythos 5",
        provider = "anthropic",
        description = "Same capabilities as Fable 5, available via Project Glasswing, 1M context with reasoning and agentic coding",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 10.00,
        costPer1MOutput = 50.00,
        costPer1MCachedInput = 1.0,
        supportsVision = true,
        supportsReasoning = true,
        reasoningLevels = levels("low,medium,high,xhigh,max"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        removeParams = listOf("temperature"),
        active = true
    ),
    "claude-opus-4-7" to ModelDefinition(
        id = "claude-opus-4-7",
        name = "Claude Opus 4.7",
        provider = "anthropic",
        description = "Most capable Claude model for complex reasoning and agentic coding, 1M context with adaptive thinking",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 5.00,
        costPer1MOutput = 25.00,
        costPer1MCachedInput = 0.5,
        supportsVision = true,
        supportsReasoning = false,
        reasoningLevels = levels("none,low,medium,high,xhigh,max"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        removeParams = listOf("temperature"),
        active = true
    ),

    "anthropic.claude-opus-4-7" to ModelDefinition(
        id = "anthropic.claude-opus-4-7",
        name = "Claude Opus 4.7 (Bedrock)",
        provider = "anthropic",
        description = "AWS Bedrock alias for Claude Opus 4.7 (research preview on Bedrock)",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 5.00,
        costPer1MOutput = 25.00,
        costPer1MCachedInput = 0.5,
        supportsVision = true,
        supportsReasoning = false,
        reasoningLevels = levels("none,low,medium,high,xhigh,max"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        removeParams = listOf("temperature"),
        active = true
    ),

    "anthropic.claude-opus-4-6-v1" to ModelDefinition(
        id = "anthropic.claude-opus-4-6-v1",
        name = "Claude Opus 4.6",
        provider = "anthropic",
        description = "Premium Claude Opus 4.6 model with maximum intelligence and vision support",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 200_000,
        maxOutputTokens = 64_000,
        costPer1MInput = 5.00,
        costPer1MOutput = 25.00,
        costPer1MCachedInput = 0.5,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        active = true
    ),

    "claude-opus-4-6" to ModelDefinition(
        id = "claude-opus-4-6",
        name = "Claude Opus 4.6",
        provider = "anthropic",
        description = "Premium Claude Opus 4.5 model with maximum intelligence and vision support",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 5.00,
        costPer1MOutput = 25.00,
        costPer1MCachedInput = 0.5,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        active = true
    ),
    "claude-opus-4-5-20251101" to ModelDefinition(
        id = "claude-opus-4-5-20251101",
        name = "Claude Opus 4.5",
        provider = "anthropic",
        description = "Premium Claude Opus 4.5 model with maximum intelligence and vision support",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 200_000,
        maxOutputTokens = 64_000,
        costPer1MInput = 5.00,
        costPer1MOutput = 25.00,
        costPer1MCachedInput = 0.5,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        active = true
    ),

    "claude-opus-4-5" to ModelDefinition(
        id = "claude-opus-4-5",
        name = "Claude Opus 4.5",
        provider = "anthropic",
        description = "Premium Claude Opus 4.5 model with maximum intelligence and vision support",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 200_000,
        maxOutputTokens = 64_000,
        costPer1MInput = 5.00,
        costPer1MOutput = 25.00,
        costPer1MCachedInput = 0.5,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        active = true
    ),

    "claude-opus-4-1-20250805" to ModelDefinition(
        id = "claude-opus-4-1-20250805",
        name = "Claude Opus 4.1",
        provider = "anthropic",
        description = "Legacy Claude Opus 4.1 model with extended thinking",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 200_000,
        maxOutputTokens = 32_000,
        costPer1MInput = 15.00,
        costPer1MOutput = 75.00,
        costPer1MCachedInput = 1.5,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        active = true
    ),

    "claude-opus-4-1" to ModelDefinition(
        id = "claude-opus-4-1",
        name = "Claude Opus 4.1",
        provider = "anthropic",
        description = "Legacy Claude Opus 4.1 model with extended thinking",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 200_000,
        maxOutputTokens = 32_000,
        costPer1MInput = 15.00,
        costPer1MOutput = 75.00,
        costPer1MCachedInput = 1.5,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        active = true
    ),

    "claude-opus-4-20250514" to ModelDefinition(
        id = "claude-opus-4-20250514",
        name = "Claude Opus 4",
        provider = "anthropic",
        description = "Legacy Claude Opus 4 model with extended thinking",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 200_000,
        maxOutputTokens = 32_000,
        costPer1MInput = 15.00,
        costPer1MOutput = 75.00,
        costPer1MCachedInput = 1.5,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        active = true
    ),

    "claude-opus-4-0" to ModelDefinition(
        id = "claude-opus-4-0",
        name = "Claude Opus 4",
        provider = "anthropic",
        description = "Legacy Claude Opus 4 model with extended thinking",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 200_000,
        maxOutputTokens = 32_000,
        costPer1MInput = 15.00,
        costPer1MOutput = 75.00,
        costPer1MCachedInput = 1.5,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        active = true
    ),

    // Haiku models (cost-effective)
    "claude-haiku-4-5-20251001" to ModelDefinition(
        id = "claude-haiku-4-5-20251001",
        name = "Claude Haiku 4.5",
        provider = "anthropic",
        description = "Fastest Claude Haiku 4.5 model with near-frontier intelligence",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 200_000,
        maxOutputTokens = 64_000,
        costPer1MInput = 1.00,
        costPer1MOutput = 5.00,
        costPer1MCachedInput = 0.1,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        active = true
    ),

    // Haiku 5.5 (models.dev, 2026-11-20): thinks by default at medium effort; thinking OFF maps to the lowest effort.
    // Above 100K input tokens Anthropic bills 5x; these are the short-context prices.
    "claude-haiku-5-5" to ModelDefinition(
        id = "claude-haiku-5-5",
        name = "Claude Haiku 5.5",
        provider = "anthropic",
        description = "Fast Claude Haiku 5.5 for responsive assistance, classification and lightweight agents, 1M context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 1_000_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 0.10,
        costPer1MOutput = 0.50,
        costPer1MCachedInput = 0.01,
        supportsVision = true,
        supportsReasoning = false,
        reasoningLevels = levels("none,low,medium,high,xhigh,max"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        removeParams = listOf("temperature"),
        active = true
    ),

    "claude-haiku-4-5" to ModelDefinition(
        id = "claude-haiku-4-5",
        name = "Claude Haiku 4.5",
        provider = "anthropic",
        description = "Fastest Claude Haiku 4.5 model with near-frontier intelligence",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 200_000,
        maxOutputTokens = 64_000,
        costPer1MInput = 1.00,
        costPer1MOutput = 5.00,
        costPer1MCachedInput = 0.1,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        active = true
    ),

    "claude-3-5-haiku-20241022" to ModelDefinition(
        id = "claude-3-5-haiku-20241022",
        name = "Claude 3.5 Haiku",
        provider = "anthropic",
        description = "Legacy Claude 3.5 Haiku model for everyday tasks",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 200_000,
        maxOutputTokens = 8_192,
        costPer1MInput = 0.80,
        costPer1MOutput = 4.00,
        costPer1MCachedInput = 0.08,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        active = true
    ),

    "claude-3-5-haiku-latest" to ModelDefinition(
        id = "claude-3-5-haiku-latest",
        name = "Claude 3.5 Haiku (Latest)",
        provider = "anthropic",
        description = "Legacy Claude 3.5 Haiku latest alias",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 200_000,
        maxOutputTokens = 8_192,
        costPer1MInput = 0.80,
        costPer1MOutput = 4.00,
        costPer1MCachedInput = 0.08,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        active = true
    ),

    "claude-3-haiku-20240307" to ModelDefinition(
        id = "claude-3-haiku-20240307",
        name = "Claude 3 Haiku",
        provider = "anthropic",
        description = "Classic fast and affordable Claude model",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 200_000,
        maxOutputTokens = 4_096,
        costPer1MInput = 0.25,
        costPer1MOutput = 1.25,
        costPer1MCachedInput = 0.025,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        active = true
    )
)

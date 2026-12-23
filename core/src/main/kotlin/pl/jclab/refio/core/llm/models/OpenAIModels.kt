package pl.jclab.refio.core.llm.models

import pl.jclab.refio.core.llm.ApiEndpointType
import pl.jclab.refio.core.llm.ApiFormat
import pl.jclab.refio.core.llm.ModelCapability
import pl.jclab.refio.core.llm.ModelDefinition
import pl.jclab.refio.core.llm.ModelType
import pl.jclab.refio.core.llm.levels

/**
 * OpenAI Models Registry
 *
 * Updated: 2025-12-08
 * Source: https://platform.openai.com/docs/models
 */
internal val OPENAI_MODELS = mapOf(

    // GPT 6.3 (developers.openai.com, 2026-12-23). Same long-context surcharge as GPT 6.2 below.
    "gpt-6.3-astra" to ModelDefinition(
        id = "gpt-6.3-astra",
        name = "GPT-6.3 Astra",
        provider = "openai",
        description = "Flagship GPT-6.3 reasoning model for complex coding, visual design and research",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION,
        ),
        modelType = ModelType.TEXT,
        maxContext = 1_050_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 8.00,
        costPer1MOutput = 40.00,
        costPer1MCachedInput = 0.4,
        supportsVision = true,
        supportsReasoning = true,
        reasoningLevels = levels("low,medium,high,xhigh,max"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        reasoningTokensMultiplier = 2.5,
        endpointType = ApiEndpointType.RESPONSES,
        apiFormat = ApiFormat.RESPONSES,
        paramMappings = mapOf(
            "max_tokens" to "max_output_tokens"
        ),
        removeParams = listOf(
            "frequency_penalty",
            "presence_penalty",
            "top_p",
            "temperature"
        ),
        active = true
    ),

    //
    // GPT 6.2 and 6.1 Terra (models.dev, 2026-11-20)
    // Short-context prices; above 272K input tokens OpenAI bills about 2x input and 1.5x output.
    //
    "gpt-6.2-astra" to ModelDefinition(
        id = "gpt-6.2-astra",
        name = "GPT-6.2 Astra",
        provider = "openai",
        description = "Frontier GPT-6.2 reasoning model for coding, computer use and professional work",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION,
        ),
        modelType = ModelType.TEXT,
        maxContext = 1_050_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 8.00,
        costPer1MOutput = 40.00,
        costPer1MCachedInput = 0.4,
        supportsVision = true,
        supportsReasoning = true,
        reasoningLevels = levels("low,medium,high,xhigh,max"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        reasoningTokensMultiplier = 2.5,
        endpointType = ApiEndpointType.RESPONSES,
        apiFormat = ApiFormat.RESPONSES,
        paramMappings = mapOf(
            "max_tokens" to "max_output_tokens"
        ),
        removeParams = listOf(
            "frequency_penalty",
            "presence_penalty",
            "top_p",
            "temperature"
        ),
        active = true
    ),
    "gpt-6.2-sol" to ModelDefinition(
        id = "gpt-6.2-sol",
        name = "GPT-6.2 Sol",
        provider = "openai",
        description = "Efficient GPT-6.2 reasoning model for everyday work, multistep agentic workflows and coding",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION,
        ),
        modelType = ModelType.TEXT,
        maxContext = 1_050_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 2.00,
        costPer1MOutput = 10.00,
        costPer1MCachedInput = 0.1,
        supportsVision = true,
        supportsReasoning = true,
        reasoningLevels = levels("low,medium,high,xhigh,max"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        reasoningTokensMultiplier = 2.5,
        endpointType = ApiEndpointType.RESPONSES,
        apiFormat = ApiFormat.RESPONSES,
        paramMappings = mapOf(
            "max_tokens" to "max_output_tokens"
        ),
        removeParams = listOf(
            "frequency_penalty",
            "presence_penalty",
            "top_p",
            "temperature"
        ),
        active = true
    ),
    "gpt-6.1-terra" to ModelDefinition(
        id = "gpt-6.1-terra",
        name = "GPT-6.1 Terra",
        provider = "openai",
        description = "Fast, efficient GPT-6.1 model for visual reasoning, precise computer use and natural writing",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION,
        ),
        modelType = ModelType.TEXT,
        maxContext = 1_050_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 1.00,
        costPer1MOutput = 5.00,
        costPer1MCachedInput = 0.05,
        supportsVision = true,
        supportsReasoning = true,
        reasoningLevels = levels("none,low,medium,high,xhigh,max"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        reasoningTokensMultiplier = 2.5,
        endpointType = ApiEndpointType.RESPONSES,
        apiFormat = ApiFormat.RESPONSES,
        paramMappings = mapOf(
            "max_tokens" to "max_output_tokens"
        ),
        removeParams = listOf(
            "frequency_penalty",
            "presence_penalty",
            "top_p",
            "temperature"
        ),
        active = true
    ),

    //
    // GPT 6.1 (developers.openai.com/api/docs/models/gpt-6.1-sol, 2026-09-30)
    // Sol is the only 6.1 variant the API serves; Astra and Luna stay on 6.
    //
    "gpt-6.1-sol" to ModelDefinition(
        id = "gpt-6.1-sol",
        name = "GPT-6.1 Sol",
        provider = "openai",
        description = "Near-Astra quality for complex coding and agentic work at Sol pricing",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION,
        ),
        modelType = ModelType.TEXT,
        maxContext = 1_050_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 2.00,
        costPer1MOutput = 10.00,
        costPer1MCachedInput = 0.1,
        supportsVision = true,
        supportsReasoning = true,
        reasoningLevels = levels("low,medium,high,xhigh,max"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        reasoningTokensMultiplier = 2.5,
        endpointType = ApiEndpointType.RESPONSES,
        apiFormat = ApiFormat.RESPONSES,
        paramMappings = mapOf(
            "max_tokens" to "max_output_tokens"
        ),
        removeParams = listOf(
            "frequency_penalty",
            "presence_penalty",
            "top_p",
            "temperature"
        ),
        active = true
    ),

    //
    // GPT 6 (developers.openai.com/api/docs/pricing, 2026-09-27)
    // Short-context prices; above 272K input tokens OpenAI bills 2x input and 1.5x output.
    //
    "gpt-6-astra" to ModelDefinition(
        id = "gpt-6-astra",
        name = "GPT-6 Astra",
        provider = "openai",
        description = "Most capable GPT-6 model for the hardest end-to-end work",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION,
        ),
        modelType = ModelType.TEXT,
        maxContext = 1_050_000,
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
        reasoningTokensMultiplier = 2.5,
        endpointType = ApiEndpointType.RESPONSES,
        apiFormat = ApiFormat.RESPONSES,
        paramMappings = mapOf(
            "max_tokens" to "max_output_tokens"
        ),
        removeParams = listOf(
            "frequency_penalty",
            "presence_penalty",
            "top_p",
            "temperature"
        ),
        active = true
    ),
    "gpt-6-sol" to ModelDefinition(
        id = "gpt-6-sol",
        name = "GPT-6 Sol",
        provider = "openai",
        description = "GPT-6 model built for complex coding and agentic workflows",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION,
        ),
        modelType = ModelType.TEXT,
        maxContext = 1_050_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 2.00,
        costPer1MOutput = 10.00,
        costPer1MCachedInput = 0.2,
        supportsVision = true,
        supportsReasoning = true,
        reasoningLevels = levels("none,low,medium,high,xhigh,max"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        reasoningTokensMultiplier = 2.5,
        endpointType = ApiEndpointType.RESPONSES,
        apiFormat = ApiFormat.RESPONSES,
        paramMappings = mapOf(
            "max_tokens" to "max_output_tokens"
        ),
        removeParams = listOf(
            "frequency_penalty",
            "presence_penalty",
            "top_p",
            "temperature"
        ),
        active = true
    ),
    "gpt-6-luna" to ModelDefinition(
        id = "gpt-6-luna",
        name = "GPT-6 Luna",
        provider = "openai",
        description = "Cost-efficient GPT-6 model for fast, high-volume workloads",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION,
            // The only model behind OpenAI's /v1/decisions (input billed at the same rate, output free).
            ModelCapability.DECISION,
        ),
        modelType = ModelType.TEXT,
        maxContext = 1_050_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 0.10,
        costPer1MOutput = 0.50,
        costPer1MCachedInput = 0.01,
        supportsVision = true,
        supportsReasoning = true,
        reasoningLevels = levels("none,low,medium,high,xhigh,max"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        reasoningTokensMultiplier = 2.5,
        endpointType = ApiEndpointType.RESPONSES,
        apiFormat = ApiFormat.RESPONSES,
        paramMappings = mapOf(
            "max_tokens" to "max_output_tokens"
        ),
        removeParams = listOf(
            "frequency_penalty",
            "presence_penalty",
            "top_p",
            "temperature"
        ),
        active = true
    ),

    //
    // GPT 5.6 (models.dev)
    //
    "gpt-5.6" to ModelDefinition(
        id = "gpt-5.6",
        name = "GPT-5.6",
        provider = "openai",
        description = "Frontier GPT-5.6 model for complex professional work, coding, and agentic workflows",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION,
        ),
        modelType = ModelType.TEXT,
        maxContext = 1_050_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 5.00,
        costPer1MOutput = 30.00,
        costPer1MCachedInput = 0.5,
        supportsVision = true,
        supportsReasoning = true,
        reasoningLevels = levels("none,low,medium,high,xhigh,max"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        reasoningTokensMultiplier = 2.5,
        endpointType = ApiEndpointType.RESPONSES,
        apiFormat = ApiFormat.RESPONSES,
        paramMappings = mapOf(
            "max_tokens" to "max_output_tokens"
        ),
        removeParams = listOf(
            "frequency_penalty",
            "presence_penalty",
            "top_p",
            "temperature"
        ),
        active = true
    ),
    "gpt-5.6-sol" to ModelDefinition(
        id = "gpt-5.6-sol",
        name = "GPT-5.6 Sol",
        provider = "openai",
        description = "Frontier GPT-5.6 model for complex professional work, coding, and agentic workflows",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION,
        ),
        modelType = ModelType.TEXT,
        maxContext = 1_050_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 4.00,
        costPer1MOutput = 20.00,
        costPer1MCachedInput = 0.4,
        supportsVision = true,
        supportsReasoning = true,
        reasoningLevels = levels("none,low,medium,high,xhigh,max"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        reasoningTokensMultiplier = 2.5,
        endpointType = ApiEndpointType.RESPONSES,
        apiFormat = ApiFormat.RESPONSES,
        paramMappings = mapOf(
            "max_tokens" to "max_output_tokens"
        ),
        removeParams = listOf(
            "frequency_penalty",
            "presence_penalty",
            "top_p",
            "temperature"
        ),
        active = true
    ),
    "gpt-5.6-terra" to ModelDefinition(
        id = "gpt-5.6-terra",
        name = "GPT-5.6 Terra",
        provider = "openai",
        description = "Balanced GPT-5.6 model for capable, cost-efficient everyday work",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION,
        ),
        modelType = ModelType.TEXT,
        maxContext = 1_050_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 2.00,
        costPer1MOutput = 12.00,
        costPer1MCachedInput = 0.2,
        supportsVision = true,
        supportsReasoning = true,
        reasoningLevels = levels("none,low,medium,high,xhigh,max"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        reasoningTokensMultiplier = 2.5,
        endpointType = ApiEndpointType.RESPONSES,
        apiFormat = ApiFormat.RESPONSES,
        paramMappings = mapOf(
            "max_tokens" to "max_output_tokens"
        ),
        removeParams = listOf(
            "frequency_penalty",
            "presence_penalty",
            "top_p",
            "temperature"
        ),
        active = true
    ),
    "gpt-5.6-luna" to ModelDefinition(
        id = "gpt-5.6-luna",
        name = "GPT-5.6 Luna",
        provider = "openai",
        description = "Cost-efficient GPT-5.6 model for fast, high-volume workloads",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION,
        ),
        modelType = ModelType.TEXT,
        maxContext = 1_050_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 0.20,
        costPer1MOutput = 1.20,
        costPer1MCachedInput = 0.02,
        supportsVision = true,
        supportsReasoning = true,
        reasoningLevels = levels("none,low,medium,high,xhigh,max"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        reasoningTokensMultiplier = 2.5,
        endpointType = ApiEndpointType.RESPONSES,
        apiFormat = ApiFormat.RESPONSES,
        paramMappings = mapOf(
            "max_tokens" to "max_output_tokens"
        ),
        removeParams = listOf(
            "frequency_penalty",
            "presence_penalty",
            "top_p",
            "temperature"
        ),
        active = true
    ),
    //
    // GPT 5.5
    //
    "gpt-5.5" to ModelDefinition(
        id = "gpt-5.5",
        name = "GPT-5.5",
        provider = "openai",
        description = "Best intelligence at scale for agentic, coding, and professional workflows",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION,
        ),
        modelType = ModelType.TEXT,
        maxContext = 1_050_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 5.00,
        costPer1MOutput = 30.00,
        costPer1MCachedInput = 0.5,
        supportsVision = true,
        supportsReasoning = true,
        reasoningLevels = levels("none,low,medium,high,xhigh"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        reasoningTokensMultiplier = 2.5,
        endpointType = ApiEndpointType.CHAT_COMPLETIONS,
        apiFormat = ApiFormat.CHAT_COMPLETIONS,
        paramMappings = mapOf(
            "max_tokens" to "max_completion_tokens"
        ),
        removeParams = listOf(
            "temperature"
        ),
        active = true
    ),
    //
    // GPT 5.5 Pro (models.dev)
    //
    "gpt-5.5-pro" to ModelDefinition(
        id = "gpt-5.5-pro",
        name = "GPT-5.5 Pro",
        provider = "openai",
        description = "Highest-compute GPT-5.5 tier for the hardest agentic, coding, and reasoning tasks",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION,
        ),
        modelType = ModelType.TEXT,
        maxContext = 1_050_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 30.00,
        costPer1MOutput = 180.00,
        supportsVision = true,
        supportsReasoning = true,
        reasoningLevels = levels("medium,high,xhigh"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        reasoningTokensMultiplier = 2.5,
        endpointType = ApiEndpointType.CHAT_COMPLETIONS,
        apiFormat = ApiFormat.CHAT_COMPLETIONS,
        paramMappings = mapOf(
            "max_tokens" to "max_completion_tokens"
        ),
        removeParams = listOf(
            "temperature"
        ),
        active = true
    ),
    //
    // GPT 5.4 Pro (models.dev)
    //
    "gpt-5.4-pro" to ModelDefinition(
        id = "gpt-5.4-pro",
        name = "GPT-5.4 Pro",
        provider = "openai",
        description = "Highest-compute GPT-5.4 tier for the hardest agentic, coding, and reasoning tasks",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION,
        ),
        modelType = ModelType.TEXT,
        maxContext = 1_050_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 30.00,
        costPer1MOutput = 180.00,
        supportsVision = true,
        supportsReasoning = true,
        reasoningLevels = levels("medium,high,xhigh"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        reasoningTokensMultiplier = 2.5,
        endpointType = ApiEndpointType.CHAT_COMPLETIONS,
        apiFormat = ApiFormat.CHAT_COMPLETIONS,
        paramMappings = mapOf(
            "max_tokens" to "max_completion_tokens"
        ),
        removeParams = listOf(
            "temperature"
        ),
        active = true
    ),
    //
    // GPT 5.3 Codex Spark (models.dev)
    //
    "gpt-5.3-codex-spark" to ModelDefinition(
        id = "gpt-5.3-codex-spark",
        name = "GPT-5.3 Codex Spark",
        provider = "openai",
        description = "Lightweight low-latency agentic coding model in the GPT-5.3 Codex family",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = 32_000,
        costPer1MInput = 1.75,
        costPer1MOutput = 14.00,
        supportsVision = true,
        supportsReasoning = true,
        reasoningLevels = levels("low,medium,high,xhigh"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        reasoningTokensMultiplier = 2.5,
        endpointType = ApiEndpointType.RESPONSES,
        apiFormat = ApiFormat.RESPONSES,
        paramMappings = mapOf(
            "max_tokens" to "max_output_tokens"
        ),
        removeParams = listOf(
            "frequency_penalty",
            "presence_penalty",
            "top_p",
            "temperature"
        ),
        active = true
    ),
    //
    // GPT 5.2 Pro (models.dev)
    //
    "gpt-5.2-pro" to ModelDefinition(
        id = "gpt-5.2-pro",
        name = "GPT-5.2 Pro",
        provider = "openai",
        description = "Highest-compute GPT-5.2 tier for the hardest agentic, coding, and reasoning tasks",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION,
        ),
        modelType = ModelType.TEXT,
        maxContext = 400_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 21.00,
        costPer1MOutput = 168.00,
        supportsVision = true,
        supportsReasoning = true,
        reasoningLevels = levels("medium,high,xhigh"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        reasoningTokensMultiplier = 2.5,
        endpointType = ApiEndpointType.CHAT_COMPLETIONS,
        apiFormat = ApiFormat.CHAT_COMPLETIONS,
        paramMappings = mapOf(
            "max_tokens" to "max_completion_tokens"
        ),
        removeParams = listOf(
            "temperature"
        ),
        active = true
    ),
    //
    // GPT 5 Pro (models.dev)
    //
    "gpt-5-pro" to ModelDefinition(
        id = "gpt-5-pro",
        name = "GPT-5 Pro",
        provider = "openai",
        description = "Highest-compute GPT-5 tier for the hardest agentic, coding, and reasoning tasks",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION,
        ),
        modelType = ModelType.TEXT,
        maxContext = 400_000,
        maxOutputTokens = 272_000,
        costPer1MInput = 15.00,
        costPer1MOutput = 120.00,
        supportsVision = true,
        supportsReasoning = true,
        reasoningLevels = levels("high"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        reasoningTokensMultiplier = 2.5,
        endpointType = ApiEndpointType.CHAT_COMPLETIONS,
        apiFormat = ApiFormat.CHAT_COMPLETIONS,
        paramMappings = mapOf(
            "max_tokens" to "max_completion_tokens"
        ),
        removeParams = listOf(
            "temperature"
        ),
        active = true
    ),
    //
    // GPT 5 Codex (models.dev)
    //
    "gpt-5-codex" to ModelDefinition(
        id = "gpt-5-codex",
        name = "GPT-5 Codex",
        provider = "openai",
        description = "Agentic coding model in the GPT-5 family",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.TEXT,
        maxContext = 400_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 1.25,
        costPer1MOutput = 10.00,
        supportsVision = true,
        supportsReasoning = true,
        reasoningLevels = levels("low,medium,high"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        reasoningTokensMultiplier = 2.5,
        endpointType = ApiEndpointType.RESPONSES,
        apiFormat = ApiFormat.RESPONSES,
        paramMappings = mapOf(
            "max_tokens" to "max_output_tokens"
        ),
        removeParams = listOf(
            "frequency_penalty",
            "presence_penalty",
            "top_p",
            "temperature"
        ),
        active = true
    ),
    //
    // GPT 5.4
    //
    "gpt-5.4" to ModelDefinition(
        id = "gpt-5.4",
        name = "GPT-5.4",
        provider = "openai",
        description = "Best intelligence at scale for agentic, coding, and professional workflows",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION,
        ),
        modelType = ModelType.TEXT,
        maxContext = 1_050_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 2.50,
        costPer1MOutput = 15.00,
        costPer1MCachedInput = 0.25,
        supportsVision = true,
        supportsReasoning = true,
        reasoningLevels = levels("none,low,medium,high,xhigh"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        reasoningTokensMultiplier = 2.5,
        endpointType = ApiEndpointType.CHAT_COMPLETIONS,
        apiFormat = ApiFormat.CHAT_COMPLETIONS,
        paramMappings = mapOf(
            "max_tokens" to "max_completion_tokens"
        ),
        removeParams = listOf(
            "temperature"
        ),
        active = true
    ),
    "gpt-5.4-mini" to ModelDefinition(
        id = "gpt-5.4-mini",
        name = "GPT-5.4 Mini",
        provider = "openai",
        description = "Balanced GPT-5.4 tier for general tasks",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION,
        ),
        modelType = ModelType.TEXT,
        maxContext = 400_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 0.75,
        costPer1MOutput = 4.50,
        costPer1MCachedInput = 0.075,
        supportsVision = false,
        supportsReasoning = true,
        reasoningLevels = levels("none,low,medium,high,xhigh"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        paramMappings = mapOf(
            "max_tokens" to "max_completion_tokens"
        ),
        removeParams = listOf(
            "frequency_penalty",
            "presence_penalty",
            "top_p",
            "temperature"
        ),
        active = true
    ),
    "gpt-5.4-nano" to ModelDefinition(
        id = "gpt-5.4-nano",
        name = "GPT-5.4 Nano",
        provider = "openai",
        description = "Ultra cost-effective model for simple tasks",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION,
        ),
        modelType = ModelType.TEXT,
        maxContext = 400_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 0.20,
        costPer1MOutput = 1.25,
        costPer1MCachedInput = 0.02,
        supportsVision = false,
        supportsReasoning = true,
        reasoningLevels = levels("none,low,medium,high,xhigh"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        paramMappings = mapOf(
            "max_tokens" to "max_completion_tokens"
        ),
        removeParams = listOf(
            "frequency_penalty",
            "presence_penalty",
            "top_p",
            "temperature"
        ),
        active = true
    ),

    //
    // GPT 5.2
    //
    "gpt-5.2" to ModelDefinition(
        id = "gpt-5.2",
        name = "GPT-5.2",
        provider = "openai",
        description = "GPT-5.2 general model",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION,
        ),
        modelType = ModelType.TEXT,
        maxContext = 400_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 1.75,
        costPer1MOutput = 14.00,
        supportsVision = true,
        supportsReasoning = true,
        reasoningLevels = levels("none,low,medium,high,xhigh"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        reasoningTokensMultiplier = 2.5,
        endpointType = ApiEndpointType.CHAT_COMPLETIONS,
        apiFormat = ApiFormat.CHAT_COMPLETIONS,
        paramMappings = mapOf(
            "max_tokens" to "max_completion_tokens"
        ),
        removeParams = listOf(
            "temperature"
        ),
        active = true
    ),

    //
    // GPT 5.3 codex
    //
    "gpt-5.3-codex" to ModelDefinition(
        id = "gpt-5.3-codex",
        name = "GPT-5.3 Codex",
        provider = "openai",
        description = "The most capable agentic coding model to date",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.TEXT,
        maxContext = 400_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 1.75,
        costPer1MOutput = 14.00,
        supportsVision = true,
        supportsReasoning = true,
        reasoningLevels = levels("none,low,medium,high,xhigh"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        reasoningTokensMultiplier = 2.5,
        endpointType = ApiEndpointType.RESPONSES,
        apiFormat = ApiFormat.RESPONSES,
        paramMappings = mapOf(
            "max_tokens" to "max_output_tokens"
        ),
        removeParams = listOf(
            "frequency_penalty",
            "presence_penalty",
            "top_p",
            "temperature"
        ),
        active = true
    ),

    //
    // GPT 5.2 codex
    //
    "gpt-5.2-codex" to ModelDefinition(
        id = "gpt-5.2-codex",
        name = "GPT-5.2 Codex",
        provider = "openai",
        description = "GPT-5.2 Codex full variant",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.TEXT,
        maxContext = 400_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 1.25,
        costPer1MOutput = 10.00,
        supportsVision = true,
        supportsReasoning = true,
        reasoningLevels = levels("low,medium,high,xhigh"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        reasoningTokensMultiplier = 2.5,
        endpointType = ApiEndpointType.RESPONSES,
        apiFormat = ApiFormat.RESPONSES,
        paramMappings = mapOf(
            "max_tokens" to "max_output_tokens"
        ),
        removeParams = listOf(
            "frequency_penalty",
            "presence_penalty",
            "top_p",
            "temperature"
        ),
        active = true
    ),
    "gpt-5.2-codex-max" to ModelDefinition(
        id = "gpt-5.2-codex-max",
        name = "GPT-5.2 Codex MAX",
        provider = "openai",
        description = "GPT-5.2 Codex MAX variant",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = 32_768,
        costPer1MInput = 1.25,
        costPer1MOutput = 10.00,
        supportsVision = true,
        supportsReasoning = true,
        reasoningLevels = levels("low,medium,high,xhigh"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        reasoningTokensMultiplier = 2.5,
        endpointType = ApiEndpointType.RESPONSES,
        apiFormat = ApiFormat.RESPONSES,
        paramMappings = mapOf(
            "max_tokens" to "max_output_tokens"
        ),
        removeParams = listOf(
            "frequency_penalty",
            "presence_penalty",
            "top_p",
            "temperature"
        ),
        active = true
    ),
    "gpt-5.2-codex-mini" to ModelDefinition(
        id = "gpt-5.2-codex-mini",
        name = "GPT-5.2 Codex Mini",
        provider = "openai",
        description = "Specialized code generation model with built-in reasoning and extended context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.VISION,
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = 32_768,
        costPer1MInput = 0.25,
        costPer1MOutput = 2.00,
        supportsVision = true,
        supportsReasoning = true,
        reasoningLevels = levels("low,medium,high"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        reasoningTokensMultiplier = 2.5,
        endpointType = ApiEndpointType.RESPONSES,
        apiFormat = ApiFormat.RESPONSES,
        paramMappings = mapOf(
            "max_tokens" to "max_output_tokens"
        ),
        defaultParams = mapOf(
            "reasoning" to mapOf(
                "effort" to "medium",
            )
        ),
        removeParams = listOf(
            "frequency_penalty",
            "presence_penalty",
            "top_p",
            "temperature"
        ),
        active = true
    ),

    //
    // GPT 5.1
    //
    "gpt-5.1" to ModelDefinition(
        id = "gpt-5.1",
        name = "GPT-5.1",
        provider = "openai",
        description = "GPT-5.1 general model",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION,
        ),
        modelType = ModelType.TEXT,
        maxContext = 400_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 1.25,
        costPer1MOutput = 10.00,
        supportsVision = true,
        supportsReasoning = true,
        reasoningLevels = levels("none,low,medium,high"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        reasoningTokensMultiplier = 2.5,
        endpointType = ApiEndpointType.CHAT_COMPLETIONS,
        apiFormat = ApiFormat.CHAT_COMPLETIONS,
        paramMappings = mapOf(
            "max_tokens" to "max_completion_tokens"
        ),
        removeParams = listOf(
            "temperature"
        ),
        active = true
    ),

    //
    // GPT 5
    //
    "gpt-5" to ModelDefinition(
        id = "gpt-5",
        name = "GPT-5",
        provider = "openai",
        description = "GPT-5 general model",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION,
        ),
        modelType = ModelType.TEXT,
        maxContext = 400_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 1.25,
        costPer1MOutput = 10.00,
        supportsVision = true,
        supportsReasoning = true,
        reasoningLevels = levels("minimal,low,medium,high"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        reasoningTokensMultiplier = 2.5,
        endpointType = ApiEndpointType.CHAT_COMPLETIONS,
        apiFormat = ApiFormat.CHAT_COMPLETIONS,
        paramMappings = mapOf(
            "max_tokens" to "max_completion_tokens"
        ),
        removeParams = listOf(
            "temperature"
        ),
        active = true
    ),
    "gpt-5-mini" to ModelDefinition(
        id = "gpt-5-mini",
        name = "GPT-5 Mini",
        provider = "openai",
        description = "Balanced performance and cost for general tasks",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION,
        ),
        modelType = ModelType.TEXT,
        maxContext = 400_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 0.25,
        costPer1MOutput = 2.00,
        supportsVision = false,
        supportsReasoning = true,
        reasoningLevels = levels("minimal,low,medium,high"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        paramMappings = mapOf(
            "max_tokens" to "max_completion_tokens"
        ),
        removeParams = listOf(
            "frequency_penalty",
            "presence_penalty",
            "top_p",
            "temperature"
        ),
        active = true
    ),
    "gpt-5-nano" to ModelDefinition(
        id = "gpt-5-nano",
        name = "GPT-5 Nano",
        provider = "openai",
        description = "Ultra cost-effective model for simple tasks",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.VISION,
        ),
        modelType = ModelType.TEXT,
        maxContext = 400_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 0.05,
        costPer1MOutput = 0.40,
        supportsVision = false,
        supportsReasoning = true,
        reasoningLevels = levels("minimal,low,medium,high"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        paramMappings = mapOf(
            "max_tokens" to "max_completion_tokens"
        ),
        removeParams = listOf(
            "frequency_penalty",
            "presence_penalty",
            "top_p",
            "temperature"
        ),
        active = true
    ),

    //
    // GPT 5.1 codex
    //
    "gpt-5.1-codex" to ModelDefinition(
        id = "gpt-5.1-codex",
        name = "GPT-5.1 Codex",
        provider = "openai",
        description = "GPT-5.1 Codex full variant",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.TEXT,
        maxContext = 400_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 1.25,
        costPer1MOutput = 10.00,
        supportsVision = true,
        supportsReasoning = true,
        reasoningLevels = levels("low,medium,high"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        reasoningTokensMultiplier = 2.5,
        endpointType = ApiEndpointType.RESPONSES,
        apiFormat = ApiFormat.RESPONSES,
        paramMappings = mapOf(
            "max_tokens" to "max_output_tokens"
        ),
        removeParams = listOf(
            "frequency_penalty",
            "presence_penalty",
            "top_p",
            "temperature"
        ),
        active = true
    ),
    "gpt-5.1-codex-max" to ModelDefinition(
        id = "gpt-5.1-codex-max",
        name = "GPT-5.1 Codex MAX",
        provider = "openai",
        description = "GPT-5.1 Codex MAX variant",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.VISION
        ),
        modelType = ModelType.TEXT,
        maxContext = 400_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 1.25,
        costPer1MOutput = 10.00,
        supportsVision = true,
        supportsReasoning = true,
        reasoningLevels = levels("low,medium,high,xhigh"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        reasoningTokensMultiplier = 2.5,
        endpointType = ApiEndpointType.RESPONSES,
        apiFormat = ApiFormat.RESPONSES,
        paramMappings = mapOf(
            "max_tokens" to "max_output_tokens"
        ),
        removeParams = listOf(
            "frequency_penalty",
            "presence_penalty",
            "top_p",
            "temperature"
        ),
        active = true
    ),
    "gpt-5.1-codex-mini" to ModelDefinition(
        id = "gpt-5.1-codex-mini",
        name = "GPT-5.1 Codex Mini",
        provider = "openai",
        description = "Specialized code generation model with built-in reasoning and extended context",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.CODE_COMPLETION,
            ModelCapability.VISION,
        ),
        modelType = ModelType.TEXT,
        maxContext = 400_000,
        maxOutputTokens = 128_000,
        costPer1MInput = 0.25,
        costPer1MOutput = 2.00,
        supportsVision = true,
        supportsReasoning = true,
        reasoningLevels = levels("low,medium,high"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        reasoningTokensMultiplier = 2.5,
        endpointType = ApiEndpointType.RESPONSES,
        apiFormat = ApiFormat.RESPONSES,
        paramMappings = mapOf(
            "max_tokens" to "max_output_tokens"
        ),
        defaultParams = mapOf(
            "reasoning" to mapOf(
                "effort" to "medium",
            )
        ),
        removeParams = listOf(
            "frequency_penalty",
            "presence_penalty",
            "top_p",
            "temperature"
        ),
        active = true
    ),

    //
    // GPT-4.1
    //
    "gpt-4.1" to ModelDefinition(
        id = "gpt-4.1",
        name = "GPT-4.1",
        provider = "openai",
        description = "GPT-4.1 general model",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.CODE_COMPLETION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 128_000,
        maxOutputTokens = 32_768,
        costPer1MInput = 2.00,
        costPer1MOutput = 8.00,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf(
        ),
        active = true
    ),
    "gpt-4.1-mini" to ModelDefinition(
        id = "gpt-4.1-mini",
        name = "GPT-4.1 Mini",
        provider = "openai",
        description = "Fast and cost-effective model for well-defined tasks",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.CODE_COMPLETION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 128_000,
        maxOutputTokens = 32_768,
        costPer1MInput = 0.40,
        costPer1MOutput = 1.60,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        paramMappings = mapOf(
        ),
        defaultParams = mapOf(
        ),
        active = true
    ),

    "gpt-4.1-nano" to ModelDefinition(
        id = "gpt-4.1-nano",
        name = "GPT-4.1 Nano",
        provider = "openai",
        description = "Ultra cost-effective GPT-4 variant",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = 32_768,
        costPer1MInput = 0.10,
        costPer1MOutput = 0.40,
        supportsVision = false,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        paramMappings = mapOf(
        ),
        active = true
    ),

    //
    // GPT-4o
    //
    "gpt-4o" to ModelDefinition(
        id = "gpt-4o",
        name = "GPT-4o",
        provider = "openai",
        description = "GPT-4o flagship multimodal model",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = 16_384,
        costPer1MInput = 2.50,
        costPer1MOutput = 10.00,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf(
            "temperature" to 0.7
        ),
        active = true
    ),
    "gpt-4o-mini" to ModelDefinition(
        id = "gpt-4o-mini",
        name = "GPT-4o Mini",
        provider = "openai",
        description = "Fast, cost-effective model for most tasks with multimodal support",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = 16_384,
        costPer1MInput = 0.40,
        costPer1MOutput = 0.60,
        supportsVision = true,
        supportsReasoning = false,
        supportsStreaming = true,
        supportsFunctionCalling = true,
        defaultParams = mapOf(
            "temperature" to 0.7
        ),
        active = true
    ),

    //
    // GPT O models
    //
    "o1-mini" to ModelDefinition(
        id = "o1-mini",
        name = "O1 Mini",
        provider = "openai",
        description = "Reasoning model for complex problem-solving",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = 65_536,
        costPer1MInput = 1.10,
        costPer1MOutput = 4.40,
        supportsVision = false,
        supportsReasoning = true,
        reasoningLevels = levels("low,medium,high"),
        supportsStreaming = true,
        supportsFunctionCalling = false,
        supportsThinking = true,
        removeParams = listOf(
            "frequency_penalty",
            "presence_penalty",
            "top_p",
            "temperature"
        ),
        defaultParams = emptyMap(),
        active = true
    ),
    "o1" to ModelDefinition(
        id = "o1",
        name = "O1",
        provider = "openai",
        description = "Reasoning-focused O1 model",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = 65_536,
        costPer1MInput = 15.00,
        costPer1MOutput = 60.00,
        supportsVision = false,
        supportsReasoning = true,
        reasoningLevels = levels("low,medium,high"),
        supportsStreaming = true,
        supportsFunctionCalling = false,
        supportsThinking = true,
        removeParams = listOf(
            "frequency_penalty",
            "presence_penalty",
            "top_p",
            "temperature"
        ),
        paramMappings = mapOf(
            "max_tokens" to "max_completion_tokens"
        ),
        active = true
    ),
    "o3" to ModelDefinition(
        id = "o3",
        name = "O3",
        provider = "openai",
        description = "Reasoning O3 model",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = 65_536,
        costPer1MInput = 2.00,
        costPer1MOutput = 8.00,
        supportsVision = false,
        supportsReasoning = true,
        reasoningLevels = levels("low,medium,high"),
        supportsStreaming = true,
        supportsFunctionCalling = false,
        supportsThinking = true,
        removeParams = listOf(
            "frequency_penalty",
            "presence_penalty",
            "top_p",
            "temperature"
        ),
        paramMappings = mapOf(
            "max_tokens" to "max_completion_tokens"
        ),
        active = true
    ),
    "o3-mini" to ModelDefinition(
        id = "o3-mini",
        name = "O3 Mini",
        provider = "openai",
        description = "Reasoning O3 mini model",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = 65_536,
        costPer1MInput = 1.10,
        costPer1MOutput = 4.40,
        supportsVision = false,
        supportsReasoning = true,
        reasoningLevels = levels("low,medium,high"),
        supportsStreaming = true,
        supportsFunctionCalling = false,
        supportsThinking = true,
        removeParams = listOf(
            "frequency_penalty",
            "presence_penalty",
            "top_p",
            "temperature"
        ),
        paramMappings = mapOf(
            "max_tokens" to "max_completion_tokens"
        ),
        active = true
    ),
    // ---------------------------------------------
    // To Check
    // ---------------------------------------------
    "gpt-5-search-api" to ModelDefinition(
        id = "gpt-5-search-api",
        name = "GPT-5 Search API",
        provider = "openai",
        description = "Search-optimized GPT-5 endpoint (Standard $1.25 in / $10 out per 1M tokens).",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = 32_768,
        costPer1MInput = 1.25,
        costPer1MOutput = 10.00,
        supportsVision = false,
        supportsReasoning = true,
        reasoningLevels = levels("low,medium,high"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        reasoningTokensMultiplier = 2.5,
        endpointType = ApiEndpointType.RESPONSES,
        apiFormat = ApiFormat.RESPONSES,
        paramMappings = mapOf("max_tokens" to "max_output_tokens"),
        removeParams = listOf("frequency_penalty", "presence_penalty", "top_p", "temperature"),
        active = true
    ),
    "computer-use-preview" to ModelDefinition(
        id = "computer-use-preview",
        name = "Computer Use Preview",
        provider = "openai",
        description = "GPT-5 computer-use tier for UI/control workflows (Standard $3.00 in / $12.00 out per 1M tokens).",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION,
            ModelCapability.CODE_COMPLETION
        ),
        modelType = ModelType.MULTIMODAL,
        maxContext = 128_000,
        maxOutputTokens = 32_768,
        costPer1MInput = 3.00,
        costPer1MOutput = 12.00,
        supportsVision = true,
        supportsReasoning = true,
        reasoningLevels = levels("low,medium,high"),
        supportsStreaming = true,
        supportsFunctionCalling = true,
        supportsThinking = true,
        reasoningTokensMultiplier = 2.5,
        endpointType = ApiEndpointType.RESPONSES,
        apiFormat = ApiFormat.RESPONSES,
        paramMappings = mapOf("max_tokens" to "max_output_tokens"),
        removeParams = listOf("frequency_penalty", "presence_penalty", "temperature"),
        active = true
    ),

    // O1 reasoning models (don't support streaming!)
    "o1-pro" to ModelDefinition(
        id = "o1-pro",
        name = "O1 Pro",
        provider = "openai",
        description = "Top-tier O1 Pro reasoning model (Standard $150 in / $600 out per 1M tokens).",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = 65_536,
        costPer1MInput = 150.00,
        costPer1MOutput = 600.00,
        supportsVision = false,
        supportsReasoning = true,
        reasoningLevels = levels("low,medium,high"),
        supportsStreaming = false,
        supportsFunctionCalling = false,
        supportsThinking = true,
        removeParams = listOf("frequency_penalty", "presence_penalty", "top_p", "temperature"),
        active = true
    ),
    "o3-pro" to ModelDefinition(
        id = "o3-pro",
        name = "O3 Pro",
        provider = "openai",
        description = "Premium O3 reasoning tier (Standard $20 in / $80 out per 1M tokens).",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = 65_536,
        costPer1MInput = 20.00,
        costPer1MOutput = 80.00,
        supportsVision = false,
        supportsReasoning = true,
        reasoningLevels = levels("low,medium,high"),
        supportsStreaming = false,
        supportsFunctionCalling = false,
        supportsThinking = true,
        removeParams = listOf("frequency_penalty", "presence_penalty", "top_p", "temperature"),
        paramMappings = mapOf("max_tokens" to "max_completion_tokens"),
        active = true
    ),
    "o3-deep-research" to ModelDefinition(
        id = "o3-deep-research",
        name = "O3 Deep Research",
        provider = "openai",
        description = "Extended-horizon O3 variant for deep research (Standard $10 in / $40 out per 1M tokens).",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = 65_536,
        costPer1MInput = 10.00,
        costPer1MOutput = 40.00,
        supportsVision = false,
        supportsReasoning = true,
        reasoningLevels = levels("medium"),
        supportsStreaming = false,
        supportsFunctionCalling = false,
        supportsThinking = true,
        removeParams = listOf("frequency_penalty", "presence_penalty", "top_p", "temperature"),
        paramMappings = mapOf("max_tokens" to "max_completion_tokens"),
        active = true
    ),

    "o4-mini" to ModelDefinition(
        id = "o4-mini",
        name = "O4 Mini",
        provider = "openai",
        description = "Compact O4 reasoning tier (Standard $1.10 in / $4.40 out per 1M tokens).",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = 65_536,
        costPer1MInput = 1.10,
        costPer1MOutput = 4.40,
        supportsVision = false,
        supportsReasoning = true,
        reasoningLevels = levels("low,medium,high"),
        supportsStreaming = false,
        supportsFunctionCalling = false,
        supportsThinking = true,
        removeParams = listOf("frequency_penalty", "presence_penalty", "top_p", "temperature"),
        paramMappings = mapOf("max_tokens" to "max_completion_tokens"),
        active = true
    ),
    "o4-mini-deep-research" to ModelDefinition(
        id = "o4-mini-deep-research",
        name = "O4 Mini Deep Research",
        provider = "openai",
        description = "Deep-research tuned O4 Mini (Standard $2.00 in / $8.00 out per 1M tokens).",
        capabilities = listOf(
            ModelCapability.CHAT_COMPLETION,
            ModelCapability.TEXT_COMPLETION
        ),
        modelType = ModelType.TEXT,
        maxContext = 128_000,
        maxOutputTokens = 65_536,
        costPer1MInput = 2.00,
        costPer1MOutput = 8.00,
        supportsVision = false,
        supportsReasoning = true,
        reasoningLevels = levels("medium"),
        supportsStreaming = false,
        supportsFunctionCalling = false,
        supportsThinking = true,
        removeParams = listOf("frequency_penalty", "presence_penalty", "top_p", "temperature"),
        paramMappings = mapOf("max_tokens" to "max_completion_tokens"),
        active = true
    ),
)

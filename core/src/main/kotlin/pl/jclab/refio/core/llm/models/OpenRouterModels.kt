package pl.jclab.refio.core.llm.models

import pl.jclab.refio.core.llm.ApiEndpointType
import pl.jclab.refio.core.llm.ApiFormat
import pl.jclab.refio.core.llm.ModelCapability
import pl.jclab.refio.core.llm.ModelDefinition
import pl.jclab.refio.core.llm.ModelType
import pl.jclab.refio.core.llm.ReasoningEffort

/**
 * OpenRouter Models Registry (curated)
 *
 * OpenRouter exposes 200+ models via dynamic listing. This registry contains
 * static definitions for the popular families where we know native
 * function-calling is reliable — so AgentTurnLoop takes the native tool_calls
 * path instead of the JSON-in-text envelope. Unknown OpenRouter model IDs
 * still fall back to null (JSON envelope) — that preserves backwards
 * compatibility for exotic community models.
 *
 * Matching is prefix-based in [getDefinition] (e.g. "amazon/nova-lite-v1"
 * matches entry "amazon/nova-").
 */
// Family-level baseline pricing (USD per 1M tokens). Sourced from openrouter.ai/models
 // 2026-05; revisit if OpenRouter restructures tiers. Per-model prices from the live
 // /models endpoint (parsed in OpenRouterAdapter) override these for each specific
 // model id when the cache is warm — see getModelPricing() fallback chain.
internal val OPENROUTER_MODELS = mapOf(
    // Newest models (openrouter.ai/api/v1/models, 2026-12-23). Each is narrower than a family entry below,
    // so this block stays first. maxOutput is set only where the limit does not depend on the host.
    "anthropic/claude-opus-5.6" to openrouterDef("anthropic/claude-opus-5.6*", maxContext = 1_000_000, maxOutput = 128_000, vision = true, reasoning = true, reasoningMandatory = true, reasoningOffEffort = ReasoningEffort.LOW, inPrice = 4.0, outPrice = 20.0),
    "anthropic/claude-sonnet-5.6" to openrouterDef("anthropic/claude-sonnet-5.6*", maxContext = 1_000_000, maxOutput = 128_000, vision = true, reasoning = true, reasoningMandatory = true, reasoningOffEffort = ReasoningEffort.LOW, inPrice = 2.0, outPrice = 10.0),
    "anthropic/claude-sonnet-5.5" to openrouterDef("anthropic/claude-sonnet-5.5*", maxContext = 1_000_000, maxOutput = 128_000, vision = true, reasoning = true, reasoningMandatory = true, reasoningOffEffort = ReasoningEffort.LOW, inPrice = 2.0, outPrice = 10.0),
    "anthropic/claude-fable-5.2" to openrouterDef("anthropic/claude-fable-5.2*", maxContext = 1_000_000, maxOutput = 128_000, vision = true, reasoning = true, reasoningMandatory = true, reasoningOffEffort = ReasoningEffort.LOW, inPrice = 8.0, outPrice = 40.0),
    "anthropic/claude-haiku-5.5" to openrouterDef("anthropic/claude-haiku-5.5*", maxContext = 1_000_000, maxOutput = 128_000, vision = true, reasoning = true, inPrice = 0.1, outPrice = 0.5),
    "openai/gpt-6.3-astra" to openrouterDef("openai/gpt-6.3-astra*", maxContext = 1_050_000, maxOutput = 128_000, vision = true, reasoning = true, reasoningMandatory = true, reasoningOffEffort = ReasoningEffort.LOW, inPrice = 8.0, outPrice = 40.0),
    "openai/gpt-6.2-astra" to openrouterDef("openai/gpt-6.2-astra*", maxContext = 1_050_000, maxOutput = 128_000, vision = true, reasoning = true, reasoningMandatory = true, reasoningOffEffort = ReasoningEffort.LOW, inPrice = 8.0, outPrice = 40.0),
    "openai/gpt-6.2-sol" to openrouterDef("openai/gpt-6.2-sol*", maxContext = 1_050_000, maxOutput = 128_000, vision = true, reasoning = true, reasoningMandatory = true, reasoningOffEffort = ReasoningEffort.LOW, inPrice = 2.0, outPrice = 10.0),
    "openai/gpt-6.1-sol" to openrouterDef("openai/gpt-6.1-sol*", maxContext = 1_050_000, maxOutput = 128_000, vision = true, reasoning = true, reasoningMandatory = true, reasoningOffEffort = ReasoningEffort.LOW, inPrice = 2.0, outPrice = 10.0),
    "openai/gpt-6.1-terra" to openrouterDef("openai/gpt-6.1-terra*", maxContext = 1_050_000, maxOutput = 128_000, vision = true, reasoning = true, inPrice = 1.0, outPrice = 5.0),
    "openai/gpt-6-astra" to openrouterDef("openai/gpt-6-astra*", maxContext = 1_050_000, maxOutput = 128_000, vision = true, reasoning = true, reasoningMandatory = true, reasoningOffEffort = ReasoningEffort.LOW, inPrice = 10.0, outPrice = 50.0),
    "openai/gpt-6-sol" to openrouterDef("openai/gpt-6-sol*", maxContext = 1_050_000, maxOutput = 128_000, vision = true, reasoning = true, inPrice = 2.0, outPrice = 10.0),
    "openai/gpt-6-luna" to openrouterDef("openai/gpt-6-luna*", maxContext = 1_050_000, maxOutput = 128_000, vision = true, reasoning = true, inPrice = 0.1, outPrice = 0.5),
    "google/gemini-helium" to openrouterDef("google/gemini-helium*", maxContext = 1_048_576, maxOutput = 65_536, vision = true, reasoning = true, reasoningMandatory = true, reasoningOffEffort = ReasoningEffort.LOW, inPrice = 1.5, outPrice = 7.5),
    "google/gemini-4-neon" to openrouterDef("google/gemini-4-neon*", maxContext = 1_048_576, maxOutput = 65_536, vision = true, reasoning = true, reasoningMandatory = true, reasoningOffEffort = ReasoningEffort.LOW, inPrice = 3.0, outPrice = 15.0),
    "google/gemini-4-hydrogen" to openrouterDef("google/gemini-4-hydrogen*", maxContext = 1_048_576, maxOutput = 65_536, vision = true, reasoning = true, reasoningMandatory = true, reasoningOffEffort = ReasoningEffort.LOW, inPrice = 1.5, outPrice = 7.5),
    "google/gemini-4-carbon" to openrouterDef("google/gemini-4-carbon*", maxContext = 1_048_576, maxOutput = 32_768, vision = true, reasoning = true, reasoningMandatory = true, reasoningOffEffort = ReasoningEffort.LOW, inPrice = 4.0, outPrice = 20.0),
    "google/gemini-4-argon" to openrouterDef("google/gemini-4-argon*", maxContext = 1_048_576, maxOutput = 32_768, vision = true, reasoning = true, reasoningMandatory = true, reasoningOffEffort = ReasoningEffort.LOW, inPrice = 4.0, outPrice = 20.0),
    "mistralai/mistral-5-flash" to openrouterDef("mistralai/mistral-5-flash*", maxContext = 1_048_576, vision = true, reasoning = true, reasoningMandatory = true, reasoningOffEffort = ReasoningEffort.LOW, inPrice = 0.084, outPrice = 0.24),
    "mistralai/mistral-5-nano" to openrouterDef("mistralai/mistral-5-nano*", maxContext = 1_048_576, vision = true, reasoning = true, reasoningMandatory = true, reasoningOffEffort = ReasoningEffort.LOW, inPrice = 0.042, outPrice = 0.12),
    "meta/muse-glimmer-1.5" to openrouterDef("meta/muse-glimmer-1.5*", maxContext = 1_048_576, vision = true, reasoning = true, reasoningMandatory = true, reasoningOffEffort = ReasoningEffort.LOW, inPrice = 0.3, outPrice = 1.2),
    "meta/muse-ember" to openrouterDef("meta/muse-ember*", maxContext = 1_048_576, vision = true, reasoning = true, reasoningMandatory = true, reasoningOffEffort = ReasoningEffort.LOW, inPrice = 0.1, outPrice = 0.5),
    "qwen/qwen4-max" to openrouterDef("qwen/qwen4-max*", maxContext = 1_000_000, vision = true, reasoning = true, inPrice = 1.425, outPrice = 4.275),
    "qwen/qwen4" to openrouterDef("qwen/qwen4*", maxContext = 1_048_576, vision = true, reasoning = true, inPrice = 0.02, outPrice = 0.15),
    "minimax/minimax-m4" to openrouterDef("minimax/minimax-m4*", maxContext = 1_048_576, vision = true, reasoning = true, reasoningMandatory = true, reasoningOffEffort = ReasoningEffort.LOW, inPrice = 0.8, outPrice = 3.1),
    "z-ai/glm-5.4" to openrouterDef("z-ai/glm-5.4*", maxContext = 1_048_576, vision = true, reasoning = true, reasoningMandatory = true, reasoningOffEffort = ReasoningEffort.LOW, inPrice = 1.4, outPrice = 4.4),
    "deepseek/deepseek-v4.1-flash" to openrouterDef("deepseek/deepseek-v4.1-flash*", maxContext = 1_048_576, vision = true, reasoning = true, inPrice = 0.13, outPrice = 0.59),
    "thinkingmachines/inkling-2-mini" to openrouterDef("thinkingmachines/inkling-2-mini*", maxContext = 1_048_576, vision = true, reasoning = true, inPrice = 0.06, outPrice = 0.24),
    "thinkingmachines/inkling-2-small" to openrouterDef("thinkingmachines/inkling-2-small*", maxContext = 1_048_576, vision = true, reasoning = true, reasoningMandatory = true, reasoningOffEffort = ReasoningEffort.LOW, inPrice = 0.15, outPrice = 0.5),
    "amazon/ergo" to openrouterDef("amazon/ergo*", maxContext = 1_048_576, reasoning = true, reasoningMandatory = true, reasoningOffEffort = ReasoningEffort.LOW, inPrice = 1.0, outPrice = 3.0),
    "tencent/hy4-flash" to openrouterDef("tencent/hy4-flash*", maxContext = 1_048_576, vision = true, reasoning = true, inPrice = 0.07, outPrice = 0.281),
    "tencent/hy4" to openrouterDef("tencent/hy4*", maxContext = 1_048_576, vision = true, reasoning = true, inPrice = 0.417, outPrice = 1.2505),

    // Anthropic — Opus tier $15/$75, Sonnet $3/$15, Haiku $0.80/$4
    // Always thinks (default "medium"); thinking OFF maps to the lowest effort. Must precede "anthropic/claude-opus".
    "anthropic/claude-opus-5.5" to openrouterDef("anthropic/claude-opus-5.5*", maxContext = 1_000_000, vision = true, reasoning = true, reasoningMandatory = true, reasoningOffEffort = ReasoningEffort.LOW, inPrice = 4.0, outPrice = 20.0),
    "anthropic/claude-opus" to openrouterDef("anthropic/claude-opus-*", maxContext = 1_000_000, vision = true, inPrice = 15.0, outPrice = 75.0),
    "anthropic/claude-sonnet" to openrouterDef("anthropic/claude-sonnet-*", maxContext = 1_000_000, vision = true, inPrice = 3.0, outPrice = 15.0),
    "anthropic/claude-haiku" to openrouterDef("anthropic/claude-haiku-*", maxContext = 200_000, vision = true, inPrice = 0.80, outPrice = 4.0),
    "anthropic/claude-" to openrouterDef("anthropic/claude-*", maxContext = 200_000, vision = true, inPrice = 3.0, outPrice = 15.0),
    // OpenAI — gpt-5.4-pro $30/$180, gpt-5.4 $2.50/$15, gpt-5* $5/$30, gpt-* $0.50/$1.50
    "openai/gpt-5.4-pro" to openrouterDef("openai/gpt-5.4-pro", maxContext = 1_050_000, vision = true, inPrice = 30.0, outPrice = 180.0),
    "openai/gpt-5.4" to openrouterDef("openai/gpt-5.4-*", maxContext = 400_000, vision = true, inPrice = 2.50, outPrice = 15.0),
    // gpt-5.6 (luna/sol/terra) ships a 1.05M window; must precede "openai/gpt-5".
    "openai/gpt-5.6" to openrouterDef("openai/gpt-5.6*", maxContext = 1_050_000, vision = true, reasoning = true, inPrice = 5.0, outPrice = 30.0),
    // gpt-5.1 ships a 400k window; without these it would fall through to the 128k
    // "openai/gpt-" family. Chat is the 128k exception. All must precede "openai/gpt-5".
    "openai/gpt-5.1-codex-mini" to openrouterDef("openai/gpt-5.1-codex-mini*", maxContext = 400_000, vision = true, reasoning = true, inPrice = 0.25, outPrice = 2.0),
    "openai/gpt-5.1-codex" to openrouterDef("openai/gpt-5.1-codex*", maxContext = 400_000, vision = true, reasoning = true, inPrice = 1.25, outPrice = 10.0),
    "openai/gpt-5.1-chat" to openrouterDef("openai/gpt-5.1-chat*", maxContext = 128_000, vision = true, inPrice = 1.25, outPrice = 10.0),
    "openai/gpt-5.1" to openrouterDef("openai/gpt-5.1*", maxContext = 400_000, vision = true, reasoning = true, inPrice = 1.25, outPrice = 10.0),
    "openai/gpt-5-pro" to openrouterDef("openai/gpt-5-pro*", maxContext = 400_000, vision = true, reasoning = true, inPrice = 15.0, outPrice = 120.0),
    "openai/gpt-5-image-mini" to openrouterDef("openai/gpt-5-image-mini*", maxContext = 400_000, vision = true, inPrice = 2.50, outPrice = 2.0),
    "openai/gpt-5-image" to openrouterDef("openai/gpt-5-image*", maxContext = 400_000, vision = true, inPrice = 10.0, outPrice = 10.0),
    "openai/gpt-5" to openrouterDef("openai/gpt-5-*", maxContext = 400_000, vision = true, inPrice = 5.0, outPrice = 30.0),
    "openai/gpt-audio" to openrouterDef("openai/gpt-audio*", maxContext = 128_000, inPrice = 2.50, outPrice = 10.0),
    // Realtime tier carries its own premium pricing; must precede the "openai/gpt-" baseline.
    "openai/gpt-realtime" to openrouterDef("openai/gpt-realtime*", maxContext = 128_000, vision = true, inPrice = 4.0, outPrice = 24.0),
    "openai/gpt-" to openrouterDef("openai/gpt-*", maxContext = 128_000, vision = true, inPrice = 0.50, outPrice = 1.50),
    // o-series reasoning — premium pricing
    "openai/o" to openrouterDef("openai/o*", maxContext = 200_000, reasoning = true, inPrice = 15.0, outPrice = 60.0),
    // Google — gemini-pro $2/$12, gemini-flash $0.50/$3
    // Rejects reasoning.enabled=false but accepts an effort, so thinking OFF maps to low.
    "google/gemini-3.8-flash" to openrouterDef("google/gemini-3.8-flash*", maxContext = 1_048_576, vision = true, reasoning = true, reasoningMandatory = true, reasoningOffEffort = ReasoningEffort.LOW, inPrice = 1.5, outPrice = 7.5),
    "google/gemini-3" to openrouterDef("google/gemini-3*", maxContext = 1_048_576, vision = true, inPrice = 2.0, outPrice = 12.0),
    // Image-generation tier ships a 32k window, far below the text Gemini family.
    // Must precede "google/gemini-".
    "google/gemini-2.5-flash-image" to openrouterDef("google/gemini-2.5-flash-image*", maxContext = 32_768, vision = true, inPrice = 0.30, outPrice = 2.50),
    // Omni Flash does not emit native tool_calls (models.dev: Tool Call = No) → JSON envelope path.
    "google/gemini-omni-flash" to openrouterDef("google/gemini-omni-flash*", maxContext = 1_048_576, vision = true, reasoning = true, functionCalling = false, inPrice = 1.50, outPrice = 9.0),
    "google/gemini-" to openrouterDef("google/gemini-*", maxContext = 1_000_000, vision = true, inPrice = 1.25, outPrice = 5.0),
    "google/gemma-" to openrouterDef("google/gemma-*", maxContext = 262_144, vision = true, inPrice = 0.05, outPrice = 0.10),
    // Amazon Nova — lite $0.06/$0.24, pro $0.80/$3.20 (mid-tier baseline)
    // Premier is the 1M-context flagship tier; must precede "amazon/nova-".
    "amazon/nova-premier" to openrouterDef("amazon/nova-premier*", maxContext = 1_000_000, vision = true, inPrice = 2.50, outPrice = 12.50),
    "amazon/nova-" to openrouterDef("amazon/nova-*", maxContext = 300_000, vision = true, inPrice = 0.80, outPrice = 3.20),
    // Meta Llama — 3.3-70b ~$0.18/$0.18
    "meta-llama/llama-" to openrouterDef("meta-llama/llama-*", maxContext = 128_000, inPrice = 0.20, outPrice = 0.60),
    "meta-llama/" to openrouterDef("meta-llama/*", maxContext = 128_000, inPrice = 0.20, outPrice = 0.60),
    // Mistral — small $0.15/$0.60 baseline
    "mistralai/" to openrouterDef("mistralai/*", maxContext = 262_144, inPrice = 0.15, outPrice = 0.60),
    // Qwen — 3.7-max/plus $1.05/$6.25, 3.6-max $1.04/$6.24, 3.6-flash $0.20/$0.60, 3.5-plus $0.40/$2.40, 3-* small models
    "qwen/qwen3.7" to openrouterDef("qwen/qwen3.7-*", maxContext = 1_000_000, reasoning = true, inPrice = 1.05, outPrice = 6.25),
    // 3.6-flash is a cheaper/faster tier — must precede "qwen/qwen3.6" to win the prefix match.
    "qwen/qwen3.6-flash" to openrouterDef("qwen/qwen3.6-flash-*", maxContext = 1_000_000, vision = true, reasoning = true, inPrice = 0.20, outPrice = 0.60),
    "qwen/qwen3.6" to openrouterDef("qwen/qwen3.6-*", maxContext = 1_000_000, vision = true, inPrice = 1.05, outPrice = 6.25),
    "qwen/qwen3.5" to openrouterDef("qwen/qwen3.5-*", maxContext = 262_144, vision = true, inPrice = 0.40, outPrice = 2.40),
    // qwen3-coder-* variants emit XML pseudo-tags instead of native tool_calls
    // (observed: `<create_new_file><path>...</path><content>...</content></create_new_file>`).
    // Prefix entry must come before "qwen/qwen3" to win the prefix match.
    // VL variants are multimodal; the plain qwen3 family below is text-only.
    "qwen/qwen3-vl" to openrouterDef("qwen/qwen3-vl-*", maxContext = 262_144, vision = true, inPrice = 0.13, outPrice = 0.52),
    "qwen/qwen3-coder" to openrouterDef("qwen/qwen3-coder-*", maxContext = 262_144, functionCalling = false, inPrice = 0.50, outPrice = 2.0),
    "qwen/qwen3" to openrouterDef("qwen/qwen3-*", maxContext = 262_144, inPrice = 0.20, outPrice = 0.60),
    "qwen/" to openrouterDef("qwen/*", maxContext = 128_000, inPrice = 0.20, outPrice = 0.60),
    // DeepSeek — v4-flash $0.14/$0.28, v4-pro $0.43/$0.87, R1 $0.27/$1.10
    // v3.2 ships a 163,840 window; must precede the 128k "deepseek/" family.
    "deepseek/deepseek-v3.2" to openrouterDef("deepseek/deepseek-v3.2*", maxContext = 163_840, inPrice = 0.27, outPrice = 0.41),
    "deepseek/" to openrouterDef("deepseek/*", maxContext = 128_000, inPrice = 0.27, outPrice = 1.10),
    // xAI Grok — grok-4 $5/$15, grok-3 $5/$25, grok-fast variants cheaper
    "x-ai/grok-" to openrouterDef("x-ai/grok-*", maxContext = 2_000_000, vision = true, inPrice = 3.0, outPrice = 15.0),
    // models.dev exposes xAI as "xai/" (no hyphen); grok-4.5 ships a 500k window.
    "xai/grok-" to openrouterDef("xai/grok-*", maxContext = 500_000, vision = true, inPrice = 2.0, outPrice = 6.0),
    "xai/" to openrouterDef("xai/*", maxContext = 128_000, vision = true, inPrice = 2.0, outPrice = 6.0),
    // Cohere — command-a-plus $2.50/$10, north-mini-code (open, coding), command-r ~$0.50/$1.50
    "cohere/command-a" to openrouterDef("cohere/command-a-*", maxContext = 128_000, vision = true, reasoning = true, inPrice = 2.50, outPrice = 10.0),
    "cohere/north" to openrouterDef("cohere/north-*", maxContext = 256_000, vision = true, reasoning = true),
    "cohere/command-" to openrouterDef("cohere/command-*", maxContext = 128_000, inPrice = 0.50, outPrice = 1.50),
    // Moonshot Kimi — k2 $0.74/$3.49
    // Kimi K3 jumps to a 1.05M window (open weights); must precede "moonshotai/kimi".
    // The Kimi family mandates reasoning on OpenRouter: kimi-k3 and kimi-k2.7-code both
    // reject reasoning.enabled=false with a hard error, so reasoningMandatory covers the
    // whole family (over-applying only leaves reasoning at its default, which is safe).
    "moonshotai/kimi-k3" to openrouterDef("moonshotai/kimi-k3*", maxContext = 1_048_576, vision = true, reasoning = true, reasoningMandatory = true, reasoningOffEffort = ReasoningEffort.LOW, inPrice = 0.60, outPrice = 2.50),
    "moonshotai/kimi" to openrouterDef("moonshotai/kimi-*", maxContext = 262_144, vision = true, reasoning = true, reasoningMandatory = true, inPrice = 0.74, outPrice = 3.49),
    "moonshotai/" to openrouterDef("moonshotai/*", maxContext = 128_000, inPrice = 0.50, outPrice = 2.0),
    // MiniMax — m2.5 $0.15/$1.15
    // minimax-m2.7 emits `<minimax:tool_call><invoke name="...">...</invoke></minimax:tool_call>`
    // pseudo-XML instead of native tool_calls. Force JSON envelope mode.
    "minimax/minimax-m2.7" to openrouterDef("minimax/minimax-m2.7*", maxContext = 196_608, functionCalling = false, inPrice = 0.15, outPrice = 1.15),
    // m2.5 keeps its own window; m2 ships a 204,800 context. The explicit m2.5 entry
    // must precede "minimax/minimax-m2" so the m2 bump below does not steal it.
    "minimax/minimax-m2.5" to openrouterDef("minimax/minimax-m2.5*", maxContext = 196_608, inPrice = 0.15, outPrice = 1.15),
    "minimax/minimax-m2" to openrouterDef("minimax/minimax-m2*", maxContext = 204_800, inPrice = 0.255, outPrice = 1.02),
    "minimax/" to openrouterDef("minimax/*", maxContext = 128_000, inPrice = 0.15, outPrice = 1.15),
    // Z.AI GLM — glm-5.1 $1.05/$3.50
    "z-ai/glm-5v" to openrouterDef("z-ai/glm-5v*", maxContext = 202_752, vision = true, inPrice = 1.20, outPrice = 4.0),
    "z-ai/glm-" to openrouterDef("z-ai/glm-*", maxContext = 202_752, inPrice = 1.05, outPrice = 3.50),
    "z-ai/" to openrouterDef("z-ai/*", maxContext = 128_000, inPrice = 1.0, outPrice = 3.0),
    // models.dev exposes Zhipu as "zhipuai/"; glm-5.2 ships a 1M window (open weights).
    "zhipuai/glm-" to openrouterDef("zhipuai/glm-*", maxContext = 1_000_000, inPrice = 0.60, outPrice = 2.20),
    "zhipuai/" to openrouterDef("zhipuai/*", maxContext = 202_752, inPrice = 1.0, outPrice = 3.0),
    // ByteDance Seed
    "bytedance-seed/" to openrouterDef("bytedance-seed/*", maxContext = 262_144, vision = true, inPrice = 0.40, outPrice = 1.40),
    // NVIDIA Nemotron — super-120b $0.09/$0.45
    "nvidia/nemotron" to openrouterDef("nvidia/nemotron-*", maxContext = 262_144, inPrice = 0.09, outPrice = 0.45),
    "nvidia/" to openrouterDef("nvidia/*", maxContext = 128_000, inPrice = 0.09, outPrice = 0.45),
    // InclusionAI (Ling family) — small open models
    "inclusionai/" to openrouterDef("inclusionai/*", maxContext = 262_144, inPrice = 0.10, outPrice = 0.20),
    // Arcee
    "arcee-ai/" to openrouterDef("arcee-ai/*", maxContext = 262_144, inPrice = 0.30, outPrice = 0.80),
    // Kwai
    "kwaipilot/" to openrouterDef("kwaipilot/*", maxContext = 256_000, inPrice = 0.30, outPrice = 0.80),
    // Reka
    "rekaai/" to openrouterDef("rekaai/*", maxContext = 16_384, vision = true, inPrice = 0.40, outPrice = 1.20),
    // Xiaomi
    "xiaomi/mimo" to openrouterDef("xiaomi/mimo*", maxContext = 1_048_576, vision = true, inPrice = 0.30, outPrice = 0.80),
    // Upstage
    "upstage/solar" to openrouterDef("upstage/solar-*", maxContext = 128_000, inPrice = 0.30, outPrice = 0.30),
    // Inception
    "inception/mercury" to openrouterDef("inception/mercury*", maxContext = 128_000, inPrice = 0.50, outPrice = 1.50),
    // Tencent Hunyuan
    "tencent/" to openrouterDef("tencent/*", maxContext = 262_144, inPrice = 0.10, outPrice = 0.20),
    // Writer Palmyra — premium B2B writing
    "writer/palmyra" to openrouterDef("writer/palmyra-*", maxContext = 1_040_000, inPrice = 5.0, outPrice = 15.0),
    // Allen AI
    "allenai/olmo" to openrouterDef("allenai/olmo-*", maxContext = 65_536, inPrice = 0.10, outPrice = 0.20),
    // StepFun
    "stepfun/step" to openrouterDef("stepfun/step-*", maxContext = 262_144, inPrice = 0.20, outPrice = 0.40),
    // Liquid LFM — small efficient models
    "liquid/lfm" to openrouterDef("liquid/lfm-*", maxContext = 32_768, inPrice = 0.10, outPrice = 0.10),
    // AION Labs
    "aion-labs/" to openrouterDef("aion-labs/*", maxContext = 131_072, inPrice = 0.30, outPrice = 0.80),
    // Baidu Ernie
    "baidu/" to openrouterDef("baidu/*", maxContext = 65_536, vision = true, inPrice = 0.20, outPrice = 0.60),
    // Sakana AI Fugu — ultra $5/$30; fugu-ultra must precede fugu to win the prefix match
    "sakana/fugu-ultra" to openrouterDef("sakana/fugu-ultra*", maxContext = 1_000_000, vision = true, reasoning = true, inPrice = 5.0, outPrice = 30.0),
    "sakana/fugu" to openrouterDef("sakana/fugu*", maxContext = 1_000_000, vision = true, reasoning = true),
    // Deep Cogito — cogito v2.1 671b $1.25/$1.25
    "deepcogito/" to openrouterDef("deepcogito/*", maxContext = 128_000, reasoning = true, inPrice = 1.25, outPrice = 1.25),
    // Perplexity Sonar — search-grounded, sonar-pro-search $3/$15
    "perplexity/sonar-pro" to openrouterDef("perplexity/sonar-pro*", maxContext = 200_000, inPrice = 3.0, outPrice = 15.0),
    "perplexity/" to openrouterDef("perplexity/*", maxContext = 128_000, inPrice = 1.0, outPrice = 1.0),
    // IBM Granite — micro tier $0.017/$0.112
    "ibm-granite/" to openrouterDef("ibm-granite/*", maxContext = 131_000, inPrice = 0.017, outPrice = 0.112),
    // TheDrummer — community fine-tunes
    "thedrummer/" to openrouterDef("thedrummer/*", maxContext = 131_072, inPrice = 0.30, outPrice = 0.50),
    // Relace — apply/edit specialist, not a general chat model
    "relace/" to openrouterDef("relace/*", maxContext = 256_000, inPrice = 0.85, outPrice = 1.25),
    // Thinking Machines — inkling, 256k reasoning model
    "thinkingmachines/" to openrouterDef("thinkingmachines/*", maxContext = 256_000, vision = true, reasoning = true, inPrice = 1.0, outPrice = 4.05),
    // Meta proprietary (Muse family), distinct from the meta-llama open weights above
    "meta/muse" to openrouterDef("meta/muse-*", maxContext = 1_000_000, vision = true, reasoning = true, inPrice = 1.25, outPrice = 4.25),
    "meta/" to openrouterDef("meta/*", maxContext = 128_000, inPrice = 0.20, outPrice = 0.60),
    // Poolside Laguna — open-weight coding models, 262k window
    "poolside/" to openrouterDef("poolside/*", maxContext = 262_144, reasoning = true),
    // Meituan LongCat — 1M window
    "meituan/" to openrouterDef("meituan/*", maxContext = 1_000_000, reasoning = true, inPrice = 0.75, outPrice = 2.95),
    // DeepReinforce Ornith — open-weight, 262k window
    "deepreinforce/" to openrouterDef("deepreinforce/*", maxContext = 262_144, vision = true, reasoning = true),
    // OpenRouter meta-models (auto-router)
    "openrouter/" to openrouterDef("openrouter/*", maxContext = 200_000, vision = true, inPrice = 1.0, outPrice = 3.0)
)

private fun openrouterDef(
    id: String,
    maxContext: Int,
    maxOutput: Int? = null,
    vision: Boolean = false,
    reasoning: Boolean = false,
    /**
     * Whether the upstream model reliably emits native OpenAI-format
     * `tool_calls`. When false, AgentTurnLoop falls back to the
     * `response-contract-json` system prompt and parses JSON envelopes
     * out of plain text — that is the right path for models which
     * advertise function calling but actually emit pseudo-XML
     * (e.g. `<minimax:tool_call>`, `<create_new_file>...</...>`).
     */
    functionCalling: Boolean = true,
    /**
     * Whether the upstream endpoint mandates reasoning and rejects an
     * explicit `reasoning.enabled=false` (e.g. moonshotai/kimi-k3 returns
     * "Reasoning is mandatory for this endpoint and cannot be disabled").
     * When true, adapters must not suppress reasoning on thinking OFF.
     */
    reasoningMandatory: Boolean = false,
    /** Effort sent instead of thinking OFF when reasoning is mandatory but scalable. */
    reasoningOffEffort: ReasoningEffort? = null,
    /**
     * USD per 1M input tokens. Family-level baseline used when no live
     * pricing is available from OpenRouter's `/models` endpoint.
     * Default 0.0 → "unknown / will be overridden by live data".
     * Live prices from [OpenRouterAdapter.parseModelsPayload] override
     * these via [getModelPricing] cache fallback.
     */
    inPrice: Double = 0.0,
    outPrice: Double = 0.0,
): ModelDefinition = ModelDefinition(
    id = id,
    name = id,
    provider = "openrouter",
    description = if (functionCalling)
        "OpenRouter curated family with native function-calling"
    else
        "OpenRouter family that does NOT emit native tool_calls — JSON envelope only",
    capabilities = buildList {
        add(ModelCapability.CHAT_COMPLETION)
        add(ModelCapability.TEXT_COMPLETION)
        if (vision) add(ModelCapability.VISION)
    },
    modelType = ModelType.TEXT,
    maxContext = maxContext,
    maxOutputTokens = maxOutput,
    costPer1MInput = inPrice,
    costPer1MOutput = outPrice,
    supportsVision = vision,
    supportsReasoning = reasoning,
    // OpenRouter drives reasoning through its unified `reasoning` field, so a reasoning family
    // can also take the thinking toggle; without this the turn gate forced thinking off.
    supportsThinking = reasoning,
    reasoningMandatory = reasoningMandatory,
    reasoningOffEffort = reasoningOffEffort,
    supportsStreaming = true,
    supportsFunctionCalling = functionCalling,
    endpointType = ApiEndpointType.CHAT_COMPLETIONS,
    apiFormat = ApiFormat.CHAT_COMPLETIONS,
    active = true
)

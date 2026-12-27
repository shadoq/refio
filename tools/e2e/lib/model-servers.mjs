// What the comparison of two model servers needs from each of them besides the conversation itself:
// is the model there, load it, and take it out of memory again.
import http from "node:http";
import https from "node:https";

export const SERVERS = {
  ollama: {
    port: 11434,
    /** e2e-run.sh takes the Ollama address through a flag of its own and warms the model up there. */
    runnerArgs: (url) => ["--ollama-host", url],
    async find(t) {
      const { models = [] } = await call(t, "GET", "/api/tags");
      const names = models.map((m) => m.name);
      const found = models.find((m) => m.name === t.model || m.name === `${t.model}:latest`);
      return { names, id: found?.name, details: found && { size: found.size, digest: found.digest, ...found.details } };
    },
    async loaded(t) {
      const { models = [] } = await call(t, "GET", "/api/ps");
      return models.map((m) => m.name);
    },
    async load(t, contextTokens) {
      const options = { num_predict: 1, num_ctx: contextTokens };
      await call(t, "POST", "/api/generate", { model: t.id, prompt: "hi", stream: false, options });
    },
    unload: (t) => call(t, "POST", "/api/generate", { model: t.id, keep_alive: 0 }),
  },

  infergenic: {
    port: 8737,
    runnerArgs: (url, contextTokens) => [
      "--config", `providers.infergenic.infergenic_endpoint=${url}`,
      "--config", `providers.infergenic.infergenic_context_size=${contextTokens}`,
    ],
    async find(t) {
      const models = (await call(t, "GET", "/api/v1/models")).filter((m) => m.task === "conversation");
      const found = models.find((m) => m.name === t.model);
      return {
        names: models.map((m) => m.name),
        id: found?.id,
        details: found && { size: found.size_bytes, digest: found.sha256, format: found.format, engine: found.engine },
      };
    },
    async loaded(t) {
      const models = await call(t, "GET", "/api/v1/models");
      return models.filter((m) => !["unloaded", "failed"].includes(m.state)).map((m) => m.id);
    },
    async load(t, contextTokens) {
      const body = { model: t.model, messages: [{ role: "user", content: "hi" }], max_tokens: 1 };
      try {
        await call(t, "POST", "/v1/chat/completions", { ...body, context_tokens: contextTokens });
      } catch (e) {
        if (e.status !== 400 || !e.message.includes("context_tokens")) throw e;
        await call(t, "POST", "/v1/chat/completions", body);
        return `this Infergenic is too old to take the context from a request, so it uses its own setting, not ${contextTokens}`;
      }
    },
    unload: (t) => call(t, "POST", "/api/v1/models/unload", { model: t.id }),
  },
};

/** `infergenic/qwen4@192.168.5.60` -> what to run and where. The port is the server's usual one unless given. */
export function parseTarget(text) {
  const m = /^([a-z]+)\/(.+)@([^@]+)$/.exec(text);
  if (!m) throw new Error(`"${text}" is not <provider>/<model>@<host>, for example ollama/qwen4:35b-a3b@192.168.5.60`);
  const [, provider, model, host] = m;
  const server = SERVERS[provider];
  if (!server) throw new Error(`unknown provider "${provider}" (known: ${Object.keys(SERVERS).join(", ")})`);
  const url = new URL(host.includes("://") ? host : `http://${host}`);
  if (!url.port && !host.includes("://")) url.port = server.port;
  return { provider, model, url: url.origin };
}

/** Takes the model out of memory and waits until it is gone, so the next server gets the whole card. */
export async function free(t, { waitMs = 120_000, stepMs = 500 } = {}) {
  const server = SERVERS[t.provider];
  const deadline = Date.now() + waitMs;
  let refused = "";
  while ((await server.loaded(t)).includes(t.id)) {
    if (Date.now() > deadline) throw new Error(`${t.label} did not release ${t.model} in ${waitMs / 1000} s${refused}`);
    // Refused while a cancelled answer is still winding down, or while it already unloads: ask again.
    await server.unload(t).catch((e) => { refused = ` (${e.message})`; });
    await new Promise((r) => setTimeout(r, stepMs));
  }
}

async function call(t, method, path, body) {
  const headers = { "content-type": "application/json", "x-infergenic-client": "refio-e2e" };
  if (t.provider === "infergenic" && process.env.INFERGENIC_API_KEY) {
    headers.authorization = `Bearer ${process.env.INFERGENIC_API_KEY}`;
  }
  // node:http, not fetch: fetch gives up after 5 minutes without an answer, and a big model may load longer.
  const { status, text } = await new Promise((resolve, reject) => {
    const url = new URL(path, t.url);
    const req = (url.protocol === "https:" ? https : http).request(url, { method, headers }, (answer) => {
      let received = "";
      answer.setEncoding("utf8").on("data", (c) => (received += c)).on("error", reject);
      answer.on("end", () => resolve({ status: answer.statusCode, text: received }));
    });
    req.setTimeout(method === "GET" ? 10_000 : 900_000, () => req.destroy(new Error("no answer in time")));
    req.on("error", (e) => reject(new Error(`${t.url} does not answer: ${e.message || e.code}`)));
    req.end(body && JSON.stringify(body));
  });
  if (status >= 400) {
    const hint = status === 401 ? " (set INFERGENIC_API_KEY)" : "";
    throw Object.assign(new Error(`${t.url}${path}: HTTP ${status}${hint} ${text.slice(0, 500)}`), { status });
  }
  return text ? JSON.parse(text) : {};
}

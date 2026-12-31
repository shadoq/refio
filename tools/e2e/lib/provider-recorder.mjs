// A recording proxy between Refio and one model server (Ollama or Infergenic). It passes every
// request through untouched and notes what each conversation request asked for, what came back and
// when, by one clock for both servers. That is what makes two servers comparable: each reports its
// own timings differently or not at all, and Refio's run.json has only the total time of a call.
import http from "node:http";
import https from "node:https";
import { StringDecoder } from "node:string_decoder";

/** The conversation routes; everything else (model lists, warm-up) passes through unrecorded. */
const RECORDED = new Map([
  ["/api/chat", "ollama"],
  ["/v1/chat/completions", "openai"],
  ["/v1/responses", "responses"],
]);

/** Headers that describe one connection and must not be copied to the other one. */
const HOP_HEADERS = ["host", "connection", "keep-alive", "transfer-encoding", "accept-encoding", "content-length"];

/** Reads an answer, streamed or whole, in the format of either API. */
export class AnswerReader {
  constructor(format) {
    this.format = format;
    this.decoder = new StringDecoder("utf8");
    this.rest = "";
    this.raw = "";
    this.text = "";
    this.thinking = "";
    this.toolCalls = [];
    this.pieces = 0;
    this.firstPieceAt = null;
    this.lastPieceAt = null;
    this.finishReason = null;
    this.promptTokens = null;
    this.cachedTokens = null;
    this.outputTokens = null;
    this.error = null;
    this.serverTimings = null;
    this.streamed = false;
  }

  push(buffer, at) {
    this.rest += this.decoder.write(buffer);
    let end;
    while ((end = this.rest.indexOf("\n")) >= 0) {
      this.line(this.rest.slice(0, end).trim(), at);
      this.rest = this.rest.slice(end + 1);
    }
  }

  finish(at) {
    this.rest += this.decoder.end();
    this.line(this.rest.trim(), at);
    this.rest = "";
    // An answer that is not made of one JSON object per line: a formatted body or plain text.
    if (this.raw) {
      const whole = parse(this.raw);
      if (whole) this.object(whole, at);
      else this.error ??= this.raw.trim().slice(0, 2000);
      this.raw = "";
    }
  }

  line(line, at) {
    if (!line || line.startsWith(":") || line.startsWith("event:")) return;
    const data = line.startsWith("data:") ? line.slice(5).trim() : line;
    if (data === "[DONE]") return;
    const object = parse(data);
    if (object) this.object(object, at);
    else this.raw += line + "\n";
  }

  object(o, at) {
    if (o.error) this.error = typeof o.error === "string" ? o.error : JSON.stringify(o.error);
    if (this.format === "ollama") this.ollama(o, at);
    else if (this.format === "responses") this.responses(o, at);
    else this.openai(o, at);
  }

  ollama(o, at) {
    if (o.done === false) this.streamed = true;
    this.message(o.message, at);
    if (!o.done) return;
    this.finishReason = o.done_reason ?? null;
    this.promptTokens = o.prompt_eval_count ?? null;
    this.outputTokens = o.eval_count ?? null;
    const ms = (ns) => (ns == null ? null : Math.round(ns / 1e6));
    this.serverTimings = {
      loadMs: ms(o.load_duration),
      promptMs: ms(o.prompt_eval_duration),
      outputMs: ms(o.eval_duration),
      totalMs: ms(o.total_duration),
    };
  }

  openai(o, at) {
    const choice = o.choices?.[0];
    if (choice?.delta) this.streamed = true;
    this.message(choice?.delta ?? choice?.message, at);
    if (choice?.finish_reason) this.finishReason = choice.finish_reason;
    if (!o.usage) return;
    this.promptTokens = o.usage.prompt_tokens ?? null;
    this.outputTokens = o.usage.completion_tokens ?? null;
    this.cachedTokens = o.usage.prompt_tokens_details?.cached_tokens ?? null;
  }

  /** Typed events, or one response object. The final object repeats the text, so only the pieces count. */
  responses(o, at) {
    if (o.type === "response.output_text.delta") this.message({ content: o.delta }, at);
    else if (o.type === "response.reasoning_text.delta" || o.type === "response.reasoning_summary_text.delta") {
      this.message({ thinking: o.delta }, at);
    }
    if (typeof o.type === "string") this.streamed = true;
    const response = o.response ?? (o.object === "response" ? o : null);
    if (!response || !["completed", "incomplete", "failed"].includes(response.status)) return;
    if (response.error) this.error = JSON.stringify(response.error);
    for (const item of response.output ?? []) {
      if (item.type === "function_call") this.toolCall({ function: item });
      else if (!this.streamed) {
        for (const part of item.content ?? []) {
          this.message(item.type === "reasoning" ? { thinking: part.text } : { content: part.text }, at);
        }
      }
    }
    this.finishReason = response.incomplete_details?.reason ?? response.status;
    this.promptTokens = response.usage?.input_tokens ?? null;
    this.outputTokens = response.usage?.output_tokens ?? null;
    this.cachedTokens = response.usage?.input_tokens_details?.cached_tokens ?? null;
  }

  message(m, at) {
    if (!m) return;
    const thinking = m.thinking ?? m.reasoning_content ?? m.reasoning ?? "";
    const text = m.content ?? "";
    for (const call of m.tool_calls ?? []) this.toolCall(call);
    if (!thinking && !text && !m.tool_calls?.length) return;
    this.thinking += thinking;
    this.text += text;
    this.pieces += 1;
    this.firstPieceAt ??= at;
    this.lastPieceAt = at;
  }

  /** Ollama sends whole calls with an object of arguments; the other API sends text in pieces. */
  toolCall({ index, function: f = {} }) {
    const whole = this.format === "ollama" || index == null;
    const at = whole ? this.toolCalls.length : index;
    const call = (this.toolCalls[at] ??= { name: "", arguments: "" });
    call.name += f.name ?? "";
    call.arguments += typeof f.arguments === "string" ? f.arguments : f.arguments ? JSON.stringify(f.arguments) : "";
  }

  result(startedAt) {
    const span = this.lastPieceAt - this.firstPieceAt;
    // Output speed from the first piece to the last. A few big pieces (a buffered tool call) say
    // nothing about the speed, so they give none.
    const measurable = this.streamed && this.pieces >= 5 && span > 0 && this.outputTokens > 1;
    return {
      streamed: this.streamed,
      firstTokenMs: this.streamed && this.firstPieceAt != null ? this.firstPieceAt - startedAt : null,
      outputTokensPerSec: measurable ? round1((this.outputTokens - 1) / (span / 1000)) : null,
      pieces: this.pieces,
      promptTokens: this.promptTokens,
      cachedTokens: this.cachedTokens,
      outputTokens: this.outputTokens,
      finishReason: this.finishReason,
      error: this.error,
      serverTimings: this.serverTimings,
      answer: { text: this.text, thinking: this.thinking, toolCalls: this.toolCalls.filter(Boolean) },
    };
  }
}

/**
 * Starts the proxy on a free loopback port. `onCall` gets one record per conversation request, also
 * for a refused, broken or cancelled one. Request headers are never recorded: they carry API keys.
 */
export async function startRecorder({ target, onCall, now = () => performance.now() }) {
  const base = new URL(target);
  const client = base.protocol === "https:" ? https : http;
  const server = http.createServer((req, res) => {
    const url = destination(req);
    if (!url) {
      req.resume();
      res.writeHead(400, { "content-type": "text/plain" }).end("not a request for the model server");
      return;
    }
    const chunks = [];
    req.on("data", (c) => chunks.push(c));
    req.on("end", () => forward(req, res, url, Buffer.concat(chunks)));
  });
  // A model may load or think for many minutes; Refio has its own time limit.
  server.requestTimeout = 0;
  server.timeout = 0;

  /**
   * The address on the model server, or null. A path such as `//host/x` or a whole URL would lead to
   * another server, and the agent under test may call loopback addresses, so this proxy would be its
   * way out. A foreign Host is a web page that pointed its own name at this machine.
   */
  function destination(req) {
    if (req.headers.host !== `127.0.0.1:${server.address()?.port}` || !req.url.startsWith("/")) return null;
    const url = URL.canParse(req.url, base) ? new URL(req.url, base) : null;
    return url?.origin === base.origin ? url : null;
  }

  function forward(req, res, url, body) {
    const format = req.method === "POST" ? RECORDED.get(req.url.split("?")[0]) : undefined;
    const startedAt = now();
    const reader = format && new AnswerReader(format);
    let done = false;
    const record = (status, extra = {}) => {
      if (done) return;
      done = true;
      if (!reader) return;
      const { error, ...result } = reader.result(startedAt);
      onCall({
        path: req.url,
        status,
        totalMs: Math.round(now() - startedAt),
        ...result,
        firstTokenMs: result.firstTokenMs == null ? null : Math.round(result.firstTokenMs),
        error: extra.error ?? error,
        cancelled: extra.cancelled ?? false,
        request: parse(body.toString("utf8")),
      });
    };

    const headers = Object.fromEntries(Object.entries(req.headers).filter(([k]) => !HOP_HEADERS.includes(k)));
    if (body.length) headers["content-length"] = body.length;
    const upstream = client.request(url, { method: req.method, headers }, (answer) => {
      res.writeHead(answer.statusCode, Object.fromEntries(
        Object.entries(answer.headers).filter(([k]) => !["connection", "keep-alive", "transfer-encoding"].includes(k)),
      ));
      answer.on("data", (chunk) => {
        reader?.push(chunk, now());
        res.write(chunk);
      });
      answer.on("end", () => {
        reader?.finish(now());
        record(answer.statusCode);
        res.end();
      });
      answer.on("error", (e) => {
        record(answer.statusCode, { error: `the answer broke off: ${e.message}` });
        res.destroy();
      });
    });
    upstream.on("error", (e) => {
      record(0, { error: `no answer from ${base.host}: ${e.message}` });
      if (res.headersSent) res.destroy();
      else res.writeHead(502, { "content-type": "text/plain" }).end(`${base.host} did not answer: ${e.message}`);
    });
    // Refio stopped listening (a guard rail or its time limit): stop the server's work as well.
    res.on("close", () => {
      if (res.writableFinished) return;
      record(res.headersSent ? res.statusCode : 0, { cancelled: true });
      upstream.destroy();
    });
    upstream.end(body);
  }

  await new Promise((ready, failed) => server.once("error", failed).listen(0, "127.0.0.1", ready));
  return {
    url: `http://127.0.0.1:${server.address().port}`,
    close: () => new Promise((closed) => {
      server.close(closed);
      server.closeAllConnections();
    }),
  };
}

export const round1 = (x) => Math.round(x * 10) / 10;

function parse(text) {
  try {
    const value = JSON.parse(text);
    return value && typeof value === "object" ? value : null;
  } catch {
    return null;
  }
}

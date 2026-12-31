// Comparing two model servers is only worth something when each run has the machine to itself, both
// get the same input and one clock measures both. These tests run the comparison against two fake
// servers that share one "graphics card".
import { test } from "node:test";
import assert from "node:assert/strict";
import http from "node:http";
import { mkdtempSync, readFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { compare, parseArgs, schedule } from "../compare-providers.mjs";
import { parseTarget } from "../lib/model-servers.mjs";
import { AnswerReader, startRecorder } from "../lib/provider-recorder.mjs";
import { inputDifference } from "../lib/provider-report.mjs";

const wait = (ms) => new Promise((r) => setTimeout(r, ms));
const quick = { waitMs: 2000, stepMs: 5 };

/** Two servers with one model each; `card.events` is what happened, `card.held` which servers hold it. */
async function fakeServers({ oldInfergenic = false } = {}) {
  const card = { events: [], held: new Set(), overlaps: 0, bodies: [] };
  const hold = (who) => {
    if (!card.held.has(who)) card.events.push(`load ${who}`);
    card.held.add(who);
    if (card.held.size > 1) card.overlaps++;
  };
  const release = (who) => {
    if (card.held.delete(who)) card.events.push(`free ${who}`);
  };
  const serve = async (handler) => {
    const server = http.createServer(async (req, res) => {
      let body = "";
      for await (const c of req) body += c;
      const json = (value, status = 200) => res.writeHead(status, { "content-type": "application/json" }).end(JSON.stringify(value));
      await handler(req.url, body ? JSON.parse(body) : null, json, res);
    });
    await new Promise((r) => server.listen(0, "127.0.0.1", r));
    return { host: `127.0.0.1:${server.address().port}`, close: () => { server.closeAllConnections(); server.close(); } };
  };
  const ollama = await serve(async (url, body, json, res) => {
    if (url === "/api/tags") return json({ models: [{ name: "qwen4:35b", size: 37e9, details: { quantization_level: "Q4_K_M" } }] });
    if (url === "/api/ps") return json({ models: card.held.has("ollama") ? [{ name: "qwen4:35b" }] : [] });
    if (url === "/api/generate") {
      if (body.keep_alive === 0) release("ollama");
      else hold("ollama");
      card.bodies.push(body);
      return json({ done: true });
    }
    hold("ollama");
    for (const content of ["Dzień", " do", "bry", " a", " b"]) {
      res.write(JSON.stringify({ message: { content }, done: false }) + "\n");
      await wait(5);
    }
    const call = { function: { name: "write_file", arguments: { path: "a.html" } } };
    res.end(JSON.stringify({ message: { content: "", tool_calls: [call] }, done: true, done_reason: "stop", prompt_eval_count: 100, eval_count: 20, load_duration: 5e6 }) + "\n");
  });
  const infergenic = await serve(async (url, body, json, res) => {
    if (url === "/api/v1/models") return json([{ id: "m1", name: "qwen4", task: "conversation", state: card.held.has("infergenic") ? "ready" : "unloaded" }]);
    if (url === "/api/v1/models/unload") { release("infergenic"); return json({}, 202); }
    if (oldInfergenic && body.context_tokens) return json({ error: { message: "context_tokens is not supported" } }, 400);
    hold("infergenic");
    card.bodies.push(body);
    if (!body.stream) return json({ choices: [{ message: { content: "h" }, finish_reason: "length" }] });
    const send = (o) => res.write(`data: ${JSON.stringify(o)}\n\n`);
    send({ choices: [{ delta: { role: "assistant", content: "" } }] });
    await wait(20);
    for (const reasoning_content of ["a", "b", "c", "d"]) { send({ choices: [{ delta: { reasoning_content } }] }); await wait(5); }
    send({ choices: [{ delta: { tool_calls: [{ index: 0, function: { name: "write_file", arguments: "{\"path\":" } }] } }] });
    send({ choices: [{ delta: { tool_calls: [{ index: 0, function: { arguments: "\"a.html\"}" } }] } }] });
    send({ choices: [{ delta: {}, finish_reason: "tool_calls" }] });
    send({ choices: [], usage: { prompt_tokens: 104, completion_tokens: 30 } });
    res.end("data: [DONE]\n\n");
  });
  return { card, ollama, infergenic, close: () => { ollama.close(); infergenic.close(); } };
}

/** Stands in for e2e-run.sh: one conversation request through the recorder, as Refio would send it. */
const ask = (text) => async ({ target, scenario, url }) => {
  const path = target.provider === "ollama" ? "/api/chat" : "/v1/chat/completions";
  const messages = [{ role: "user", content: `${text} ${scenario} in /tmp/refio-e2e-${scenario}-${target.provider === "ollama" ? "aB3dE6" : "Zz9yX8"}` }];
  const answer = await fetch(url + path, { method: "POST", body: JSON.stringify({ model: "m", messages, stream: true, tools: [{}] }) });
  await answer.text();
  return { verdict: "PASS", reasons: [], durationMs: 1000 };
};

test("each scenario goes through both servers in turn, and never do both hold the model", async () => {
  const s = await fakeServers();
  try {
    const targets = [`infergenic/qwen4@${s.infergenic.host}`, `ollama/qwen4:35b@${s.ollama.host}`];
    const o = { ...parseArgs([...targets.flatMap((t) => ["--target", t]), "one", "two"]), out: mkdtempSync(join(tmpdir(), "cmp-")), wait: quick };
    s.card.held.add("ollama"); // left there by somebody before us
    const rows = await compare(o, ask("Build"), () => {});

    const turn = ["load infergenic", "free infergenic", "load ollama", "free ollama"];
    assert.deepEqual(s.card.events, ["free ollama", ...turn, ...turn]);
    assert.equal(s.card.overlaps, 0);
    assert.deepEqual(rows.map((r) => [r.scenario, r.target, r.calls.length]), [
      ["one", "1-infergenic", 1], ["one", "2-ollama", 1], ["two", "1-infergenic", 1], ["two", "2-ollama", 1],
    ]);
    // Both load with the same window, or the first measured request would load the model again.
    assert.equal(s.card.bodies.find((b) => b.messages).context_tokens, 65536);
    assert.equal(s.card.bodies.find((b) => b.options)?.options.num_ctx, 65536);

    const text = readFileSync(join(o.out, "compare.md"), "utf8");
    assert.match(text, /\| one \| 1 \| yes \| 1-infergenic \| 104 \|/);
    assert.match(text, /\| one \| 1 \| yes \| 2-ollama \| 100 \|/);
    const saved = JSON.parse(readFileSync(join(o.out, "2-ollama", "calls", "one__1.jsonl"), "utf8"));
    assert.equal(saved.answer.text, "Dzień dobry a b");
    assert.match(saved.request.messages[0].content, /^Build one/);
  } finally {
    s.close();
  }
});

test("a run that breaks still frees the model, and the comparison goes on", async () => {
  const s = await fakeServers({ oldInfergenic: true });
  try {
    const o = {
      ...parseArgs(["--target", `infergenic/qwen4@${s.infergenic.host}`, "--target", `ollama/qwen4:35b@${s.ollama.host}`, "one"]),
      out: mkdtempSync(join(tmpdir(), "cmp-")), wait: quick,
    };
    const rows = await compare(o, async () => { throw new Error("no CLI"); }, () => {});
    assert.deepEqual(rows.map((r) => [r.verdict, r.reasons]), [["FAIL", ["no CLI"]], ["FAIL", ["no CLI"]]]);
    assert.equal(s.card.held.size, 0);
    assert.match(rows[0].note, /own setting, not 65536/);
  } finally {
    s.close();
  }
});

test("a model the server does not have is reported before anything runs", async () => {
  const s = await fakeServers();
  try {
    const o = { ...parseArgs(["--target", `infergenic/qwen4@${s.infergenic.host}`, "--target", `ollama/qwen9@${s.ollama.host}`, "one"]), wait: quick };
    await assert.rejects(compare(o, ask(""), () => {}), /has no model qwen9\. It has: qwen4:35b/);
    assert.deepEqual(s.card.events, []);
  } finally {
    s.close();
  }
});

test("the recorder measures from the first real piece and joins tool calls sent in parts", async () => {
  const s = await fakeServers();
  const calls = [];
  const recorder = await startRecorder({ target: `http://${s.infergenic.host}`, onCall: (c) => calls.push(c) });
  try {
    await (await fetch(`${recorder.url}/api/v1/models`)).json(); // passes through, not a conversation
    await (await fetch(`${recorder.url}/v1/chat/completions`, {
      method: "POST", headers: { authorization: "Bearer secret-key" }, body: JSON.stringify({ stream: true, messages: [] }),
    })).text();
    assert.equal(calls.length, 1);
    const [c] = calls;
    assert.ok(c.firstTokenMs >= 15, `the empty opening piece is not a token (${c.firstTokenMs} ms)`);
    assert.ok(c.outputTokensPerSec > 0);
    assert.deepEqual(c.answer.toolCalls, [{ name: "write_file", arguments: "{\"path\":\"a.html\"}" }]);
    assert.equal(c.answer.thinking, "abcd");
    assert.deepEqual([c.promptTokens, c.outputTokens, c.finishReason], [104, 30, "tool_calls"]);
    assert.ok(!JSON.stringify(c).includes("secret-key"));
  } finally {
    await recorder.close();
    s.close();
  }
});

test("a refused request, a dead server and a cancelled answer each leave a record", async () => {
  const calls = [];
  const slow = http.createServer((req, res) => {
    if (req.url === "/api/chat") return res.writeHead(400).end('{"error":"model is broken"}');
    res.write('data: {"choices":[{"delta":{"content":"x"}}]}\n\n'); // and then nothing more
  });
  await new Promise((r) => slow.listen(0, "127.0.0.1", r));
  const target = `http://127.0.0.1:${slow.address().port}`;
  const recorder = await startRecorder({ target, onCall: (c) => calls.push(c) });
  const post = (path, signal) => fetch(recorder.url + path, { method: "POST", body: "{}", signal });
  try {
    assert.equal((await post("/api/chat")).status, 400);
    const stop = new AbortController();
    const answer = await post("/v1/chat/completions", stop.signal);
    await answer.body.getReader().read();
    stop.abort();
    for (let i = 0; i < 100 && calls.length < 2; i++) await wait(10);
    slow.closeAllConnections();
    await new Promise((r) => slow.close(r));
    assert.equal((await post("/api/chat")).status, 502);
    assert.deepEqual(calls.map((c) => [c.status, c.cancelled]), [[400, false], [200, true], [0, false]]);
    assert.equal(calls[0].error, "model is broken");
    assert.match(calls[2].error, /no answer from/);
  } finally {
    await recorder.close();
  }
});

test("the recorder reads a Responses stream and does not count the final object twice", () => {
  const reader = new AnswerReader("responses");
  const events = [
    { type: "response.created", response: { status: "in_progress", output: [] } },
    { type: "response.reasoning_text.delta", delta: "hm" },
    { type: "response.output_text.delta", delta: "an" },
    { type: "response.output_text.delta", delta: "swer" },
    { type: "response.completed", response: {
      status: "completed", error: null,
      output: [
        { type: "reasoning", content: [{ type: "reasoning_text", text: "hm" }] },
        { type: "message", content: [{ type: "output_text", text: "answer" }] },
        { type: "function_call", call_id: "c1", name: "read_file", arguments: "{}" },
      ],
      usage: { input_tokens: 9, input_tokens_details: { cached_tokens: 4 }, output_tokens: 3 },
    } },
  ];
  events.forEach((e, i) => reader.push(Buffer.from(`event: ${e.type}\ndata: ${JSON.stringify(e)}\n\n`), 10 + i));
  reader.finish(20);

  const result = reader.result(0);
  assert.deepEqual(result.answer, { text: "answer", thinking: "hm", toolCalls: [{ name: "read_file", arguments: "{}" }] });
  assert.equal(result.firstTokenMs, 11);
  assert.deepEqual([result.promptTokens, result.cachedTokens, result.outputTokens], [9, 4, 3]);
  assert.equal(result.finishReason, "completed");
  assert.equal(result.error, null);
});

test("the recorder reaches only the server it was started for", async () => {
  const seen = [];
  const listen = async (name) => {
    const server = http.createServer((req, res) => { seen.push(`${name} ${req.url}`); res.end("ok"); });
    await new Promise((r) => server.listen(0, "127.0.0.1", r));
    return server;
  };
  const [model, other] = [await listen("model"), await listen("other")];
  const elsewhere = `127.0.0.1:${other.address().port}`;
  const recorder = await startRecorder({ target: `http://127.0.0.1:${model.address().port}`, onCall: () => {} });
  const { port } = new URL(recorder.url);
  // node:http sends the path as it is; fetch would tidy it up first.
  const status = (path, headers = {}) => new Promise((resolve, reject) => {
    http.get({ host: "127.0.0.1", port, path, headers, agent: false }, (res) => { res.resume(); resolve(res.statusCode); }).on("error", reject);
  });
  try {
    for (const path of [`//${elsewhere}/x`, `/\\${elsewhere}/x`, `http://${elsewhere}/x`, "//[", "x"]) {
      assert.equal(await status(path), 400, path);
    }
    assert.equal(await status("/api/tags", { host: "evil.example" }), 400);
    assert.equal(await status("/api/tags?a=//b"), 200);
    assert.deepEqual(seen, ["model /api/tags?a=//b"]);
  } finally {
    await recorder.close();
    for (const s of [model, other]) { s.closeAllConnections(); s.close(); }
  }
});

test("letters split between network packets survive, and a buffered answer gives no speed", () => {
  const line = Buffer.from(JSON.stringify({ message: { content: "żółć" }, done: false }) + "\n");
  const reader = new AnswerReader("ollama");
  const cut = line.indexOf(Buffer.from("ż")) + 1;
  reader.push(line.subarray(0, cut), 10);
  reader.push(line.subarray(cut), 20);
  reader.push(Buffer.from('{"done":true,"eval_count":500}\n'), 900);
  reader.finish(900);
  const result = reader.result(0);
  assert.equal(result.answer.text, "żółć");
  assert.equal(result.outputTokensPerSec, null);
});

test("only the random folder name may differ between the inputs", () => {
  const call = (content) => ({ request: { messages: [{ role: "user", content }] } });
  assert.equal(inputDifference(call("in refio-e2e-game-2048-aB3dE6/x"), call([{ type: "text", text: "in refio-e2e-game-2048-Zz9yX8/x" }])), null);
  assert.match(inputDifference(call("think"), call("do not think")), /message 1/);
});

test("the command line is checked before any server is asked", () => {
  assert.deepEqual(parseTarget("ollama/qwen4:35b-a3b@192.168.5.60"), { provider: "ollama", model: "qwen4:35b-a3b", url: "http://192.168.5.60:11434" });
  assert.equal(parseTarget("infergenic/org/m@h:9000").url, "http://h:9000");
  const two = ["--target", "ollama/a@h", "--target", "infergenic/a@h"];
  assert.throws(() => parseArgs(["--target", "ollama/a@h", "one"]), /at least two/);
  assert.throws(() => parseArgs([...two]), /choose scenarios/);
  assert.throws(() => parseArgs([...two, "one", "--reasoning", "max"]), /--reasoning/);
  assert.throws(() => parseArgs([...two, "one", "--runs", "0"]), /--runs/);
  assert.throws(() => parseArgs([...two, "one", "--config", "providers.ollama.ollama_context_size=8192"]), /--ctx/);
  const o = parseArgs([...two, "a", "b", "--runs", "2"]);
  assert.deepEqual(schedule(o).map((x) => `${x.scenario}${x.run}${x.target.provider[0]}`), ["a1o", "a1i", "b1o", "b1i", "a2o", "a2i", "b2o", "b2i"]);
});

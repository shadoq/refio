"""Compare matched, already collected Refio batches. Never starts a model."""
import argparse
from collections import Counter, defaultdict
import json
import os
from math import comb
from pathlib import Path
import subprocess
from statistics import mean
import re


def ratio(n, d):
    return round(n / d, 5) if d else None


def load(directory):
    rows = {}
    for line in (directory / "results.jsonl").read_text(encoding="utf-8-sig").splitlines():
        if not line.strip():
            continue
        r = json.loads(line.lstrip("\ufeff"))
        key = (r["model"], r["scenario"], int(r["run"]))
        if key in rows:
            raise ValueError(f"{directory}: duplicate {key}, use separate output directories")
        name = f"{key[1]}__{re.sub('[/:]', '-', key[0])}__{key[2]}.run.json"
        if Path(name).name != name:
            raise ValueError("Invalid run name")
        file = directory / name
        metrics = json.loads(file.read_text(encoding="utf-8-sig"))["metrics"] if file.exists() else {}
        rows[key] = (r, metrics)
    if not rows or len({k[0] for k in rows}) != 1:
        raise ValueError("One nonempty model batch per directory required")
    return rows


def report(rows):
    by_task = defaultdict(list)
    totals = Counter()
    stops = Counter()
    profiles = set()
    for (_, task, _), (r, m) in rows.items():
        ok = r["verdict"] == "PASS"
        by_task[task].append(ok)
        totals["success"] += ok
        stops[m.get("stopReason", "missing")] += 1
        g = m.get("guardrails") or {}
        v = m.get("verification") or {}
        if m:
            profiles.add(g.get("executionProfile") or "off")
        totals["missing"] += not m
        totals["tokens"] += (r.get("tokensIn") or 0) + (r.get("tokensOut") or 0)
        totals["ms"] += r.get("durationMs") or 0
        totals["schemas"] += g.get("schemaTokens", 0)
        totals["noop"] += g.get("noopWrites", 0)
        totals["recover"] += bool(g.get("strategyChanges"))
        totals["recovered"] += bool(g.get("strategyChanges")) and ok
        totals["completed"] += m.get("stopReason") == "COMPLETED"
        totals["false"] += m.get("stopReason") == "COMPLETED" and not ok
        totals["checked"] += v.get("baseline") == "PASSED" and v.get("ran", False)
        totals["regression"] += v.get("baseline") == "PASSED" and v.get("ran", False) and v.get("exitCode") not in (0, None)
        if g.get("firstLandedEdit") and ok:
            totals["first"] += g["firstLandedEdit"]
            totals["edited"] += 1
    if len(profiles) > 1:
        raise ValueError("Mixed execution profiles")
    repeated = [v for v in by_task.values() if len(v) >= 5]
    return dict(model=next(iter(rows))[0], profile=next(iter(profiles), None), runs=len(rows),
                pass1=ratio(totals["success"], len(rows)),
                pass_all_5=ratio(sum(comb(sum(v), 5) / comb(len(v), 5) for v in repeated), len(repeated)),
                tasks_with_five=len(repeated), stops=stops, missing_traces=totals["missing"],
                tokens_per_success=ratio(totals["tokens"], totals["success"]),
                ms_per_success=ratio(totals["ms"], totals["success"]),
                recovery_rate=ratio(totals["recovered"], totals["recover"]),
                failed_after_completion=ratio(totals["false"], totals["completed"]),
                regression_rate=ratio(totals["regression"], totals["checked"]),
                schema_tokens=totals["schemas"], noop_writes=totals["noop"],
                first_landed_edit_in_passing_runs=ratio(totals["first"], totals["edited"]))


def compare(directories):
    batches = [load(path) for path in directories]
    if any(batch.keys() != batches[0].keys() for batch in batches):
        raise ValueError("Use identical model, scenarios and run indices")
    reports = [report(batch) for batch in batches]
    # Require at least three repeats of every task, no missing traces and an unambiguous winner.
    counts = Counter(k[1] for k in batches[0])
    recommendation = None
    if min(counts.values()) >= 3 and len(reports) > 1 and not any(r["missing_traces"] for r in reports):
        ranked = sorted(reports, key=lambda r: (-r["pass1"], -(r["pass_all_5"] or 0),
                                                r["ms_per_success"] or float("inf")))
        if ranked[0]["pass1"] > ranked[1]["pass1"] and ranked[0]["profile"]:
            recommendation = "agent.execution_profile=" + ranked[0]["profile"]
    return dict(batches=reports, suggested_override=recommendation)


def benchmark(ref, model):
    """Read an immutable benchmark tree without switching branches or checking out artifacts."""
    root = Path(__file__).resolve().parents[2]
    commit = subprocess.check_output(
        ["git", "rev-parse", "--verify", "--end-of-options", ref + "^{commit}"], cwd=root, text=True
    ).strip()
    rows = {}
    conditions = ("promptSha256", "contextWindow", "modelDigest", "generationParams", "maxTurns", "timeoutMs")
    with subprocess.Popen(["git", "cat-file", "--batch"], cwd=root, stdin=subprocess.PIPE, stdout=subprocess.PIPE) as git:
        def read(path):
            git.stdin.write(f"{commit}:benchmark/data/{path}\n".encode())
            git.stdin.flush()
            header = git.stdout.readline().split()
            if len(header) != 3 or header[1] != b"blob":
                raise ValueError(f"{ref}: missing {path}")
            return json.loads(git.stdout.read(int(header[2]) + 1))

        for row in read("results.json")["results"]:
            if row["modelId"] != model or row["harnessId"] != "refio":
                continue
            key = row["taskId"], row["attemptNumber"]
            if key in rows or not re.fullmatch(r"[\w.-]+", row["id"]):
                raise ValueError(f"Invalid or duplicate run {key}")
            trace = read("attachments/" + row["id"] + "/_trace/run.json")
            scores = {s["criterionId"]: s["value"] for s in row["scores"]}
            context = row.get("runContext") or {}
            signature = [row["environmentId"], sorted(scores), *(context.get(k) for k in conditions)]
            rows[key] = (signature, scores, trace["metrics"]["stopReason"])
    if not rows:
        raise ValueError(f"No Refio rows for {model} in {ref}")
    return commit, rows


def compare_benchmarks(refs, model):
    baseline = None
    batches = []
    for ref in refs:
        commit, rows = benchmark(ref, model)
        if baseline is None:
            baseline = rows
        if rows.keys() != baseline.keys() or any(v[0] != baseline[k][0] for k, v in rows.items()):
            raise ValueError("Mismatched tasks, trial numbers, criteria, prompts, model or execution parameters")
        scores = defaultdict(list)
        by_task = defaultdict(list)
        stops = Counter()
        for (task, attempt), (_, values, stop) in rows.items():
            stops[stop] += 1
            by_task[task].append(mean(values.values()))
            for criterion, value in values.items():
                scores[criterion].append(value)
        batches.append(dict(commit=commit, tasks=len(by_task), runs=len(rows), stops=stops,
                            per_criterion={k: round(mean(v), 4) for k, v in scores.items()},
                            task_mean=round(mean(mean(v) for v in by_task.values()), 4),
                            lowest_tasks=sorted((round(mean(v), 3), k) for k, v in by_task.items())[:5]))
    return dict(model=model, batches=batches)


def collect(destination, model, scenarios, profiles, repeats, execute=False):
    """Plan by default. An explicit execution uses the existing E2E harness, not a second CLI path."""
    root = Path(__file__).resolve().parents[2]
    destination = destination.resolve()
    if not re.fullmatch(r"ollama/[a-zA-Z0-9][a-zA-Z0-9._:/-]*", model):
        raise ValueError("Select an Ollama model")
    if len(set(scenarios)) != len(scenarios) or not scenarios:
        raise ValueError("Provide unique E2E scenario ids")
    for name in scenarios:
        if not re.fullmatch(r"[a-z0-9][a-z0-9-]*", name) or not (root / "test_data/e2e" / (name + ".json")).is_file():
            raise ValueError(f"Unknown scenario {name}")
    supported = {"off", "medium", "small", "edit", "prompt", "tools", "verify", "recover", "state"}
    if not 3 <= repeats <= 20 or len(set(profiles)) != len(profiles) or not set(profiles) <= supported or len(profiles) < 2:
        raise ValueError("Choose at least two distinct supported profiles and 3-20 repetitions")
    plan = dict(model=model, scenarios=scenarios, profiles=profiles, repeats=repeats,
                turns=len(scenarios) * len(profiles) * repeats, context=65536)
    if not execute:
        return plan
    destination.mkdir(parents=True, exist_ok=False)
    directories = [destination / p for p in profiles]
    for directory in directories:
        directory.mkdir()
    for i in range(repeats):
        # Rotate the first profile between trials to share the cost of a cold server.
        start = i % len(profiles)
        for directory in directories[start:] + directories[:start]:
            override = "agent.execution_profile=" + directory.name
            if os.name == "nt":
                cmd = ["powershell.exe", "-NoProfile", "-File", "tools/e2e/e2e-run.ps1",
                       "-Model", model, "-OllamaCtx", "65536", "-Config", override]
            else:
                cmd = ["bash", "tools/e2e/e2e-run.sh", "--model", model, "--ollama-ctx", "65536", "--config", override]
            env = dict(os.environ, E2E_OUT_DIR=str(directory), E2E_RUN_INDEX=str(i + 1))
            with (directory / f"trial-{i+1}.log").open("wb") as log:
                result = subprocess.run(cmd + scenarios, cwd=root, env=env, stdout=log, stderr=subprocess.STDOUT)
            expected = {(model, name, n) for name in scenarios for n in range(1, i + 2)}
            if result.returncode not in (0, 1) or load(directory).keys() != expected:
                raise RuntimeError(f"Incomplete trial {i+1} in {directory}. Inspect the trial log.")
    report_data = compare(directories)
    identities = set()
    for directory in directories:
        manifests = (directory / "manifest.jsonl").read_text(encoding="utf-8-sig").splitlines()
        if len(manifests) != repeats:
            raise ValueError("Missing or repeated batch manifest")
        for line in manifests:
            manifest = json.loads(line.lstrip("\ufeff"))
            info = manifest["ollama"]
            identities.add((manifest["model"], info.get("digest"), info.get("quantization"),
                            info.get("template_sha256"), manifest["requested"]["ollama_context_size"]))
    if len(identities) != 1:
        raise ValueError("Different model revisions, templates or contexts between trials")
    name, digest, quantization, template, context = identities.pop()
    if name != model or not digest or context != 65536:
        raise ValueError("Unconfirmed Ollama identity or context. Retaining raw results only.")
    report_data.update(plan=plan, digest=digest, quantization=quantization, template=template)
    (destination / "profile.json").write_text(json.dumps(report_data, indent=2), encoding="utf-8")
    if report_data["suggested_override"]:
        (destination / "profile.conf").write_text(report_data["suggested_override"] + "\n", encoding="utf-8")
    return report_data


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--benchmark", action="store_true", help="Compare benchmark Git revisions instead of E2E directories")
    parser.add_argument("--model", default="ollama/qwen4:35b-a3b")
    parser.add_argument("--collect", type=Path, help="Plan trials for E2E ids into a new output directory")
    parser.add_argument("--profiles", default="off,medium")
    parser.add_argument("--repeats", type=int, default=3)
    parser.add_argument("--execute", action="store_true", help="Run the planned headless turns with --collect")
    parser.add_argument("inputs", nargs="+")
    args = parser.parse_args()
    if (args.execute and not args.collect) or (args.benchmark and args.collect):
        parser.error("--execute requires --collect and --benchmark is read-only")
    if args.collect:
        output = collect(args.collect, args.model, args.inputs, args.profiles.split(","), args.repeats, args.execute)
    else:
        output = compare_benchmarks(args.inputs, args.model) if args.benchmark else compare([Path(p) for p in args.inputs])
    print(json.dumps(output, indent=2))

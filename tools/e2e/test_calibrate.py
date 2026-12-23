import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest

from unittest.mock import patch
from types import SimpleNamespace
from calibrate import compare, collect


class ProfileComparison(unittest.TestCase):
    @patch("calibrate.subprocess.run")
    def test_collection_requires_opt_in_and_saves_verified_profile(self, run):
        model = "ollama/qwen4:35b-a3b"
        task = "increase-retry-count"

        def fake_harness(command, *, env, **kwargs):
            directory = Path(env["E2E_OUT_DIR"])
            trial = int(env["E2E_RUN_INDEX"])
            self.assertEqual(task, command[-1])
            self.assertIn("agent.execution_profile=" + directory.name, command)
            row = dict(model=model, run=trial, scenario=task, verdict="PASS" if directory.name == "medium" else "FAIL")
            with (directory / "results.jsonl").open("a") as out:
                out.write(json.dumps(row) + "\n")
            manifest = dict(model=model, ollama=dict(digest="sample"), requested=dict(ollama_context_size=65536))
            with (directory / "manifest.jsonl").open("a") as out:
                out.write(json.dumps(manifest) + "\n")
            stats = dict(executionProfile=directory.name)
            (directory / f"{task}__ollama-qwen4-35b-a3b__{trial}.run.json").write_text(
                json.dumps(dict(metrics=dict(guardrails=stats, stopReason="COMPLETED"))))
            return SimpleNamespace(returncode=0 if directory.name == "medium" else 1)

        run.side_effect = fake_harness
        with TemporaryDirectory() as temp:
            path = Path(temp) / "comparison"
            args = (path, model, [task], ["off", "medium"], 3)
            self.assertEqual(collect(*args)["turns"], 6)
            run.assert_not_called()
            self.assertFalse(path.exists())
            self.assertEqual(collect(*args, execute=True)["digest"], "sample")
            self.assertEqual(run.call_count, 6)
            self.assertEqual((path / "profile.conf").read_text().strip(), "agent.execution_profile=medium")
            self.assertEqual(json.loads((path / "profile.json").read_text())["plan"]["model"], model)

    def test_matched_six_runs_and_mismatched_trials(self):
        with TemporaryDirectory() as temp:
            dirs = []
            for profile in ["off", "medium"]:
                directory = Path(temp) / profile
                directory.mkdir()
                dirs.append(directory)
                with (directory / "results.jsonl").open("w") as out:
                    for run in range(1, 7):
                        verdict = "FAIL" if profile == "off" and run == 1 else "PASS"
                        out.write(json.dumps(dict(scenario="a", model="ollama/qwen4:35b-a3b", run=run,
                                                  verdict=verdict, tokensIn=500, tokensOut=20, durationMs=10)) + "\n")
                        stats = dict(executionProfile=profile, firstLandedEdit=2)
                        trace = dict(metrics=dict(guardrails=stats, stopReason="COMPLETED"))
                        (directory / f"a__ollama-qwen4-35b-a3b__{run}.run.json").write_text(json.dumps(trace))
            result = compare(dirs)
            self.assertEqual(result["suggested_override"], "agent.execution_profile=medium")
            self.assertEqual(result["batches"][0]["pass_all_5"], 0.16667)
            self.assertEqual(result["batches"][1]["tokens_per_success"], 520)
            with (dirs[1] / "results.jsonl").open("a") as out:
                out.write(json.dumps(dict(scenario="a", model="ollama/qwen4:35b-a3b", run=7, verdict="PASS")))
            with self.assertRaises(ValueError):
                compare(dirs)


if __name__ == "__main__":
    unittest.main()

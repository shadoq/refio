// Every benchmark task that is measured by behaviour checks.
import type { CheckSuite } from "../lib/types";
import { suite as cpu } from "./app-cpu6502-lab";
import { suite as terminal } from "./app-terminal-os";
import { suite as sql } from "./app-tiny-sql-engine";
import { suite as cipher } from "./education-cipher-machine";
import { suite as crdt } from "./education-crdt-collab";
import { suite as git } from "./education-git-internals";
import { suite as quantum } from "./education-quantum-circuits";
import { suite as engine } from "./engine-3d-web";
import { suite as repair } from "./fix-broken-app";
import { suite as blackHole } from "./graphics-black-hole";
import { suite as worldMap } from "./graphics-world-map";
import { suite as mars } from "./simulation-mars-mission";

export const SUITES: CheckSuite[] = [sql, cpu, terminal, git, crdt, quantum, cipher, mars, worldMap, blackHole, engine, repair];

export function suiteFor(taskId: string): CheckSuite | undefined {
  return SUITES.find((s) => s.taskId === taskId);
}

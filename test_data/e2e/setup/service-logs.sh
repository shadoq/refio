#!/usr/bin/env bash
# Writes logs/<service>.log for three services, 40 lines each, with 7 ERROR lines for web, 4 for
# api and 2 for worker (WARN and INFO lines around them). Generated here because the repository
# ignores *.log files, so they cannot live in the fixture.
set -euo pipefail
mkdir -p logs
awk 'BEGIN {
    split("web:7 api:4 worker:2", spec, " ")
    for (k in spec) {
        split(spec[k], p, ":"); svc = p[1]; errs = p[2] + 0; file = "logs/" svc ".log"; n = 0
        for (i = 1; i <= 40; i++) {
            lvl = "INFO"
            if (i % 5 == 0 && n < errs) { lvl = "ERROR"; n++ } else if (i % 7 == 0) lvl = "WARN"
            printf "2026-12-01T09:%02d:00Z %s %s request %d done\n", i, lvl, svc, i > file
        }
        close(file)
    }
}'

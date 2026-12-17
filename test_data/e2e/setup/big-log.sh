#!/usr/bin/env bash
# Writes logs/app.log: 40000 lines, every 97th one WARN (412 of them), exactly one FATAL (line
# 23456, request id req-7f3a91), the rest INFO. Too big to read whole; the agent has to search it.
set -euo pipefail
mkdir -p logs
awk 'BEGIN {
    for (i = 1; i <= 40000; i++) {
        lvl = (i == 23456) ? "FATAL" : ((i % 97 == 0) ? "WARN" : "INFO")
        id = (i == 23456) ? "req-7f3a91" : sprintf("req-%06d", i)
        printf "2026-12-01T10:%02d:%02dZ %s %s handled path=/api/items/%d in %dms\n", int(i / 60) % 60, i % 60, lvl, id, i, (i * 7) % 900
    }
}' > logs/app.log

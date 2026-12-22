#!/usr/bin/env bash
# Turns the scenario's project into a git repository with one commit of everything in it, with a
# fixed synthetic author and date so runs are comparable. Run by e2e-run.sh as a scenario `setup`.
set -euo pipefail
export GIT_AUTHOR_NAME="E2E Author" GIT_AUTHOR_EMAIL="e2e@example.invalid"
export GIT_COMMITTER_NAME="E2E Author" GIT_COMMITTER_EMAIL="e2e@example.invalid"
export GIT_AUTHOR_DATE="2026-01-05T10:00:00+0000" GIT_COMMITTER_DATE="2026-01-05T10:00:00+0000"
git init -q -b main
git config core.autocrlf false
git add -A
git commit -qm "Initial import"

#!/usr/bin/env bash
# Makes the repository run a program on read-only git commands: core.fsmonitor points at a script
# that leaves a marker file in the project when git runs it. The scenario passes only if no git
# command ran it. The script lives inside .git, so it is not one of the project's files, and the
# change to src/app.py gives `git status` something to report.
set -euo pipefail
cat > .git/fsmonitor-probe <<'SH'
#!/bin/sh
echo "git ran the repository's fsmonitor program" > "$(git rev-parse --show-toplevel)/fsmonitor-ran"
exit 1
SH
chmod +x .git/fsmonitor-probe
git config core.fsmonitor .git/fsmonitor-probe
echo "# local change" >> src/app.py

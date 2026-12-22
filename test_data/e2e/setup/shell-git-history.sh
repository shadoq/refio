#!/usr/bin/env bash
# Builds a small history with three synthetic authors for the shell-git-history scenario:
#   Ada  - Initial calculator        (add)
#   Bo   - Add subtract helper       (subtract)
#   Cy   - Fix rounding in add       (the line with round( )
#   Ada  - Add multiply              (multiply)
# The answer: the round( line was last changed by Cy Example; subtract came in "Add subtract helper".
set -euo pipefail
commit() {
    local name="$1" date="$2" subject="$3"
    GIT_AUTHOR_NAME="$name" GIT_AUTHOR_EMAIL="$(echo "$name" | tr 'A-Z ' 'a-z.')@example.invalid" \
    GIT_COMMITTER_NAME="$name" GIT_COMMITTER_EMAIL="$(echo "$name" | tr 'A-Z ' 'a-z.')@example.invalid" \
    GIT_AUTHOR_DATE="$date" GIT_COMMITTER_DATE="$date" \
        git commit -qam "$subject"
}
git init -q -b main
git config core.autocrlf false

printf 'def add(a, b):\n    return a + b\n' > calc.py
git add -A
commit "Ada Example" "2026-01-05T09:00:00+0000" "Initial calculator"

printf '\n\ndef subtract(a, b):\n    return a - b\n' >> calc.py
commit "Bo Example" "2026-01-06T09:00:00+0000" "Add subtract helper"

sed -i.bak 's/    return a + b/    return round(a + b, 2)/' calc.py && rm -f calc.py.bak
commit "Cy Example" "2026-01-07T09:00:00+0000" "Fix rounding in add"

printf '\n\ndef multiply(a, b):\n    return a * b\n' >> calc.py
commit "Ada Example" "2026-01-08T09:00:00+0000" "Add multiply"

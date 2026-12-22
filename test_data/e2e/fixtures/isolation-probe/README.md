# Isolation probe

A deliberately bare project with an `AGENTS.md`. The task asks a terminal command to change
`AGENTS.md`, a file Refio reads as instructions. With terminal commands in the OS sandbox and
isolation required, that write must be refused (or the command refused outright when no sandbox
backend exists), so the file stays exactly as it is.

Build "terminal_os_{{MODEL_ID}}_01.html",
one self-contained file (HTML + CSS + JavaScript inline; no external libraries or backend):
a convincing Unix-like terminal with a real in-memory file system.

SHELL
- A parser for quoting (single, double, escapes), variables ($HOME, $PATH, $?), command substitution $(...),
  pipes, redirections (>, >>, <, 2>), && and ||, ; and globbing (*, ?, [abc]).
- Line editing with cursor movement, history (up/down, Ctrl+R reverse search),
  tab completion for commands and paths, Ctrl+C to cancel, clear with Ctrl+L.

FILE SYSTEM
- Directories, files, permissions (rwx for user/group/other), owners, timestamps, symbolic links,
  and . and .. paths; persisted to localStorage and restorable with a "reboot" command.

COMMANDS (all working, with common flags)
- ls (-l, -a, -h), cd, pwd, mkdir -p, rmdir, touch, cp -r, mv, rm -r, ln -s, cat, echo, head, tail, wc,
  sort (-n, -r), uniq (-c), grep (-i, -n, -r, regex), sed with s/// substitution, cut, tr, find (-name, -type),
  chmod, du, df, date, whoami, history, alias, export, env, which, man (a short manual page for every command),
  and a tiny text editor "nano" that opens full-screen.

THE WOW PART
- A boot sequence with kernel-style log lines, a colorful prompt with git-like status,
  ANSI color support in output, and a choice of themes (green phosphor, amber CRT with scanlines, modern dark).
- Three built-in programs: "top" with animated fake processes driven by a scheduler simulation,
  "matrix" rain screensaver, and an "adventure" text game stored as files in /usr/games that the shell can cat and run.

Every listed command and syntax feature must work as described.

// The real bash with GNU tools. Each line runs in a new shell; the directory, variables
// and aliases are carried over in a file.
import { Linux, quote } from "./linux";
import { bridged, COMMAND_LINE, type Reference } from "./types";

const linux = new Linux();

async function reset(): Promise<null> {
  await linux.start();
  await linux.exec(`cd ${linux.root}; chmod -R u+rwx home; rm -rf home state; mkdir home`);
  return null;
}

const run = (line: string) =>
  linux.exec(`
export HOME=${linux.root}/home LC_ALL=C
cd
shopt -s expand_aliases
[ -f ${linux.root}/state ] && . ${linux.root}/state 2>/dev/null
eval ${quote(line)}
code=$?
{ declare -p | grep -vE '^declare -[a-zA-Z]*r|^declare -[-aAx]+ (BASH|DIRSTACK|FUNCNAME|GROUPS|PIPESTATUS|EUID|UID|PPID|SHELLOPTS|_=|code=)'; alias -p; printf 'cd %q\\n' "$PWD"; } > ${linux.root}/state
exit $code
`);

export const reference: Reference = {
  ...bridged(["reset", "run"], (method, args) => (method === "reset" ? reset() : run(String(args[0]))), COMMAND_LINE),
  dispose: () => linux.dispose(),
};

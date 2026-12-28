// The real git in throwaway directories.
import { Linux, quote } from "./linux";
import { bridged, COMMAND_LINE, type Reference } from "./types";

const linux = new Linux();
let count = 0;
let clock = 1_700_000_000;

const repo = () => `${linux.root}/repo`;

async function inRepo(script: string) {
  // Every commit gets its own second, so that no two are equal by accident.
  const date = `"${++clock} +0000"`;
  return linux.exec(`
export GIT_CONFIG_NOSYSTEM=1 GIT_CONFIG_GLOBAL=${linux.root}/gitconfig GIT_CEILING_DIRECTORIES=${linux.root}
export GIT_EDITOR=true GIT_AUTHOR_DATE=${date} GIT_COMMITTER_DATE=${date} LC_ALL=C.UTF-8
cd ${repo()}
${script}`);
}

async function reset(): Promise<null> {
  await linux.start();
  await linux.exec(`cd ${linux.root}; rm -rf repo; mkdir repo
printf '[user]\\nname=Ada\\nemail=ada@example.com\\n[init]\\ndefaultBranch=main\\n[core]\\nquotepath=false\\n' > gitconfig`);
  return null;
}

export const reference: Reference = {
  ...bridged(
    ["reset", "run", "writeFile", "readFile", "resolve", "exportState", "importState"],
    async (method, args) => {
      const [a, b] = args.map(String);
      switch (method) {
        case "reset":
          return reset();
        case "run": {
          const r = await inRepo(a);
          return { output: r.stdout + r.stderr, exitCode: r.exitCode };
        }
        case "writeFile":
          await inRepo(`mkdir -p "$(dirname ${quote(a)})"; printf %s ${quote(b)} > ${quote(a)}`);
          return null;
        case "readFile": {
          const r = await inRepo(`cat ${quote(a)}`);
          return r.exitCode === 0 ? r.stdout : null;
        }
        case "resolve": {
          const r = await inRepo(`git rev-parse --verify --quiet ${quote(a)}`);
          return r.exitCode === 0 ? r.stdout.trim() : null;
        }
        case "exportState": {
          const copy = `${linux.root}/export-${++count}`;
          await linux.exec(`cp -r ${repo()} ${copy}`);
          return copy;
        }
        default:
          await linux.exec(`rm -rf ${repo()}; cp -r ${a} ${repo()}`);
          return null;
      }
    },
    COMMAND_LINE,
  ),
  dispose: () => linux.dispose(),
};

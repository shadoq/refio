"""Print failed tests from the Gradle XML results as GitHub annotations.

The Gradle log of a full check runs to over 100 000 lines and can only be read when signed in;
annotations show the failed tests on the summary page of the run.
"""
import glob
import shutil
import sys
import xml.etree.ElementTree as ET

# GitHub shows at most 10 error annotations per step.
MAX_ANNOTATIONS = 10
MESSAGE_CHARS = 600


def escape(text, is_property=False):
    text = text.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
    return text.replace(":", "%3A").replace(",", "%2C") if is_property else text


def failed_tests(root):
    for path in sorted(glob.glob(f"{root}/*/build/test-results/test/*.xml")):
        try:
            suite = ET.parse(path).getroot()
        except ET.ParseError as error:
            yield path, f"unreadable result file (was the disk full?): {error}"
            continue
        for case in suite.iter("testcase"):
            for problem in case.findall("failure") + case.findall("error"):
                name = f"{case.get('classname', '').rsplit('.', 1)[-1]} > {case.get('name')}"
                yield name, problem.get("message") or (problem.text or "").strip()


def main():
    root = sys.argv[1] if len(sys.argv) > 1 else "."
    failures = list(failed_tests(root))
    for name, message in failures[:MAX_ANNOTATIONS]:
        print(f"::error title={escape(name, True)}::{escape(message[:MESSAGE_CHARS])}")
    for name, _ in failures[MAX_ANNOTATIONS:]:
        print(f"also failed: {name}")
    free_gb = shutil.disk_usage(root).free / 1e9
    print(f"::notice title=Failed tests::{len(failures)} failed, {free_gb:.1f} GB of disk space left")


if __name__ == "__main__":
    main()

"""Check AndroidJUnitRunner's raw output even when adb itself exits successfully."""

import sys
from pathlib import Path


def check_results(log):
    total = None
    passed = 0
    started = None
    status = {}
    lines = [line for line in log.splitlines() if line.strip()]
    exits = [line for line in lines if line.startswith("INSTRUMENTATION_CODE:")]
    if exits != ["INSTRUMENTATION_CODE: -1"]:
        raise ValueError("Expected one successful instrumentation exit.")
    for line in lines:
        if line.startswith("INSTRUMENTATION_STATUS: "):
            key, _, value = line.removeprefix("INSTRUMENTATION_STATUS: ").partition("=")
            status[key] = value
        elif line.startswith("INSTRUMENTATION_STATUS_CODE: "):
            name = (status.get("class"), status.get("test"))
            if not all(name) or status.get("current") != str(passed + 1):
                raise ValueError("Missing or out-of-order test result.")
            total = total or status.get("numtests")
            if not total or status.get("numtests") != total:
                raise ValueError("Missing or inconsistent test count.")
            if line == "INSTRUMENTATION_STATUS_CODE: 1" and started is None:
                started = name
            elif line == "INSTRUMENTATION_STATUS_CODE: 0" and started == name:
                passed += 1
                started = None
            else:
                raise ValueError(f"Failed, skipped or incomplete test {'.'.join(name)} ({line}).")
            status.clear()
        elif line.startswith(("INSTRUMENTATION_FAILED", "INSTRUMENTATION_ABORTED",
                              "INSTRUMENTATION_RESULT: shortMsg=", "FAILURES!!!")):
            raise ValueError("Instrumentation reported a failure or crash.")

    if not passed or status or started or total != str(passed):
        raise ValueError(f"Only {passed} of {total or 'unknown'} device tests passed.")
    # A successful instrumentation exit alone does not mean the JUnit suite passed.
    summary = f"OK ({passed} {'test' if passed == 1 else 'tests'})"
    if lines[-2:] != [summary, exits[0]]:
        raise ValueError("Missing or inconsistent final JUnit result.")
    return passed


if __name__ == "__main__":
    try:
        count = check_results(Path(sys.argv[1]).read_text())
    except (OSError, ValueError) as error:
        sys.exit(f"Android device tests failed: {error}")
    print(f"Android device tests passed: {count} of {count}")

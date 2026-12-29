"""Validate GitHub's source run before downloading any build artifacts."""

import json
import os
import sys


def source_run(run, repository_id, event, reviewed_fork_sha):
    if (run["path"] != ".github/workflows/android-verification.yml"
            or run["conclusion"] != "success"
            or run["event"] not in ("pull_request", "workflow_dispatch")):
        raise ValueError("Expected a successful Android verification run.")
    repo_id = run["head_repository"]["id"]
    if repo_id != repository_id:
        if event != "workflow_dispatch" or not reviewed_fork_sha or reviewed_fork_sha != run["head_sha"]:
            raise ValueError("A fork requires manual signing with the full reviewed commit SHA.")
    return {key: run[key] for key in ("id", "run_number", "head_sha", "head_branch")} | {"repo_id": repo_id}


if __name__ == "__main__":
    print(json.dumps(source_run(json.load(sys.stdin), int(os.environ["GITHUB_REPOSITORY_ID"]),
                                os.environ["GITHUB_EVENT_NAME"], os.environ.get("REVIEWED_FORK_SHA"))))

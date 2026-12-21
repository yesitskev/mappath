#!/usr/bin/env bash
# Runs the Publish workflow on GitHub as a dry run and waits for the result. Nothing is uploaded to Maven Central.
#
# Usage: scripts/publish-dry-run.sh [branch]   (defaults to the current branch, which must be pushed)
set -euo pipefail

cd "$(dirname "$0")/.."
workflow=publish.yml
branch="${1:-$(git branch --show-current)}"

if [[ -z "$branch" ]]; then
  echo "Not on a branch. Pass one: $0 <branch>" >&2
  exit 1
fi

if ! git fetch --quiet origin "$branch"; then
  echo "Branch '$branch' is not on GitHub. Push it first: git push -u origin $branch" >&2
  exit 1
fi

# Without this input a manual run is a real publish.
if ! git show "FETCH_HEAD:.github/workflows/$workflow" | grep -q '^ *dry_run:'; then
  echo "$workflow on '$branch' has no dry-run mode, so running it would publish for real. Stopping." >&2
  exit 1
fi

latest_run() {
  gh run list --workflow "$workflow" --branch "$branch" --event workflow_dispatch --limit 1 \
    --json databaseId --jq '.[0].databaseId // 0'
}

previous="$(latest_run)"
echo "Starting a dry run of $workflow on '$branch' ($(git rev-parse --short FETCH_HEAD))"
gh workflow run "$workflow" --ref "$branch" -f dry_run=true

run="$previous"
for _ in {1..30}; do
  run="$(latest_run)"
  [[ "$run" != "$previous" ]] && break
  sleep 2
done
if [[ "$run" == "$previous" ]]; then
  echo "The run did not appear within a minute. Check: gh run list --workflow $workflow" >&2
  exit 1
fi

gh run view "$run" --json url --jq .url
if gh run watch "$run" --exit-status --interval 10; then
  echo "Dry run passed: signing and the Maven Central login both work."
else
  echo "Dry run failed:" >&2
  gh run view "$run" --log-failed | tail -40 >&2
  exit 1
fi

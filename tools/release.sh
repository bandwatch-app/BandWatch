#!/usr/bin/env bash
# Builds, signs, publishes and checks a release of the current main branch.
#   tools/release.sh                    release main
#   tools/release.sh --test OUTPUT_APK  sign a build of the current pushed branch, without publishing it
# See "Releasing" in AGENTS.md for what it needs. The signing key never leaves this machine.
set -euo pipefail

repo="bandwatch-app/BandWatch"
key_file="${BANDWATCH_KEY_FILE:-$HOME/.bandwatch/bandwatch-signing-key.txt}"
test_output=""
if [[ "${1:-}" == "--test" ]]; then
  test_output="${2:?Usage: tools/release.sh --test OUTPUT_APK}"
  [[ "$test_output" == /* ]] || test_output="$PWD/$test_output"
elif [[ $# -gt 0 ]]; then
  echo "ERROR: Unknown option $1" >&2
  exit 1
fi
root="$(cd "$(dirname "$0")/.." && pwd)"
cd "$root"

fail() { echo "ERROR: $*" >&2; exit 1; }

[[ -f "$key_file" ]] || fail "Signing key not found at $key_file. Ask the owner for it. Do not make a new one."
[[ -z "$(git status --porcelain)" ]] || fail "Commit or set aside your changes first."

branch=main
[[ -z "$test_output" ]] || branch="$(git symbolic-ref --short HEAD)"
git fetch -q origin "$branch"
commit="$(git rev-parse FETCH_HEAD)"
[[ "$(git rev-parse HEAD)" == "$commit" ]] || fail "Switch to an up-to-date $branch first, and push it."
version="$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' app/build.gradle.kts | head -1)"
[[ -n "$version" ]] || fail "Could not read versionName."
[[ -z "$(git ls-remote --tags origin "refs/tags/v$version")" ]] || fail "v$version is already released. Raise the version."

# Starts a workflow on $branch and waits for that run to pass.
run_workflow() {
  local file="$1" before run state
  before="$(gh api "repos/$repo/actions/workflows/$file/runs?per_page=1" --jq '.workflow_runs[0].id // 0')"
  gh api -X POST "repos/$repo/actions/workflows/$file/dispatches" -f "ref=$branch" >/dev/null
  echo "Started $file"
  for _ in $(seq 90); do
    sleep 10
    run="$(gh api "repos/$repo/actions/workflows/$file/runs?per_page=1&event=workflow_dispatch" --jq '.workflow_runs[0].id // 0')"
    [[ "$run" -gt "$before" ]] || continue
    state="$(gh api "repos/$repo/actions/runs/$run" --jq '"\(.status) \(.conclusion)"')"
    case "$state" in
      "completed success") echo "Passed $file"; return ;;
      completed*) fail "$file failed: https://github.com/$repo/actions/runs/$run" ;;
    esac
  done
  fail "$file did not finish in 15 minutes."
}

work="$(mktemp -d)"
trap 'git worktree remove --force "$work/signed" 2>/dev/null || true; git branch -qD "signed-release-$$" 2>/dev/null || true; rm -rf "${work:?}"' EXIT

echo "Building v$version from $commit"
run_workflow release-apk.yml

git fetch -q origin release-build
[[ "$(git show FETCH_HEAD:source-commit.txt)" == "$commit" ]] || fail "The build is for a different commit. Run this again."
git show FETCH_HEAD:BandWatch-unsigned.apk > "$work/unsigned.apk"
RELEASE_SIGNING_KEY="$(cat "$key_file")" tools/sign_release.sh "$work/unsigned.apk" "$work/BandWatch.apk"

if [[ -n "$test_output" ]]; then
  cp "$work/BandWatch.apk" "$test_output"
  echo "Test build of v$version: $test_output (not published)"
  exit
fi

# One commit without history, so old APKs can't be downloaded from the branch.
git worktree add -q --detach "$work/signed" HEAD
git -C "$work/signed" checkout -q --orphan "signed-release-$$"
git -C "$work/signed" rm -rfq .
cp "$work/BandWatch.apk" "$work/signed/BandWatch.apk"
echo "$commit" > "$work/signed/source-commit.txt"
git -C "$work/signed" add -f BandWatch.apk source-commit.txt
git -C "$work/signed" commit -q -m "Signed BandWatch v$version"
git -C "$work/signed" push -q --force origin HEAD:refs/heads/signed-release

run_workflow publish-release.yml

curl -fsSL -o "$work/download.apk" "https://github.com/$repo/releases/download/v$version/BandWatch.apk"
cmp "$work/BandWatch.apk" "$work/download.apk" || fail "The published file does not match the signed one."
echo "Published https://github.com/$repo/releases/tag/v$version"

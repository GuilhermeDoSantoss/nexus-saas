#!/usr/bin/env bash
# Self-test of the pre-push gate (INC-02), in a disposable repository with a disposable bare
# remote: nothing here is ever published anywhere else.
#
# Proves, with the real Gitleaks image pinned in CI:
#   1. a clean push is published;
#   2. a commit carrying a credential-like value is refused and the remote is unchanged;
#   3. removing the value in a later commit does not help: the pushed history still carries it, on
#      an existing branch and on a new one;
#   4. a scanner failure (not a finding) also refuses the push: only exit code 0 passes, and only
#      when the scanner reports having read the commits;
#   5. once the commit is dropped locally, the push is published again.
# The credential is generated at run time from random bytes, so no such value exists in the
# repository for any scanner to find. Run from the repository root; needs git and docker.
set -euo pipefail

root=$(git rev-parse --show-toplevel)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
failures=0
check() { # check <label> <expected: pass|block> <exit status>
  local outcome=pass
  [ "$3" -eq 0 ] || outcome=block
  if [ "$outcome" = "$2" ]; then
    printf 'PASS  %s\n' "$1"
  else
    printf 'FAIL  %s (expected %s, got %s)\n' "$1" "$2" "$outcome"
    failures=$((failures + 1))
  fi
}
push() { (cd "$work/clone" && git push -q origin HEAD:main 2>"$work/push.log"); }
remote_head() { git -C "$work/remote.git" rev-parse --verify -q refs/heads/main || echo none; }

git init -q --bare "$work/remote.git"
git clone -q "$work/remote.git" "$work/clone" 2>/dev/null
cd "$work/clone"
git config user.email "gate@example.com"
git config user.name "Pre-push gate self-test"
mkdir -p scripts/git-hooks .github/workflows
cp "$root/scripts/git-hooks/pre-push" scripts/git-hooks/pre-push
grep '^  GITLEAKS_IMAGE:' "$root/.github/workflows/ci.yml" > .github/workflows/ci.yml
git config core.hooksPath scripts/git-hooks
# Only the secret gate here: the naming and build gates need the whole project and are run by CI.
export NEXUS_PRE_PUSH_GATES=secrets

echo "notes" > README.md
git add -A && git commit -q -m "chore: start"
push && status=0 || status=$?
check "a clean first push is published" pass "$status"
published=$(remote_head)

# A synthetic AWS-style access key id (prefix + 16 characters), assembled at run time. The length is
# checked so the fixture can never silently degrade into a value no scanner would flag.
key="AKI""A$(LC_ALL=C tr -dc 'A-Z2-7' </dev/urandom 2>/dev/null | head -c 16 || true)"
[ "${#key}" -eq 20 ] || { printf 'FAIL  could not build the synthetic key\n'; exit 1; }
printf 'aws_access_key_id = %s\n' "$key" > settings.ini
git add settings.ini && git commit -q -m "chore: add settings"
push && status=0 || status=$?
check "a commit carrying a credential is refused" block "$status"
[ "$(remote_head)" = "$published" ] && printf 'PASS  the remote is unchanged\n' \
  || { printf 'FAIL  the remote moved\n'; failures=$((failures + 1)); }

git rm -q settings.ini && git commit -q -m "chore: remove settings"
push && status=0 || status=$?
check "deleting it in a later commit is still refused (history carries it)" block "$status"

# A new branch has no remote commit to start from: the hook scans every commit no remote branch has.
(cd "$work/clone" && git push -q origin HEAD:refs/heads/feature 2>"$work/push.log") && status=0 || status=$?
check "the same history pushed as a new branch is refused" block "$status"
git -C "$work/remote.git" rev-parse --verify -q refs/heads/feature >/dev/null \
  && { printf 'FAIL  the new branch was created\n'; failures=$((failures + 1)); } \
  || printf 'PASS  the new branch was not created\n'

# Scanner failure: a docker that runs but whose scan exits 2 must block, never pass.
mkdir -p "$work/bin"
cat > "$work/bin/docker" <<'FAKE'
#!/usr/bin/env bash
[ "$1" = "info" ] && exit 0
exit 2
FAKE
chmod +x "$work/bin/docker"
git reset -q --hard "$published"
echo "more notes" >> README.md && git commit -q -am "docs: more notes"
PATH="$work/bin:$PATH" push && status=0 || status=$?
check "a scanner failure (exit 2) is refused" block "$status"

# A scanner that exits 0 without reading any commit is no clean scan either.
cat > "$work/bin/docker" <<'FAKE'
#!/usr/bin/env bash
[ "$1" = "info" ] && exit 0
echo "0 commits scanned." >&2
exit 0
FAKE
PATH="$work/bin:$PATH" push && status=0 || status=$?
check "a scan that read no commit (exit 0) is refused" block "$status"

push && status=0 || status=$?
check "after dropping the commit locally, the clean push is published" pass "$status"
[ "$(remote_head)" = "$(git rev-parse HEAD)" ] && printf 'PASS  the remote has the clean commit\n' \
  || { printf 'FAIL  the remote does not have the clean commit\n'; failures=$((failures + 1)); }

if [ "$failures" -gt 0 ]; then
  printf '%s check(s) failed\n' "$failures"
  exit 1
fi
printf 'All pre-push gate checks passed.\n'

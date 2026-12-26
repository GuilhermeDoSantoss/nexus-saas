#!/usr/bin/env bash
# Points this clone's git hooks at the versioned scripts/git-hooks directory (INC-02), so the
# pre-push gate runs on every push from this clone. Idempotent; run once per clone.
#
# Why core.hooksPath and not a copy into .git/hooks: the hook then changes with the repository and
# is reviewed like code; a copy would go stale silently.
set -euo pipefail
root=$(git rev-parse --show-toplevel)
chmod +x "$root/scripts/git-hooks/pre-push"
git -C "$root" config core.hooksPath scripts/git-hooks
printf 'Installed: core.hooksPath = %s\n' "$(git -C "$root" config core.hooksPath)"
printf 'The pre-push gate runs: secrets (Gitleaks), naming, build (./gradlew clean check).\n'

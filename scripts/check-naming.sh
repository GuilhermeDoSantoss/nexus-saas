#!/bin/sh
# Naming gate (see .junie/guidelines_git.md, section 1): work is organised by business capability,
# never by numbered chronological labels. Fails when tracked or untracked (non-ignored) files
# contain such a label.
set -eu

cd "$(dirname "$0")/.."

pattern='\b(fase|phase|etapa|stage)\s*[0-9]+'

# No exclusion list: the rule has no exceptions (.junie/guidelines_git.md).
# git grep exits 1 when nothing matches; any higher status is a real failure and must not pass.
status=0
matches=$(git grep -n -i -E --untracked "$pattern" -- .) || status=$?
if [ "$status" -gt 1 ]; then
  echo "error: naming gate could not search the repository (git grep exit $status)" >&2
  exit 2
fi

if [ -n "$matches" ]; then
  echo "error: numbered chronological labels are not allowed:" >&2
  echo "$matches" >&2
  exit 1
fi

echo "naming gate: no numbered chronological label found."

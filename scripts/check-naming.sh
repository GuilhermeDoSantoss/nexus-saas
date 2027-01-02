#!/bin/sh
# Gate de nomenclatura (ver .junie/guidelines_git.md, seção 1): o trabalho é organizado por
# capacidade de negócio, nunca por rótulos cronológicos numerados. Falha quando um arquivo
# versionado, ou um novo que não esteja ignorado, contém um rótulo desses.
set -eu

cd "$(dirname "$0")/.."

pattern='\b(fase|phase|etapa|stage)\s*[0-9]+'

# Sem lista de exclusões: a regra não tem exceções (.junie/guidelines_git.md). O git grep sai com 1
# quando nada é encontrado; qualquer status maior é uma falha de verdade e não pode passar.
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

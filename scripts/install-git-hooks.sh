#!/usr/bin/env bash
# Aponta os hooks de Git deste clone para o diretório versionado scripts/git-hooks (INC-02), para o
# gate de pré-push rodar em todo push que sai daqui. Pode ser repetido sem efeito; basta uma vez por
# clone.
#
# Por que core.hooksPath, e não uma cópia em .git/hooks: assim o hook muda junto com o repositório e
# passa por revisão como o código. Uma cópia ficaria desatualizada em silêncio.
set -euo pipefail
root=$(git rev-parse --show-toplevel)
chmod +x "$root/scripts/git-hooks/pre-push"
git -C "$root" config core.hooksPath scripts/git-hooks
printf 'Installed: core.hooksPath = %s\n' "$(git -C "$root" config core.hooksPath)"
printf 'The pre-push gate runs: secrets (Gitleaks), naming, build (./gradlew clean check).\n'

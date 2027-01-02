#!/usr/bin/env bash
# Autoteste do gate de pré-push (INC-02), num repositório descartável com um remoto descartável:
# nada daqui é publicado em outro lugar.
#
# Prova, com a imagem real do Gitleaks que o CI fixa:
#   1. um push limpo é publicado;
#   2. um commit que traz um valor parecido com credencial é recusado, e o remoto não muda;
#   3. tirar o valor num commit posterior não resolve: o histórico enviado ainda o carrega, numa
#      branch existente e numa nova;
#   4. uma falha do verificador (que não é um achado) também recusa o push: só passa o código de
#      saída 0, e só quando o verificador informa ter lido os commits;
#   5. retirado o commit localmente, o push volta a ser publicado.
# A credencial é gerada na execução a partir de bytes aleatórios, então nenhum valor assim existe no
# repositório para um verificador encontrar. Rode da raiz do repositório; precisa de git e docker.
set -euo pipefail

root=$(git rev-parse --show-toplevel)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
failures=0
check() { # check <rótulo> <esperado: pass|block> <código de saída>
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
# Aqui, só o gate de segredos: os de nomenclatura e de build precisam do projeto inteiro, e o CI os
# roda.
export NEXUS_PRE_PUSH_GATES=secrets

echo "notes" > README.md
git add -A && git commit -q -m "chore: start"
push && status=0 || status=$?
check "a clean first push is published" pass "$status"
published=$(remote_head)

# Um identificador sintético de chave de acesso no estilo da AWS (prefixo e 16 caracteres), montado
# na execução. O tamanho é conferido, para o valor nunca virar, em silêncio, um que nenhum
# verificador acusaria.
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

# Uma branch nova não tem commit remoto de onde partir: o hook examina todo commit que nenhuma
# branch remota tem.
(cd "$work/clone" && git push -q origin HEAD:refs/heads/feature 2>"$work/push.log") && status=0 || status=$?
check "the same history pushed as a new branch is refused" block "$status"
git -C "$work/remote.git" rev-parse --verify -q refs/heads/feature >/dev/null \
  && { printf 'FAIL  the new branch was created\n'; failures=$((failures + 1)); } \
  || printf 'PASS  the new branch was not created\n'

# Falha do verificador: um docker que roda, mas cuja análise sai com 2, tem de barrar, nunca deixar
# passar.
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

# Um verificador que sai com 0 sem ter lido commit nenhum também não é uma análise limpa.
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

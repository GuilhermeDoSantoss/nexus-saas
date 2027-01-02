#!/usr/bin/env bash
# Renderiza os diagramas de arquitetura do Nexus SaaS a partir dos fontes em texto.
#
#   docs/architecture/diagrams/source/NN-name.mmd      um fonte Mermaid por diagrama
#   docs/architecture/diagrams/source/theme/           identidade visual (veja abaixo)
#   docs/architecture/diagrams/rendered/               NN-name.{light,dark}.{svg,png}
#
# Uso:
#   scripts/render-diagrams.sh                 renderiza todos os diagramas (4 arquivos cada)
#   scripts/render-diagrams.sh NN-name ...     renderiza só os diagramas nomeados
#   scripts/render-diagrams.sh --check         confere que rendered/ está completo e atualizado
#
# Requisitos: Node.js 22 com npm, e um executável do Chrome ou do Chromium. Nada mais é instalado na
# máquina e nada é instalado dentro do repositório.
#
# Por que a versão da ferramenta é fixada
#   A posição de cada caixa e de cada linha é calculada pelo Mermaid na renderização. Outra versão
#   dele pode mover elementos, quebrar um rótulo em outro ponto ou renomear uma variável de tema, o
#   que transformaria uma mudança sem relação em um diff de todas as imagens. O mermaid-cli declara
#   `mermaid` e `puppeteer` como faixas de versão, e por isso os dois também são fixados aqui. Os
#   pacotes transitivos não são travados: um lockfile teria de ficar no repositório, onde o scanner
#   de dependências do pipeline trataria uma ferramenta de documentação como código da aplicação.
#
# Como os dois temas saem de um fonte só
#   Um fonte nunca contém uma cor. Ele só atribui classes semânticas (implemented, planned,
#   validation, future, person, external, neutral, note, boundary...). Para cada tema o script monta
#   uma cópia temporária do fonte e
#     1. acrescenta theme/<theme>.classes.mmd, as linhas classDef que dão a essas classes as cores e
#        os estilos de borda (só em fluxogramas: classDef é sintaxe de flowchart);
#     2. passa theme/<theme>.json como configuração do Mermaid (tema base + themeVariables), que
#        colore tudo o que uma classe não alcança: tela, linhas, rótulos, outros tipos de diagrama;
#     3. passa theme/shared.css, regras estruturais iguais nos dois temas;
#     4. define uma cor de fundo explícita, para uma imagem aberta sozinha ficar certa.
#
# Como --check decide que uma imagem está desatualizada
#   As datas de modificação não sobrevivem a um `git clone`, então "o fonte é mais novo" é decidido
#   pelo conteúdo: a renderização registra, por diagrama, um SHA-256 sobre o fonte, os arquivos de
#   tema e a receita em rendered/source-fingerprints.txt. --check renderiza tudo de novo em um
#   diretório temporário (o que prova que todo fonte ainda renderiza com a ferramenta fixada) e
#   falha quando falta uma saída, uma impressão digital é diferente ou uma imagem não tem fonte. Os
#   bytes das imagens não são comparados: o texto é medido com as fontes da máquina que renderiza,
#   então as coordenadas só se reproduzem na mesma máquina (veja
#   docs/architecture/diagrams/README.md).
#
# Variáveis de ambiente:
#   NEXUS_DIAGRAMS_CHROMIUM     caminho do executável do Chrome/Chromium. Padrão: o primeiro entre
#                               PUPPETEER_EXECUTABLE_PATH, CHROME_BIN, um Chromium do Playwright, um
#                               navegador encontrado no PATH e os lugares habituais do macOS.
#   NEXUS_DIAGRAMS_TOOLING_DIR  onde o mermaid-cli é instalado. Padrão:
#                               ${XDG_CACHE_HOME:-$HOME/.cache}/nexus-saas/diagram-tooling
#   NEXUS_DIAGRAMS_NO_SANDBOX   1 inicia o Chromium com --no-sandbox, 0 mantém o sandbox. Padrão: 1
#                               como root ou no CI (onde o sandbox não consegue iniciar), 0 nos
#                               demais casos.
set -euo pipefail

readonly MERMAID_CLI_VERSION="12.2.0"
readonly MERMAID_VERSION="12.4.1"
readonly PUPPETEER_VERSION="25.19.0"

# Fator de escala do navegador, usado nos DOIS formatos. No PNG ele é a densidade de pixels. No SVG
# ele não muda nenhuma unidade, mas precisa ser o mesmo valor: o Mermaid dispõe um diagrama a partir
# de tamanhos de texto medidos no navegador, e esses diferem um pouco entre fatores de escala (o
# avanço das letras é arredondado para pixels do dispositivo), o bastante para mover caixas.
# Renderizar o SVG em 1 e o PNG em 2 produzia duas disposições diferentes do mesmo fonte.
readonly RENDER_SCALE="2"
readonly THEMES="light dark"
readonly OUTPUT_SUFFIXES="light.svg dark.svg light.png dark.png"

# Faz parte de toda impressão digital: mudar um valor aqui torna toda imagem renderizada
# desatualizada.
readonly RENDER_RECIPE="mermaid-cli=${MERMAID_CLI_VERSION};mermaid=${MERMAID_VERSION};scale=${RENDER_SCALE};light=#ffffff;dark=#0d1117"

REPOSITORY_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)"
readonly REPOSITORY_ROOT
readonly SOURCE_DIR="$REPOSITORY_ROOT/docs/architecture/diagrams/source"
readonly THEME_DIR="$SOURCE_DIR/theme"
readonly RENDERED_DIR="$REPOSITORY_ROOT/docs/architecture/diagrams/rendered"
readonly FINGERPRINT_FILE_NAME="source-fingerprints.txt"

WORK_DIR=""
MMDC=""
PUPPETEER_CONFIG=""

die() {
  echo "error: $*" >&2
  exit 1
}

cleanup() {
  if [ -n "$WORK_DIR" ] && [ -d "$WORK_DIR" ]; then
    rm -rf "$WORK_DIR"
  fi
}
trap cleanup EXIT

usage() {
  sed -n '2,14p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
}

# A cor de fundo de um tema. A variante clara fica sobre branco; a escura, sobre o fundo escuro do
# GitHub.
background_of() {
  case "$1" in
    light) echo "#ffffff" ;;
    dark) echo "#0d1117" ;;
    *) die "unknown theme: $1" ;;
  esac
}

# Imprime os nomes dos diagramas (o nome do arquivo sem .mmd), em ordem.
list_sources() {
  local file
  for file in "$SOURCE_DIR"/*.mmd; do
    [ -e "$file" ] || continue
    basename "$file" .mmd
  done | LC_ALL=C sort
}

# Imprime a primeira palavra-chave de uma definição de diagrama (flowchart, sequenceDiagram, ...),
# pulando linhas em branco, comentários %% e um bloco YAML opcional no início.
diagram_kind() {
  awk '
    /^[[:space:]]*$/ { next }
    /^[[:space:]]*%%/ { next }
    !started && /^---[[:space:]]*$/ { started = 1; front_matter = 1; next }
    front_matter && /^---[[:space:]]*$/ { front_matter = 0; next }
    front_matter { next }
    { started = 1; print $1; exit }
  ' "$1"
}

# SHA-256 sobre a receita de renderização e o conteúdo de toda entrada de um diagrama. O Node é
# usado em vez de sha256sum/shasum para o script se comportar igual no Linux e no macOS.
fingerprint_of() {
  node -e '
    const fs = require("node:fs");
    const crypto = require("node:crypto");
    const [recipe, ...files] = process.argv.slice(1);
    const hash = crypto.createHash("sha256");
    hash.update(recipe + "\n");
    for (const file of files) {
      hash.update(fs.readFileSync(file));
      hash.update("\0");
    }
    process.stdout.write(hash.digest("hex"));
  ' "$RENDER_RECIPE" \
    "$SOURCE_DIR/$1.mmd" \
    "$THEME_DIR/light.json" "$THEME_DIR/dark.json" \
    "$THEME_DIR/light.classes.mmd" "$THEME_DIR/dark.classes.mmd" \
    "$THEME_DIR/shared.css"
}

# A impressão digital registrada para um diagrama em um arquivo de impressões; vazia quando não há
# nenhuma.
recorded_fingerprint() {
  local file="$1" name="$2"
  [ -f "$file" ] || return 0
  awk -v name="$name" '$2 == name { print $1; exit }' "$file"
}

find_chromium() {
  local candidate name
  # Uma configuração explícita nunca é posta em dúvida: um caminho errado é um erro, e não um motivo
  # para escolher outro navegador em silêncio.
  for candidate in "${NEXUS_DIAGRAMS_CHROMIUM:-}" "${PUPPETEER_EXECUTABLE_PATH:-}" "${CHROME_BIN:-}"; do
    if [ -n "$candidate" ]; then
      [ -x "$candidate" ] || die "configured browser is not an executable file: $candidate"
      echo "$candidate"
      return 0
    fi
  done
  for candidate in \
    "${PLAYWRIGHT_BROWSERS_PATH:-/opt/pw-browsers}"/chromium-*/chrome-linux*/chrome \
    "$HOME"/.cache/ms-playwright/chromium-*/chrome-linux*/chrome \
    "$HOME"/Library/Caches/ms-playwright/chromium-*/chrome-mac*/*.app/Contents/MacOS/*; do
    if [ -f "$candidate" ] && [ -x "$candidate" ]; then
      echo "$candidate"
      return 0
    fi
  done
  for name in chromium chromium-browser google-chrome google-chrome-stable chrome; do
    if command -v "$name" > /dev/null 2>&1; then
      command -v "$name"
      return 0
    fi
  done
  for candidate in \
    "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome" \
    "/Applications/Chromium.app/Contents/MacOS/Chromium"; do
    if [ -x "$candidate" ]; then
      echo "$candidate"
      return 0
    fi
  done
  return 1
}

# Instala uma vez o mermaid-cli fixado, fora do repositório, e define MMDC.
ensure_tooling() {
  local base="${NEXUS_DIAGRAMS_TOOLING_DIR:-${XDG_CACHE_HOME:-$HOME/.cache}/nexus-saas/diagram-tooling}"
  local tooling_dir="$base/mermaid-cli-${MERMAID_CLI_VERSION}_mermaid-${MERMAID_VERSION}_puppeteer-${PUPPETEER_VERSION}"

  mkdir -p "$tooling_dir"
  tooling_dir="$(cd "$tooling_dir" && pwd -P)"
  case "$tooling_dir/" in
    "$REPOSITORY_ROOT"/*)
      die "the tooling directory must be outside the repository: $tooling_dir"
      ;;
  esac

  MMDC="$tooling_dir/node_modules/.bin/mmdc"
  if [ -x "$MMDC" ] && [ -f "$tooling_dir/.install-complete" ]; then
    return 0
  fi

  echo "Installing @mermaid-js/mermaid-cli $MERMAID_CLI_VERSION into $tooling_dir"
  rm -f "$tooling_dir/.install-complete"
  # `overrides` força as versões exatas mesmo onde o mermaid-cli pede uma faixa.
  cat > "$tooling_dir/package.json" << EOF
{
  "name": "nexus-saas-diagram-tooling",
  "private": true,
  "dependencies": {
    "@mermaid-js/mermaid-cli": "$MERMAID_CLI_VERSION",
    "mermaid": "$MERMAID_VERSION",
    "puppeteer": "$PUPPETEER_VERSION"
  },
  "overrides": {
    "mermaid": "$MERMAID_VERSION",
    "puppeteer": "$PUPPETEER_VERSION"
  }
}
EOF
  # Sem baixar navegador e sem scripts de instalação: o navegador é o que já está na máquina.
  (
    cd "$tooling_dir"
    PUPPETEER_SKIP_DOWNLOAD=true npm install --no-audit --no-fund --ignore-scripts --loglevel=error
  ) || die "npm install failed in $tooling_dir"
  [ -x "$MMDC" ] || die "mermaid-cli was installed but $MMDC is missing"
  touch "$tooling_dir/.install-complete"
}

# Escreve a configuração de início do Puppeteer (caminho do navegador e opção de sandbox) em
# WORK_DIR.
write_puppeteer_config() {
  local chromium="$1" no_sandbox="${NEXUS_DIAGRAMS_NO_SANDBOX:-}"
  if [ -z "$no_sandbox" ]; then
    if [ "$(id -u)" = "0" ] || [ -n "${CI:-}" ]; then
      no_sandbox="1"
    else
      no_sandbox="0"
    fi
  fi
  PUPPETEER_CONFIG="$WORK_DIR/puppeteer.json"
  node -e '
    const [executablePath, noSandbox] = process.argv.slice(1);
    const config = { executablePath, args: noSandbox === "1" ? ["--no-sandbox"] : [] };
    process.stdout.write(JSON.stringify(config, null, 2) + "\n");
  ' "$chromium" "$no_sandbox" > "$PUPPETEER_CONFIG"
}

# Garantias que valem para todo SVG publicado: texto de verdade, nada executável, nada buscado na
# rede e nenhum caminho da máquina que o renderizou.
verify_svg() {
  local svg="$1" problems=0 local_path
  if grep -q -i '<script' "$svg"; then
    echo "  $svg contains a <script> element" >&2
    problems=1
  fi
  if grep -q -i '<foreignObject' "$svg"; then
    echo "  $svg contains <foreignObject> (labels must be SVG text)" >&2
    problems=1
  fi
  if grep -q -i -E '@import|@font-face|file:/' "$svg"; then
    echo "  $svg references an external stylesheet, font or file" >&2
    problems=1
  fi
  # Os dois identificadores de namespace XML são nomes, e não endereços: nada é baixado deles.
  if sed -e 's#http://www\.w3\.org/2000/svg##g' -e 's#http://www\.w3\.org/1999/xlink##g' "$svg" \
    | grep -q -i -E '(https?:)?//[a-z0-9]'; then
    echo "  $svg references an external URL" >&2
    problems=1
  fi
  for local_path in "$WORK_DIR" "$REPOSITORY_ROOT" "${HOME:-}"; do
    if [ -n "$local_path" ] && [ "$local_path" != "/" ] && grep -q -F -e "$local_path/" "$svg"; then
      echo "  $svg contains a local file system path ($local_path)" >&2
      problems=1
    fi
  done
  return "$problems"
}

# render_diagram <nome> <diretório de saída>: escreve as quatro imagens de um diagrama.
render_diagram() {
  local name="$1" output_dir="$2"
  local source="$SOURCE_DIR/$name.mmd" kind theme composed background svg png

  kind="$(diagram_kind "$source")"
  [ -n "$kind" ] || {
    echo "  $source is empty" >&2
    return 1
  }

  for theme in $THEMES; do
    composed="$WORK_DIR/$name.$theme.mmd"
    background="$(background_of "$theme")"
    svg="$output_dir/$name.$theme.svg"
    png="$output_dir/$name.$theme.png"

    cat "$source" > "$composed"
    case "$kind" in
      flowchart | graph)
        printf '\n' >> "$composed"
        cat "$THEME_DIR/$theme.classes.mmd" >> "$composed"
        ;;
    esac

    # O id prefixa toda regra CSS e todo marcador do SVG; ele não pode começar com um dígito.
    "$MMDC" --quiet \
      --input "$composed" --output "$svg" --scale "$RENDER_SCALE" \
      --configFile "$THEME_DIR/$theme.json" --cssFile "$THEME_DIR/shared.css" \
      --puppeteerConfigFile "$PUPPETEER_CONFIG" \
      --backgroundColor "$background" --svgId "nexus-$name-$theme" --no-font-embed || return 1
    [ -s "$svg" ] || return 1
    verify_svg "$svg" || return 1

    "$MMDC" --quiet \
      --input "$composed" --output "$png" --scale "$RENDER_SCALE" \
      --configFile "$THEME_DIR/$theme.json" --cssFile "$THEME_DIR/shared.css" \
      --puppeteerConfigFile "$PUPPETEER_CONFIG" \
      --backgroundColor "$background" --svgId "nexus-$name-$theme" --no-font-embed || return 1
    [ -s "$png" ] || return 1
  done
}

# Reescreve o arquivo de impressões digitais: um valor novo para cada diagrama renderizado nesta
# execução, o valor registrado para os que não fizeram parte dela, e nenhuma linha para um diagrama
# que falhou (para --check o apontar) ou cujo fonte não existe mais.
write_fingerprints() {
  local rendered_names="$1" failed_names="$2" name value
  local target="$RENDERED_DIR/$FINGERPRINT_FILE_NAME" draft="$WORK_DIR/$FINGERPRINT_FILE_NAME"
  {
    echo "# Generated by scripts/render-diagrams.sh. Do not edit."
    echo "# One line per diagram: SHA-256 of its source, the theme files and the render recipe."
    echo "# recipe: $RENDER_RECIPE"
    for name in $(list_sources); do
      case " $rendered_names " in
        *" $name "*) value="$(fingerprint_of "$name")" ;;
        *)
          case " $failed_names " in
            *" $name "*) value="" ;;
            *) value="$(recorded_fingerprint "$target" "$name")" ;;
          esac
          ;;
      esac
      if [ -n "$value" ]; then
        echo "$value  $name"
      fi
    done
  } > "$draft"
  cp "$draft" "$target"
}

run_render() {
  local names="$1" name rendered="" failed="" rendered_count=0 failed_count=0
  mkdir -p "$RENDERED_DIR"
  for name in $names; do
    echo "Rendering $name"
    if render_diagram "$name" "$RENDERED_DIR"; then
      rendered="$rendered $name"
      rendered_count=$((rendered_count + 1))
    else
      echo "  FAILED: $name" >&2
      failed="$failed $name"
      failed_count=$((failed_count + 1))
    fi
  done
  write_fingerprints "$rendered" "$failed"
  if [ "$failed_count" -gt 0 ]; then
    die "$failed_count diagram(s) failed to render:$failed"
  fi
  echo "Rendered $rendered_count diagram(s) into ${RENDERED_DIR#"$REPOSITORY_ROOT"/}"
}

run_check() {
  local names="$1" name suffix file base problems=0
  local scratch="$WORK_DIR/check-output"
  mkdir -p "$scratch"

  for name in $names; do
    echo "Checking $name"
    if ! render_diagram "$name" "$scratch"; then
      echo "  does not render: source/$name.mmd" >&2
      problems=$((problems + 1))
    fi
    for suffix in $OUTPUT_SUFFIXES; do
      if [ ! -s "$RENDERED_DIR/$name.$suffix" ]; then
        echo "  missing: rendered/$name.$suffix" >&2
        problems=$((problems + 1))
      fi
    done
    if [ "$(recorded_fingerprint "$RENDERED_DIR/$FINGERPRINT_FILE_NAME" "$name")" != "$(fingerprint_of "$name")" ]; then
      echo "  stale: source/$name.mmd or the theme changed after rendered/$name.* was generated" >&2
      problems=$((problems + 1))
    fi
  done

  for file in "$RENDERED_DIR"/*.svg "$RENDERED_DIR"/*.png; do
    [ -e "$file" ] || continue
    base="$(basename "$file")"
    base="${base%.light.svg}"
    base="${base%.dark.svg}"
    base="${base%.light.png}"
    base="${base%.dark.png}"
    if [ ! -f "$SOURCE_DIR/$base.mmd" ]; then
      echo "  orphan: rendered/$(basename "$file") has no source" >&2
      problems=$((problems + 1))
    fi
  done

  if [ "$problems" -gt 0 ]; then
    die "$problems problem(s) found; run scripts/render-diagrams.sh and commit the result"
  fi
  echo "Diagrams are complete and up to date."
}

main() {
  local mode="render" names="" argument chromium

  for argument in "$@"; do
    case "$argument" in
      --check) mode="check" ;;
      -h | --help)
        usage
        exit 0
        ;;
      -*) die "unknown option: $argument (see --help)" ;;
      *)
        argument="$(basename "$argument" .mmd)"
        [ -f "$SOURCE_DIR/$argument.mmd" ] || die "no such diagram: source/$argument.mmd"
        names="$names $argument"
        ;;
    esac
  done
  if [ -z "$names" ]; then
    names="$(list_sources | tr '\n' ' ')"
  fi
  [ -n "${names// /}" ] || die "no diagram source found in $SOURCE_DIR"

  command -v node > /dev/null 2>&1 || die "Node.js is required (version 22)"
  command -v npm > /dev/null 2>&1 || die "npm is required"
  chromium="$(find_chromium)" \
    || die "no Chrome or Chromium found; set NEXUS_DIAGRAMS_CHROMIUM to the executable"

  WORK_DIR="$(mktemp -d "${TMPDIR:-/tmp}/nexus-diagrams.XXXXXX")"
  ensure_tooling
  write_puppeteer_config "$chromium"
  echo "mermaid-cli $MERMAID_CLI_VERSION (mermaid $MERMAID_VERSION), browser: $chromium"

  if [ "$mode" = "check" ]; then
    run_check "$names"
  else
    run_render "$names"
  fi
}

main "$@"

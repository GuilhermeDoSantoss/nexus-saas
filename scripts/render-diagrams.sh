#!/usr/bin/env bash
# Renders the architecture diagrams of Nexus SaaS from their text sources.
#
#   docs/architecture/diagrams/source/NN-name.mmd      one Mermaid source per diagram
#   docs/architecture/diagrams/source/theme/           visual identity (see below)
#   docs/architecture/diagrams/rendered/               NN-name.{light,dark}.{svg,png}
#
# Usage:
#   scripts/render-diagrams.sh                 render every diagram (4 files each)
#   scripts/render-diagrams.sh NN-name ...     render only the named diagrams
#   scripts/render-diagrams.sh --check         verify that rendered/ is complete and up to date
#
# Requirements: Node.js 22 with npm, and a Chrome or Chromium binary. Nothing else is installed on
# the machine and nothing is installed inside the repository.
#
# Why the tool version is pinned
#   The position of every box and line is computed by Mermaid at render time. A different Mermaid
#   release may move elements, wrap a label differently or rename a theme variable, which would
#   turn an unrelated change into a diff of every image. mermaid-cli declares its `mermaid` and
#   `puppeteer` dependencies as ranges, so those two are pinned here as well. Transitive packages
#   are not locked: a lockfile would have to live in the repository, where the dependency scanner
#   of the pipeline would treat a documentation tool as application code.
#
# How the two themes are derived from one source
#   A source never contains a colour. It only assigns semantic classes (implemented, planned,
#   validation, future, person, external, neutral, note, boundary...). For each theme the script
#   builds a temporary copy of the source and
#     1. appends theme/<theme>.classes.mmd, the classDef lines that give those classes their
#        colours and border styles (flowcharts only: classDef is flowchart syntax);
#     2. passes theme/<theme>.json as the Mermaid configuration (base theme + themeVariables),
#        which colours everything a class cannot reach: canvas, lines, labels, other diagram types;
#     3. passes theme/shared.css, structural rules that are identical in both themes;
#     4. sets an explicit background colour, so an image opened on its own looks right.
#
# How --check decides that an image is stale
#   File modification times do not survive `git clone`, so "the source is newer" is decided by
#   content: rendering records, per diagram, a SHA-256 over its source, the theme files and the
#   render recipe in rendered/source-fingerprints.txt. --check re-renders everything into a
#   temporary directory (proving that every source still renders with the pinned tool) and fails
#   when an output is missing, a fingerprint differs, or an image has no source. Image bytes are
#   not compared: text is measured with the fonts of the machine that renders, so coordinates are
#   only reproducible on the same machine (see docs/architecture/diagrams/README.md).
#
# Environment variables:
#   NEXUS_DIAGRAMS_CHROMIUM     path of the Chrome/Chromium executable. Default: the first of
#                               PUPPETEER_EXECUTABLE_PATH, CHROME_BIN, a Playwright-managed
#                               Chromium, a browser found in PATH, the usual macOS locations.
#   NEXUS_DIAGRAMS_TOOLING_DIR  where mermaid-cli is installed. Default:
#                               ${XDG_CACHE_HOME:-$HOME/.cache}/nexus-saas/diagram-tooling
#   NEXUS_DIAGRAMS_NO_SANDBOX   1 starts Chromium with --no-sandbox, 0 keeps the sandbox. Default: 1
#                               when running as root or in CI (where the sandbox cannot start),
#                               0 otherwise.
set -euo pipefail

readonly MERMAID_CLI_VERSION="12.2.0"
readonly MERMAID_VERSION="12.4.1"
readonly PUPPETEER_VERSION="25.19.0"

# Device scale factor of the browser, used for BOTH formats. For the PNG it is the pixel density.
# For the SVG it changes no unit, but it must be the same value: Mermaid lays a diagram out from
# text sizes measured in the browser, and those differ slightly between scale factors (glyph
# advances are rounded to device pixels), enough to move boxes. Rendering the SVG at 1 and the PNG
# at 2 produced two different layouts of the same source.
readonly RENDER_SCALE="2"
readonly THEMES="light dark"
readonly OUTPUT_SUFFIXES="light.svg dark.svg light.png dark.png"

# Part of every fingerprint: changing a value here makes every rendered image stale.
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

# Canvas colour of a theme. The light variant sits on white; the dark one on the GitHub dark canvas.
background_of() {
  case "$1" in
    light) echo "#ffffff" ;;
    dark) echo "#0d1117" ;;
    *) die "unknown theme: $1" ;;
  esac
}

# Prints the diagram names (file name without .mmd), sorted.
list_sources() {
  local file
  for file in "$SOURCE_DIR"/*.mmd; do
    [ -e "$file" ] || continue
    basename "$file" .mmd
  done | LC_ALL=C sort
}

# Prints the first keyword of a diagram definition (flowchart, sequenceDiagram, ...), skipping
# blank lines, %% comments and an optional YAML front matter block.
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

# SHA-256 over the render recipe and the content of every input of one diagram. Node is used
# instead of sha256sum/shasum so the script behaves the same on Linux and macOS.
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

# Fingerprint recorded for a diagram in a fingerprint file; empty when there is none.
recorded_fingerprint() {
  local file="$1" name="$2"
  [ -f "$file" ] || return 0
  awk -v name="$name" '$2 == name { print $1; exit }' "$file"
}

find_chromium() {
  local candidate name
  # An explicit setting is never second-guessed: a wrong path is an error, not a reason to pick
  # another browser silently.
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

# Installs the pinned mermaid-cli once, outside the repository, and sets MMDC.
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
  # `overrides` forces the exact versions even where mermaid-cli asks for a range.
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
  # No browser download and no install scripts: the browser is the one already on the machine.
  (
    cd "$tooling_dir"
    PUPPETEER_SKIP_DOWNLOAD=true npm install --no-audit --no-fund --ignore-scripts --loglevel=error
  ) || die "npm install failed in $tooling_dir"
  [ -x "$MMDC" ] || die "mermaid-cli was installed but $MMDC is missing"
  touch "$tooling_dir/.install-complete"
}

# Writes the Puppeteer launch configuration (browser path and sandbox flag) into WORK_DIR.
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

# Guarantees that hold for every published SVG: real text, nothing executable, nothing fetched
# from the network and no path of the machine that rendered it.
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
  # The two XML namespace identifiers are names, not addresses: nothing is downloaded from them.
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

# render_diagram <name> <output directory>: writes the four images of one diagram.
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

    # The id prefixes every CSS rule and marker of the SVG; it must not start with a digit.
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

# Rewrites the fingerprint file: a fresh value for each diagram rendered in this run, the recorded
# value for diagrams that were not part of the run, and no line for a diagram that failed (so
# --check reports it) or whose source no longer exists.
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

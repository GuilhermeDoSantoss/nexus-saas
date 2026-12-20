#!/bin/sh
# Creates `.env` from `.env.example`, replacing every placeholder with a random value.
# Refuses to overwrite an existing `.env`: local credentials are never regenerated silently,
# because the PostgreSQL volume keeps the passwords it was initialised with.
set -eu

cd "$(dirname "$0")/.."

if [ -e .env ]; then
  echo "error: .env already exists; remove it (and the postgres-data volume) to start over" >&2
  exit 1
fi

umask 077
while IFS= read -r line; do
  case "$line" in
    *=replace-with-a-random-value)
      printf '%s=%s\n' "${line%%=*}" "$(od -An -N24 -tx1 /dev/urandom | tr -d ' \n')"
      ;;
    *)
      printf '%s\n' "$line"
      ;;
  esac
done < .env.example > .env

echo ".env created with random local credentials (file mode 600)."

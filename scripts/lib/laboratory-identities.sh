# shellcheck shell=bash
#
# Disposable people for the runtime laboratories. Sourced, never executed.
#
# Why: the rate limits are per person (SEC-02, ADR-019). When every laboratory signed in with the
# same four people of the realm, running all of them in a row created 14 organizations with one
# person in about nine minutes, and the organization creation limit had been raised to let that
# pass. Production limits do not bend to the laboratories: each run signs in with people of its
# own, so it starts with full budgets and does not depend on what ran before it.
#
# How: people are created through the identity provider's admin API of the LOCAL realm, sign in
# through the same authorization code flow as anyone else, and are deleted when the script ends.
# What they created in the application stays in the local database, as the data of every laboratory.
#
# Usage, after the script loaded .env:
#   . scripts/lib/laboratory-identities.sh
#   trap 'remove_laboratory_identities; rm -rf "$jars"' EXIT
#   create_laboratory_identities ana bruno        # verified e-mail addresses
#   create_unverified_laboratory_identity davi    # the address was never confirmed
#   sign_in ana "$(username_of ana)"
#   ... "$(email_of bruno)" ...
#
# Names are synthetic (example.test is reserved for tests, RFC 6761). Nothing secret is printed: the
# administrator's password and token and the people's password are only sent to the local provider.

laboratory_keycloak="http://localhost:${KEYCLOAK_PORT:-8081}"
# Unique per run, so runs in parallel, or one that died before cleaning up, never collide.
laboratory_run="$(date +%s | tail -c 7)$(printf '%04d' $((RANDOM % 10000)))"
laboratory_identity_ids=()

username_of() { printf '%s-%s.synthetic' "$1" "$laboratory_run"; }
email_of() { printf '%s@example.test' "$(username_of "$1")"; }

# A new token for each operation: the administrator's token lives one minute, less than a laboratory.
# The password goes through standard input, so it is not in the process list.
laboratory_admin_token() {
  printf '%s' "$KEYCLOAK_ADMIN_PASSWORD" | curl -sS --noproxy '*' --max-time 15 --data-urlencode grant_type=password \
    --data-urlencode client_id=admin-cli \
    --data-urlencode "username=${KEYCLOAK_ADMIN_USERNAME:-admin}" \
    --data-urlencode password@- \
    "$laboratory_keycloak/realms/master/protocol/openid-connect/token" \
    | sed -n 's/.*"access_token":"\([^"]*\)".*/\1/p'
}

create_laboratory_identities() { # create_laboratory_identities <alias>...
  local alias
  for alias in "$@"; do
    create_laboratory_identity "$alias" true
  done
}

create_unverified_laboratory_identity() { create_laboratory_identity "$1" false; }

create_laboratory_identity() { # create_laboratory_identity <alias> <e-mail verified: true|false>
  local token location
  token=$(laboratory_admin_token)
  # The body goes through standard input, so the password is not in the process list.
  location=$(printf '{"username":"%s","email":"%s","emailVerified":%s,"enabled":true,"firstName":"%s","lastName":"Synthetic","requiredActions":[],"credentials":[{"type":"password","value":"%s","temporary":false}]}' \
    "$(username_of "$1")" "$(email_of "$1")" "$2" "${1^}" "$NEXUS_SYNTHETIC_USER_PASSWORD" \
    | curl -sS --noproxy '*' --max-time 15 -o /dev/null -D - -X POST \
      -H "Authorization: Bearer $token" -H "Content-Type: application/json" --data @- \
      "$laboratory_keycloak/admin/realms/nexus/users" \
    | tr -d '\r' | sed -n 's/^[Ll]ocation: .*\/users\///p')
  if [ -z "$location" ]; then
    echo "the identity provider did not create the laboratory person '$1'" >&2
    return 1
  fi
  laboratory_identity_ids+=("$location")
}

# Runs from the script's EXIT trap: it must not fail the laboratory nor hide its exit status.
remove_laboratory_identities() {
  local id token
  [ "${#laboratory_identity_ids[@]}" -gt 0 ] || return 0
  token=$(laboratory_admin_token || true)
  for id in "${laboratory_identity_ids[@]}"; do
    curl -sS --noproxy '*' --max-time 15 -f -o /dev/null -X DELETE \
      -H "Authorization: Bearer $token" "$laboratory_keycloak/admin/realms/nexus/users/$id" \
      || echo "laboratory person $id was not removed from the local identity provider" >&2
  done
  laboratory_identity_ids=()
}

# shellcheck shell=bash
#
# Pessoas descartáveis para os laboratórios de execução. É incluído por outro script, nunca
# executado.
#
# Por quê: os limites de frequência são por pessoa (SEC-02, ADR-019). Quando todos os laboratórios
# entravam com as mesmas quatro pessoas do realm, rodar todos em sequência criava 14 organizações
# com uma pessoa em cerca de nove minutos, e o limite de criação de organizações tinha sido
# aumentado para isso passar. Limite de produção não se dobra a laboratório: cada execução entra com
# pessoas próprias, então começa com os limites inteiros e não depende do que rodou antes.
#
# Como: as pessoas são criadas pela API de administração do provedor de identidade, no realm LOCAL,
# entram pelo mesmo fluxo de authorization code de qualquer um e são apagadas quando o script
# termina. O que criaram na aplicação fica no banco local, como os dados de todo laboratório.
#
# Uso, depois de o script carregar o .env:
#   . scripts/lib/laboratory-identities.sh
#   trap 'remove_laboratory_identities; rm -rf "$jars"' EXIT
#   create_laboratory_identities ana bruno        # endereços de e-mail confirmados
#   create_unverified_laboratory_identity davi    # o endereço nunca foi confirmado
#   sign_in ana "$(username_of ana)"
#   ... "$(email_of bruno)" ...
#
# Os nomes são sintéticos (example.test é reservado para testes, RFC 6761). Nada secreto é impresso:
# a senha e o token do administrador e a senha das pessoas só são enviados ao provedor local.

laboratory_keycloak="http://localhost:${KEYCLOAK_PORT:-8081}"
# Único por execução: as que rodam ao mesmo tempo, ou uma que morreu antes de limpar, não colidem.
laboratory_run="$(date +%s | tail -c 7)$(printf '%04d' $((RANDOM % 10000)))"
laboratory_identity_ids=()

username_of() { printf '%s-%s.synthetic' "$1" "$laboratory_run"; }
email_of() { printf '%s@example.test' "$(username_of "$1")"; }

# Um token novo a cada operação: o do administrador vale um minuto, menos do que um laboratório. A
# senha vai pela entrada padrão, então não aparece na lista de processos.
laboratory_admin_token() {
  printf '%s' "$KEYCLOAK_ADMIN_PASSWORD" | curl -sS --noproxy '*' --max-time 15 --data-urlencode grant_type=password \
    --data-urlencode client_id=admin-cli \
    --data-urlencode "username=${KEYCLOAK_ADMIN_USERNAME:-admin}" \
    --data-urlencode password@- \
    "$laboratory_keycloak/realms/master/protocol/openid-connect/token" \
    | sed -n 's/.*"access_token":"\([^"]*\)".*/\1/p'
}

create_laboratory_identities() { # create_laboratory_identities <apelido>...
  local alias
  for alias in "$@"; do
    create_laboratory_identity "$alias" true
  done
}

create_unverified_laboratory_identity() { create_laboratory_identity "$1" false; }

create_laboratory_identity() { # create_laboratory_identity <apelido> <verificado: true|false>
  local token location
  token=$(laboratory_admin_token)
  # O corpo vai pela entrada padrão, então a senha não aparece na lista de processos.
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

# Roda no trap de EXIT do script: não pode reprovar o laboratório nem esconder o status de saída
# dele.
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

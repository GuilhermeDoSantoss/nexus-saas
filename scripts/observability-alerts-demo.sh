#!/usr/bin/env bash
#
# Medição dos alertas em laboratório (OBS-07): provoca cada sintoma no ambiente do Compose em
# execução e mede quanto o Prometheus leva para acender o alerta e para apagá-lo depois da
# recuperação. As regras em si são provadas com séries sintéticas no gate
# (AlertRulesIntegrationTest); este script prova o que séries sintéticas não provam: que as métricas
# existem com os nomes que as regras consultam e que o caminho inteiro as entrega a tempo.
#
# Uso, com o profile observability no ar e NEXUS_OTLP_ENABLED=true no .env:
#   scripts/observability-alerts-demo.sh                 # todos os grupos, mais de uma hora
#   scripts/observability-alerts-demo.sh requests        # um grupo (ou vários)
#
# Os grupos, nesta ordem porque cada um perturba o ambiente de um jeito:
#   requests     primeira rajada de recusas depois de reiniciar, tokens recusados, lock de migração
#                preso, Tempo parado, telemetria perdida: sintomas independentes, provocados juntos;
#   database     a tabela de projetos bloqueada por outra sessão: pool, erros do servidor e
#                latência;
#   provider     um provedor de pagamento que recusa todas as chamadas, notificações que não provam
#                nada e um pagamento confirmado que o provedor passa a negar, apurado por um
#                operador (PAY-06);
#   payments     um cartão cobrado em um provedor que para de responder, e uma reconciliação que não
#                consegue ler o que precisa perguntar (PAY-06); não existe dinheiro, o provedor é o
#                simulado;
#   treatment    dois cartões cuja resposta se perdeu, resolvidos por um operador de pagamentos com
#                o SQL dos runbooks: uma cobrança que a aplicação não consegue aplicar, e uma que
#                aparece depois de o pagamento ser encerrado (PAY-06);
#   application  a aplicação parada e depois reiniciada várias vezes.
#
# O que ele faz com o ambiente: reinicia a aplicação, para o Tempo, marca como preso o lock do
# Liquibase, bloqueia uma tabela por vez, envelhece pagamentos, faz o provedor simulado parar de
# responder, recusar e negar o que tinha confirmado, e registra operadores, desativados no fim. Tudo
# é desfeito, também quando ele é interrompido. Só para laboratório: enquanto roda, a aplicação fica
# indisponível de verdade.
#
# NexusPaymentChecksFailing olha três horas para trás, então fica aceso por esse tempo depois de
# "treatment", e este script se recusa a começar com um alerta aceso. Para rodar de novo antes
# disso, comece de um Prometheus vazio: docker compose --profile observability down --volumes.
#
# "Disparou" quer dizer visível no Prometheus e no Grafana. Nada é entregue a ninguém: este projeto
# não tem Alertmanager nem canal externo, e o script confere que continua assim.
#
# Evidência: linhas ALERT com o tempo medido desde o sintoma, ao lado da faixa esperada. Nada
# secreto é impresso. Código de saída 1 se alguma conferência falhar.
set -euo pipefail
cd "$(dirname "$0")/.."
set -a
# shellcheck disable=SC1091
. ./.env
set +a
# shellcheck source=scripts/lib/laboratory-identities.sh
. scripts/lib/laboratory-identities.sh
# shellcheck source=scripts/lib/runbook.sh
. scripts/lib/runbook.sh

APP="http://localhost:${NEXUS_HTTP_PORT:-8080}"
PROM="http://localhost:${PROMETHEUS_PORT:-9090}"
TREATMENT=docs/operations/runbooks/payment-treatment.md
SUSPENSION=docs/operations/runbooks/organization-suspension.md
work=$(mktemp -d)
failures=0
background=()
lock_taken=false
silent_provider=false
operator=""
operator_password=""

admin() { docker compose exec -T postgres psql -U postgres -d nexus -Atqc "$1"; }

create_organization() { # create_organization <pessoa> <nome> <prefixo do slug>: imprime o id dela
  browser "$1" -X POST "$APP/app/api/v1/organizations" \
    -H "X-XSRF-TOKEN: $(csrf_of "$1")" -H "Content-Type: application/json" \
    -H "Idempotency-Key: $(cat /proc/sys/kernel/random/uuid)" \
    --data "{\"name\":\"$2\",\"slug\":\"$3-$laboratory_run\"}" \
    | sed -n 's/.*"id":"\([^"]*\)".*/\1/p'
}

# Um pagamento nunca muda de data, e um trigger recusa a mudança. Só aqui, só para este pagamento e
# só como o superusuário do laboratório, em vez de esperar quinze minutos. Imprime quantos.
age_payment() { # age_payment <pagamento>
  admin "begin;
    set local session_replication_role = replica;
    with aged as (update public.payments set created_at = created_at - interval '16 minutes'
      where id = '$1' and status = 'PROCESSING' returning 1) select count(*) from aged;
    commit;"
}

buy() { # buy <pessoa> <organização>: um PRO no crédito, imprime o identificador do pagamento
  browser "$1" -X POST "$APP/app/api/v1/organizations/$2/payments" \
    -H "X-XSRF-TOKEN: $(csrf_of "$1")" -H "Content-Type: application/json" \
    -H "Idempotency-Key: $(cat /proc/sys/kernel/random/uuid)" \
    --data '{"plan":"PRO","method":"CREDIT_CARD","payerDocument":"12345678909"}' \
    | sed -n 's/.*"id":"\([^"]*\)".*/\1/p'
}

plan_of() { # plan_of <pessoa> <organização>: o plano em vigor, como a pessoa o vê
  browser "$1" "$APP/app/api/v1/organizations/$2/usage" | sed -n 's/.*"plan":"\([^"]*\)".*/\1/p'
}

simulate() { # simulate <cenário> [<nome=valor>...]: recria a aplicação com essa resposta
  env NEXUS_PAYMENTS_SIMULATED_SCENARIO="$1" "${@:2}" \
    docker compose up --detach --no-build --no-deps app > /dev/null 2>&1
  wait_for_application
}

# O provedor passa a mostrar como cancelada uma cobrança que mostrava como paga, e avisa. O provedor
# simulado escreve na referência da cobrança como ela termina, então a mudança é feita ali, só para
# este pagamento e só como o superusuário do laboratório. Imprime quantos.
deny_payment() { # deny_payment <pagamento>
  admin "begin;
    set local session_replication_role = replica;
    update public.payments set provider_reference = replace(provider_reference, 'SIM-PAID-', 'SIM-VOID-')
     where id = '$1' and status = 'CONFIRMED';
    insert into public.payment_notifications as n (tenant_id, payment_id, provider_reference)
      select tenant_id, id, provider_reference from public.payments where id = '$1'
      on conflict (tenant_id, payment_id, provider_reference)
        do update set received_at = clock_timestamp(), answered_at = null;
    with brought_forward as (update public.payment_checks set next_check_at = clock_timestamp()
      where payment_id = '$1' returning 1) select count(*) from brought_forward;
    commit;"
}

# Uma notificação de um pedido que nenhum pagamento daqui tem, com esta prova. Imprime o status.
notify() { # notify <x-authenticity-token>
  get -o /dev/null -w '%{http_code}' -X POST "$APP/webhooks/payments/pagbank" \
    -H "Content-Type: application/json" -H "x-authenticity-token: $1" --data-binary "$announcement"
}

# O bloco de um runbook como o administrador do banco, em uma transação, como ele pede.
as_administrator() { # as_administrator <documento> <bloco> <nome=valor>...
  local variables=()
  for variable in "${@:3}"; do variables+=(-v "$variable"); done
  runbook_block "$1" "$2" | docker compose exec -T postgres psql -U postgres -d nexus -Atq \
    --single-transaction -v ON_ERROR_STOP=1 "${variables[@]}" -f - 2>&1
}

# Um bloco do runbook de tratamento como o operador o executaria: por TCP, com login e senha
# próprios.
as_operator() { # as_operator <bloco> <nome=valor>...
  local variables=()
  for variable in "${@:2}"; do variables+=(-v "$variable"); done
  runbook_block "$TREATMENT" "$1" | docker compose exec -T -e PGPASSWORD="$operator_password" \
    postgres psql -h localhost -U "$operator" -d nexus -Atq -v ON_ERROR_STOP=1 \
    "${variables[@]}" -f - 2>&1
}

# Um operador de pagamentos com login próprio, como o runbook registra um.
register_operator() { # register_operator <para quê>
  operator="payments_$1_$laboratory_run"
  operator_password=$(tr -d - < /proc/sys/kernel/random/uuid)
  # O nome do login, com os hífens que o identificador público tem.
  as_administrator "$TREATMENT" register-operator handle="${operator//_/-}" login="$operator" > /dev/null
  printf "alter role %s password '%s'" "$operator" "$operator_password" \
    | docker compose exec -T postgres psql -U postgres -d nexus -q -f -
}

disable_operator() {
  if [ -n "$operator" ]; then
    as_administrator "$SUSPENSION" disable-operator handle="${operator//_/-}" > /dev/null
    operator=""
  fi
}

hold_table() { # hold_table <tabela>: outra sessão a mantém travada até release_database
  docker compose exec -T -e PGAPPNAME=nexus-alerts-demo postgres psql -U postgres -d nexus -qc \
    "begin; lock table public.$1 in access exclusive mode; select pg_sleep(1200);" \
    > /dev/null 2>&1 &
  background+=("$!")
  sleep 2
}

release_database() {
  # Encerra só a sessão que este script abriu, achada pelo nome de aplicação dela.
  admin "select pg_terminate_backend(pid) from pg_stat_activity where application_name = 'nexus-alerts-demo'" > /dev/null
}

cleanup() {
  local pid
  for pid in "${background[@]}"; do kill "$pid" 2> /dev/null || true; done
  release_database || true
  disable_operator || true
  if [ "$lock_taken" = true ]; then
    admin "update public.databasechangeloglock set locked = false where id = 1" || true
  fi
  if [ "$silent_provider" = true ]; then
    docker compose up --detach --no-build --no-deps app > /dev/null 2>&1 || true
  fi
  docker compose --profile observability start app tempo > /dev/null 2>&1 || true
  remove_laboratory_identities
  rm -rf "$work"
}
trap cleanup EXIT

check() { # check <rótulo> <esperado> <recebido>
  if [ "$2" = "$3" ]; then
    printf 'PASS  %s\n' "$1"
  else
    printf 'FAIL  %s (expected %s, got %s)\n' "$1" "$2" "$3"
    failures=$((failures + 1))
  fi
}

get() { curl -sS --noproxy '*' --max-time 15 "$@"; }
value_of() { # value_of <consulta>: quantidade de séries que a consulta devolve
  get -G "$PROM/api/v1/query" --data-urlencode "query=$1" \
    | python3 -c 'import json,sys; print(len(json.load(sys.stdin)["data"]["result"]))'
}
firing() { # os nomes dos alertas acesos agora, um por linha
  get "$PROM/api/v1/alerts" | python3 -c '
import json,sys
print("\n".join(sorted({a["labels"]["alertname"] for a in json.load(sys.stdin)["data"]["alerts"] if a["state"]=="firing"})))'
}
is_firing() { grep -qx "$1" <<< "$(firing)"; }

fires() { # fires <alerta> <instante do sintoma, em epoch> <esperado de (s)> <esperado até (s)>
  local elapsed
  while ! is_firing "$1"; do
    if [ $(($(date +%s) - $2)) -gt $(($4 + 120)) ]; then break; fi
    sleep 3
  done
  elapsed=$(($(date +%s) - $2))
  if is_firing "$1" && [ "$elapsed" -ge "$3" ] && [ "$elapsed" -le "$4" ]; then
    printf 'PASS  ALERT %s fired after %s s (expected %s to %s s)\n' "$1" "$elapsed" "$3" "$4"
  else
    printf 'FAIL  ALERT %s: firing=%s after %s s (expected %s to %s s)\n' "$1" \
      "$(is_firing "$1" && echo yes || echo no)" "$elapsed" "$3" "$4"
    failures=$((failures + 1))
  fi
}

# Perguntado logo antes de cada recuperação. Um alerta que se apagou sozinho durante o sintoma é um
# defeito da regra, e "apagou depois de 0 s" contaria isso como sucesso.
still_firing() { # still_firing <alerta>...
  local alert
  for alert in "$@"; do
    check "ALERT $alert is still firing when the recovery starts" yes \
      "$(is_firing "$alert" && echo yes || echo no)"
  done
}

clears() { # clears <alerta> <instante da recuperação, em epoch> <no máximo (s)>
  local elapsed
  while is_firing "$1" && [ $(($(date +%s) - $2)) -le $(($3 + 60)) ]; do sleep 3; done
  elapsed=$(($(date +%s) - $2))
  if ! is_firing "$1" && [ "$elapsed" -le "$3" ]; then
    printf 'PASS  ALERT %s cleared %s s after recovery (at most %s s)\n' "$1" "$elapsed" "$3"
  else
    printf 'FAIL  ALERT %s not cleared in %s s (at most %s s)\n' "$1" "$elapsed" "$3"
    failures=$((failures + 1))
  fi
}

wait_for_application() {
  local _
  for _ in $(seq 60); do
    if [ "$(get -o /dev/null -w '%{http_code}' "$APP/actuator/health/readiness" 2> /dev/null)" = 200 ]; then
      return 0
    fi
    sleep 2
  done
  echo "the application did not become ready" >&2
  return 1
}

# Espera até o Prometheus ter um horário de início da aplicação posterior a <epoch>.
wait_for_new_process() {
  local _
  for _ in $(seq 60); do
    if [ "$(value_of "process_start_time_seconds > $1")" -gt 0 ]; then return 0; fi
    sleep 2
  done
  echo "Prometheus has no metric of the restarted application" >&2
  return 1
}

browser() {
  local person=$1
  shift
  get -c "$work/$person" -b "$work/$person" "$@"
}

sign_in() { # sign_in <pessoa> <usuário>
  local authorization action callback
  # Uma aplicação reiniciada esqueceu a sessão, e o provedor de identidade não: com os mesmos
  # cookies ele não mostraria o formulário que esta função preenche.
  rm -f "$work/$1"
  authorization=$(browser "$1" -o /dev/null -w '%{redirect_url}' "$APP/oauth2/authorization/keycloak")
  action=$(browser "$1" "$authorization" | tr -d '\n' \
    | sed -n 's/.*<form[^>]*id="kc-form-login"[^>]*action="\([^"]*\)".*/\1/p' | sed 's/&amp;/\&/g')
  callback=$(browser "$1" -o /dev/null -w '%{redirect_url}' --data-urlencode "username=$2" \
    --data-urlencode "password=$NEXUS_SYNTHETIC_USER_PASSWORD" --data-urlencode "credentialId=" \
    "$action")
  browser "$1" -o /dev/null "$callback"
}

csrf_of() { awk '$6 == "XSRF-TOKEN" { v = $7 } END { print v }' "$work/$1"; }

requests_group() {
  echo "== requests: the application restarts, so every counter starts again"
  local restarted burst locked tempo tokens
  restarted=$(date +%s)
  docker compose restart app > /dev/null 2>&1
  wait_for_application
  wait_for_new_process "$restarted"
  check "PROM  the refusal counters exist before the first refusal" 9 \
    "$(value_of 'nexus_rate_limit_refused_total == 0')"

  # Três tokens forjados por segundo até este grupo terminar.
  tokens=$(date +%s)
  while true; do
    get -o /dev/null -H "Authorization: Bearer forged" "$APP/api/v1/organizations?[1-3]" || true
    sleep 1
  done > /dev/null 2>&1 &
  background+=("$!")
  local token_traffic=$!

  tempo=$(date +%s)
  docker compose --profile observability stop tempo > /dev/null 2>&1

  locked=$(date +%s)
  lock_taken=true
  admin "update public.databasechangeloglock set locked = true where id = 1"

  burst=$(date +%s)
  get --parallel --parallel-max 20 -o /dev/null "$APP/actuator/health/liveness?[1-1500]" \
    > /dev/null 2>&1 || true

  # Faixas esperadas: o `for` da regra, mais até 15 s para cada um: o envio, a coleta e a avaliação.
  # As recusas e os tokens ainda precisam que a taxa de cinco minutos passe do limite, e o coletor
  # tenta por cinco minutos antes de desistir.
  fires NexusRateLimitRefusals "$burst" 60 135
  fires NexusObservabilityTargetDown "$tempo" 120 175
  fires NexusMigrationLockHeld "$locked" 300 350
  clears NexusRateLimitRefusals "$burst" 420
  fires NexusTelemetryDataLost "$tempo" 300 450
  fires NexusAuthenticationFailures "$tokens" 360 540

  echo "== requests: recovery"
  still_firing NexusObservabilityTargetDown NexusMigrationLockHeld NexusTelemetryDataLost \
    NexusAuthenticationFailures
  kill "$token_traffic" 2> /dev/null || true
  tokens=$(date +%s)
  admin "update public.databasechangeloglock set locked = false where id = 1"
  lock_taken=false
  locked=$(date +%s)
  docker compose --profile observability start tempo > /dev/null 2>&1
  tempo=$(date +%s)
  clears NexusMigrationLockHeld "$locked" 60
  clears NexusObservabilityTargetDown "$tempo" 90
  clears NexusAuthenticationFailures "$tokens" 330
  # A comparação olha dez minutos para trás, então o alerta dura esse tempo depois da última perda.
  clears NexusTelemetryDataLost "$tempo" 780
}

database_group() {
  echo "== database: another session holds an exclusive lock on the projects table"
  local organization held worker
  wait_for_application
  create_laboratory_identities ana
  sign_in ana "$(username_of ana)"
  organization=$(create_organization ana Alertas alertas)
  check "HTTP  the projects are readable before the lock" 200 \
    "$(browser ana -o /dev/null -w '%{http_code}' "$APP/app/api/v1/organizations/$organization/projects")"

  hold_table projects
  held=$(date +%s)
  # Dezesseis leitores para um pool de oito conexões, cada um perguntando de novo assim que é
  # atendido. Eles dividem uma pessoa, cujo limite é de 20 requisições por segundo. O bloqueio os
  # mantém bem abaixo disso (cada leitura espera o próprio tempo máximo); quando o banco volta a
  # responder, o mesmo ritmo seria de 70 por segundo, e a recuperação seria medida sobre recusas.
  # Por isso eles caem para 16 por segundo.
  for worker in $(seq 16); do
    cp "$work/ana" "$work/reader-$worker"
    while true; do
      get -b "$work/reader-$worker" -o /dev/null \
        "$APP/app/api/v1/organizations/$organization/projects" || true
      if [ -e "$work/released" ]; then sleep 1; else sleep 0.2; fi
    done > /dev/null 2>&1 &
    background+=("$!")
  done

  fires NexusConnectionPoolSaturated "$held" 120 180
  fires NexusServerErrors "$held" 300 390
  fires NexusReadLatencyHigh "$held" 600 690

  echo "== database: recovery, with the same readers"
  still_firing NexusConnectionPoolSaturated NexusServerErrors NexusReadLatencyHigh
  touch "$work/released"
  release_database
  held=$(date +%s)
  # A regra tira a média do último minuto; o envio e a coleta vêm por cima.
  clears NexusConnectionPoolSaturated "$held" 105
  clears NexusServerErrors "$held" 360
  clears NexusReadLatencyHigh "$held" 360
  check "HTTP  the projects are readable again" 200 \
    "$(browser ana -o /dev/null -w '%{http_code}' "$APP/app/api/v1/organizations/$organization/projects")"
  for worker in "${background[@]}"; do kill "$worker" 2> /dev/null || true; done
  background=()
}

provider_group() {
  echo "== provider: every call is refused, and every notification proves nothing"
  local token announcement digest restarted failing refused recovered number organization payment first=""
  local organizations=()
  token="laboratory-$(tr -d - < /proc/sys/kernel/random/uuid)"
  announcement="{\"id\":\"ORDE_ALERTS_DEMO\",\"reference_id\":\"$(cat /proc/sys/kernel/random/uuid)\"}"
  digest=$(printf '%s-%s' "$token" "$announcement" | sha256sum | cut -d ' ' -f 1)
  create_laboratory_identities duda
  # Deixado para trás por uma interrupção, um provedor que recusa é tão ruim quanto um que não
  # responde.
  silent_provider=true
  restarted=$(date +%s)
  simulate unavailable NEXUS_PAGBANK_NOTIFICATION_PROOF=x-authenticity-token NEXUS_PAGBANK_TOKEN="$token"
  wait_for_new_process "$restarted"
  sign_in duda "$(username_of duda)"
  for number in 1 2 3; do
    organizations+=("$(create_organization duda "Provedor $number" "provedor-$number")")
  done
  failing=$(date +%s)
  for organization in "${organizations[@]}"; do
    payment=$(buy duda "$organization")
    check "SQL   nothing was charged, and the organization is free to buy" CANCELED \
      "$(admin "select status from public.payments where id = '$payment'")"
  done
  refused=$(date +%s)
  for number in 1 2 3; do
    check "HTTP  a notification with the proof of another credential answers 401" 401 "$(notify "${digest//[0-7]/8}")"
  done
  # A regra não espera: o envio, a coleta e a avaliação.
  fires NexusPaymentNotificationsRefused "$refused" 0 75
  fires NexusPaymentProviderFailing "$failing" 120 195

  echo "== provider: recovery, the provider answers and a notification proves who sent it"
  still_firing NexusPaymentNotificationsRefused NexusPaymentProviderFailing
  check "HTTP  a notification with the right proof answers 204" 204 "$(notify "$digest")"
  recovered=$(date +%s)
  clears NexusPaymentNotificationsRefused "$recovered" 75
  restarted=$(date +%s)
  simulate approved NEXUS_PAGBANK_NOTIFICATION_PROOF=x-authenticity-token NEXUS_PAGBANK_TOKEN="$token"
  wait_for_new_process "$restarted"
  sign_in duda "$(username_of duda)"
  recovered=$(date +%s)
  # Três compras, cada uma com uma cobrança criada e depois uma pergunta respondida: seis chamadas
  # boas contra as três que falharam.
  for organization in "${organizations[@]}"; do
    payment=$(buy duda "$organization")
    browser duda -o /dev/null "$APP/app/api/v1/organizations/$organization/payments/$payment"
    wait_for_payment "$payment" CONFIRMED
    first=${first:-$payment}
  done
  clears NexusPaymentProviderFailing "$recovered" 150

  echo "== provider: a confirmed payment that the provider now shows as canceled"
  organization=${organizations[0]}
  register_operator denial
  check "SQL   the provider denies the first payment, and announces it" 1 "$(deny_payment "$first")"
  failing=$(date +%s)
  # Até dez segundos até a próxima rodada, e depois o envio, a coleta e a avaliação.
  fires NexusPaymentContradicted "$failing" 0 75
  check "SQL   the payment is still confirmed" CONFIRMED \
    "$(admin "select status from public.payments where id = '$first'")"
  check "HTTP  and the organization still has its PRO" PRO "$(plan_of duda "$organization")"
  check "SQL   the operator sees it waiting" 1 \
    "$(as_operator waiting | grep -cE "$first\|\|CONTRADICTED\|" || true)"
  still_firing NexusPaymentContradicted
  recovered=$(date +%s)
  as_operator dismiss-contradiction organization_id="$organization" payment_id="$first" \
    reference=ALERTS-DEMO-0101 > /dev/null
  clears NexusPaymentContradicted "$recovered" 75
  check "HTTP  the organization keeps its PRO" PRO "$(plan_of duda "$organization")"

  echo "== provider: it denies the payment again, and this time the money did leave"
  check "SQL   the provider denies the first payment again" 1 "$(deny_payment "$first")"
  failing=$(date +%s)
  fires NexusPaymentContradicted "$failing" 0 75
  recovered=$(date +%s)
  as_operator record-reversal organization_id="$organization" payment_id="$first" kind=CHARGEBACK \
    reference=ALERTS-DEMO-0102 > /dev/null
  clears NexusPaymentContradicted "$recovered" 75
  check "HTTP  only now the organization is back to the FREE limit" FREE "$(plan_of duda "$organization")"
  check "SQL   the history tells both denials and what was done about each" 4 \
    "$(as_operator history organization_id="$organization" payment_id="$first" \
      | grep -cE "\|(CONTRADICTION_DETECTED|STILL_PAID|CHARGEBACK)\|" || true)"
  disable_operator
  docker compose up --detach --no-build --no-deps app > /dev/null 2>&1
  silent_provider=false
  wait_for_application
}

payments_group() {
  echo "== payments: a card charged at a provider that stops answering"
  local organization payment late stopped recovered _
  create_laboratory_identities bia
  sign_in bia "$(username_of bia)"
  organization=$(create_organization bia Pagamentos pagamentos)
  payment=$(buy bia "$organization")
  # A primeira pergunta vem um minuto depois do pagamento, e o provedor para de responder antes
  # disso.
  silent_provider=true
  simulate timeout
  check "SQL   the payment is now sixteen minutes old" 1 "$(age_payment "$payment")"
  late=$(date +%s)

  echo "== payments: another session holds an exclusive lock on the queue of the reconciliation"
  hold_table payment_checks
  stopped=$(date +%s)

  # A segunda regra olha dez minutos para trás, e uma aplicação tão nova não é julgada antes disso.
  fires NexusPaymentWithoutOutcome "$late" 300 350
  fires NexusPaymentReconciliationStopped "$stopped" 570 660

  echo "== payments: recovery, first of the reconciliation"
  still_firing NexusPaymentWithoutOutcome NexusPaymentReconciliationStopped
  release_database
  recovered=$(date +%s)
  clears NexusPaymentReconciliationStopped "$recovered" 90
  still_firing NexusPaymentWithoutOutcome

  echo "== payments: the provider answers again, and the owner opens the page of the payment"
  docker compose up --detach --no-build --no-deps app > /dev/null 2>&1
  silent_provider=false
  wait_for_application
  sign_in bia "$(username_of bia)"
  recovered=$(date +%s)
  for _ in $(seq 20); do
    if grep -q '"status":"CONFIRMED"' <<< "$(browser bia \
      "$APP/app/api/v1/organizations/$organization/payments/$payment")"; then break; fi
    sleep 3
  done
  check "HTTP  the payment is confirmed without anybody touching it" CONFIRMED \
    "$(admin "select status from public.payments where id = '$payment'")"
  clears NexusPaymentWithoutOutcome "$recovered" 120
}

treatment_group() {
  echo "== treatment: two cards whose answer was lost, and an operator with a login of their own"
  local kept closed first second refusal started divergence _
  create_laboratory_identities caio
  silent_provider=true
  simulate timeout
  sign_in caio "$(username_of caio)"
  kept=$(create_organization caio Localizada localizada)
  closed=$(create_organization caio Encerrada encerrada)
  first=$(buy caio "$kept")
  second=$(buy caio "$closed")
  check "SQL   the first payment is now sixteen minutes old" 1 "$(age_payment "$first")"
  check "SQL   the second payment is now sixteen minutes old" 1 "$(age_payment "$second")"
  simulate approved
  silent_provider=false
  sign_in caio "$(username_of caio)"

  register_operator demo
  check "SQL   the operator sees both, without an outcome" 2 \
    "$(as_operator waiting | grep -cE "($first|$second)\|\|WITHOUT_OUTCOME\|" || true)"
  refusal=$(docker compose exec -T -e PGPASSWORD="$operator_password" postgres psql -h localhost \
    -U "$operator" -d nexus -Atqc "select count(*) from public.payments" 2>&1 || true)
  check "SQL   the operator reads no table" "ERROR:  permission denied for table payments" "$refusal"

  echo "== treatment: the operator finds the first charge, and the application cannot apply the answer"
  hold_table subscriptions
  for _ in 1 2; do
    started=$(date +%s)
    as_operator locate-charge organization_id="$kept" payment_id="$first" \
      charge="SIM-PAID-4990-0-${first//-/}" reference=ALERTS-DEMO-0001 > /dev/null
    # Até dez segundos até a próxima rodada, e cinco esperando pela tabela.
    sleep 20
  done
  fires NexusPaymentChecksFailing "$started" 5 75
  release_database
  # Ninguém pergunta de novo: a próxima vez vem sozinha, no máximo uns quatro minutos depois de a
  # cobrança ser localizada.
  wait_for_payment "$first" CONFIRMED
  check "HTTP  the first organization has the PRO that it paid for" PRO "$(plan_of caio "$kept")"

  echo "== treatment: the second is closed as not charged, and its charge appears afterwards"
  as_operator close-uncharged organization_id="$closed" payment_id="$second" \
    reference=ALERTS-DEMO-0002 > /dev/null
  wait_for_payment "$second" CANCELED
  started=$(date +%s)
  as_operator locate-charge organization_id="$closed" payment_id="$second" \
    charge="SIM-PAID-4990-0-${second//-/}" reference=ALERTS-DEMO-0003 > /dev/null
  # A próxima rodada, e depois o envio, a coleta e a avaliação. A regra em si não espera.
  fires NexusPaymentDivergenceUntreated "$started" 0 75
  check "HTTP  money that came late starts no plan" FREE "$(plan_of caio "$closed")"
  divergence=$(admin "select id from public.payment_divergences where payment_id = '$second'")
  still_firing NexusPaymentDivergenceUntreated
  started=$(date +%s)
  as_operator treat-divergence organization_id="$closed" divergence_id="$divergence" \
    outcome=MONEY_RETURNED reference=ALERTS-DEMO-0004 > /dev/null
  clears NexusPaymentDivergenceUntreated "$started" 75

  echo "== treatment: the money of the first is returned, and its plan ends"
  as_operator record-reversal organization_id="$kept" payment_id="$first" kind=REFUND \
    reference=ALERTS-DEMO-0005 > /dev/null
  check "HTTP  the first organization is back to the FREE limit" FREE "$(plan_of caio "$kept")"
  check "SQL   nothing is left to treat" 0 "$(as_operator waiting | wc -l | tr -d ' ')"
  check "SQL   the history of the first names the operator in each act" 3 \
    "$(as_operator history organization_id="$kept" payment_id="$first" | grep -c "${operator//_/-}" || true)"
  disable_operator
}

wait_for_payment() { # wait_for_payment <pagamento> <situação>
  local _
  for _ in $(seq 60); do
    if [ "$(admin "select status from public.payments where id = '$1'")" = "$2" ]; then break; fi
    sleep 4
  done
  check "SQL   the payment is $2" "$2" "$(admin "select status from public.payments where id = '$1'")"
}

application_group() {
  echo "== application: stopped"
  local stopped started
  docker compose stop app > /dev/null 2>&1
  stopped=$(date +%s)
  fires NexusTelemetryMissing "$stopped" 165 225
  docker compose start app > /dev/null 2>&1
  started=$(date +%s)
  wait_for_application
  wait_for_new_process "$started"
  clears NexusTelemetryMissing "$started" 120

  echo "== application: restarted twice more, three process starts in fifteen minutes"
  local _
  for _ in 1 2; do
    started=$(date +%s)
    docker compose restart app > /dev/null 2>&1
    wait_for_application
    wait_for_new_process "$started"
  done
  fires NexusRestartLoop "$started" 0 120
}

if [ "$(value_of 'process_uptime_seconds')" = 0 ] || [ "$(value_of 'up == 1')" != 6 ]; then
  echo "The observability profile must be running and receiving metrics (see the header)." >&2
  exit 1
fi
if [ "$(admin "select count(*) from public.databasechangeloglock where locked")" != 0 ]; then
  echo "The migration lock is already taken; this script does not touch a lock it did not take." >&2
  exit 1
fi
check "PROM  no alert before the symptoms" "" "$(firing)"
check "PROM  no notification channel: a fired alert is seen, not delivered" 0 \
  "$(get "$PROM/api/v1/alertmanagers" | python3 -c 'import json,sys; print(len(json.load(sys.stdin)["data"]["activeAlertmanagers"]))')"

for group in "${@:-requests database provider payments treatment application}"; do
  for name in $group; do "${name}_group"; done
done

echo
if [ "$failures" -eq 0 ]; then echo "All checks passed."; else echo "$failures check(s) failed."; exit 1; fi

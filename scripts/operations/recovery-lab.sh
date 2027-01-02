#!/usr/bin/env bash
#
# Exercício descartável de recuperação do banco do Nexus (VAL-03): origem, backup, destino
# independente, restauração, verificação, subida da aplicação, cenários de falha e tempos.
#
# Uso:
#   scripts/operations/recovery-lab.sh <imagem da aplicação> <pasta de backup fora do repositório>
#
# Tudo roda numa rede própria do Docker, com containers próprios (nexus-recovery-*), senhas
# aleatórias próprias (geradas aqui, nunca impressas) e portas próprias em 127.0.0.1 (15432 origem,
# 15433 destino, 15434 destino sem provisionamento, 18080 aplicação). O ambiente de desenvolvimento,
# o volume e o .env dele nunca são tocados. Os containers e a rede são removidos na saída, mesmo em
# falha; os arquivos de backup ficam na pasta indicada, fora do repositório.
#
# Os dados são sintéticos: duas identidades e duas organizações gravadas pela role de runtime nas
# tabelas de verdade: identidades, organizações, memberships e o que o provisionamento acrescenta
# (período do plano, contador de uso, evento de auditoria, registro de idempotência), mais projetos,
# tarefas, uma suspensão e pagamentos. Tabela que ainda não existe não é exercitada; as conferências
# dela entram na verificação quando a capacidade existir.

# shellcheck source-path=SCRIPTDIR
# shellcheck source=lib/postgres-tools.sh
. "$(dirname "$0")/lib/postgres-tools.sh"

app_image=${1:?usage: recovery-lab.sh <application image> <backup directory>}
backup_root=$(safe_output_dir "${2:?usage: recovery-lab.sh <application image> <backup directory>}")
network=nexus-recovery-lab
source_port=15432 target_port=15433 bare_port=15434 app_port=18080
image=$(postgres_tools_image)
# As cópias feitas abaixo para os cenários de falha têm os mesmos dados do backup.
umask 077

secret() { od -An -N24 -tx1 /dev/urandom | tr -d ' \n'; }
POSTGRES_SUPERUSER_PASSWORD=$(secret)
NEXUS_DB_MIGRATOR_PASSWORD=$(secret)
NEXUS_DB_APP_PASSWORD=$(secret)
export POSTGRES_SUPERUSER_PASSWORD NEXUS_DB_MIGRATOR_PASSWORD NEXUS_DB_APP_PASSWORD

cleanup() {
  docker rm -f nexus-recovery-source nexus-recovery-target nexus-recovery-bare \
    nexus-recovery-app >/dev/null 2>&1 || true
  docker network rm "$network" >/dev/null 2>&1 || true
}
trap cleanup EXIT
cleanup
docker network create "$network" >/dev/null

results=()
record() { results+=("$1"); log "RESULT $1"; }
elapsed() { echo $(($(date +%s) - $1)); }

# start_database <nome> <porta> <provisionado: yes|no>: a mesma imagem, as mesmas configurações e o
# mesmo script de provisionamento do ambiente de desenvolvimento; "no" dá um cluster vazio para o
# cenário da recusa.
start_database() {
  local mounts=()
  [ "$3" = yes ] && mounts=(-v "$REPOSITORY_ROOT/infra/postgres/init:/docker-entrypoint-initdb.d:ro")
  docker run -d --name "$1" --network "$network" -p "127.0.0.1:$2:5432" \
    -e POSTGRES_DB=nexus -e POSTGRES_USER=postgres \
    -e POSTGRES_PASSWORD="$POSTGRES_SUPERUSER_PASSWORD" \
    -e NEXUS_DB_MIGRATOR_PASSWORD -e NEXUS_DB_APP_PASSWORD \
    "${mounts[@]}" "$image" postgres -c shared_buffers=96MB -c max_connections=40 >/dev/null
  for _ in $(seq 1 60); do
    if docker exec "$1" pg_isready --host 127.0.0.1 --username postgres --dbname nexus >/dev/null 2>&1 \
      && PGPASSWORD="$POSTGRES_SUPERUSER_PASSWORD" psql_query 127.0.0.1 "$2" nexus postgres "select 1" >/dev/null 2>&1; then
      return 0
    fi
    sleep 1
  done
  die "database $1 did not start"
}

# O job de migração (GOV-36), como o Compose o executa: a mesma imagem com o ponto de entrada do
# job, só com a credencial de migração, até o fim e antes da aplicação. Imprime o que aplicou.
migrate() {
  docker run --rm --network "$network" \
    -e NEXUS_DB_URL="jdbc:postgresql://$1:5432/nexus" -e NEXUS_DB_MIGRATOR_PASSWORD \
    --read-only --tmpfs /tmp --cap-drop ALL --security-opt no-new-privileges:true \
    --entrypoint java "$app_image" \
    -cp application.jar com.guilhermedosantoss.nexus.bootstrap.migration.DatabaseMigrationJob
}
# start_application <container do banco>: a imagem de verdade, depois do job de migração; ela se
# recusa a subir com o schema atrás do código. O provedor de identidade não é preciso para subir (as
# chaves são buscadas só quando fazem falta). As duas rotinas ficam desligadas (PAY-06): a
# reconciliação moveria a próxima pergunta dos pagamentos no banco restaurado, que volta a ser
# comparado com o backup mais adiante, e o registro dos planos que terminaram escreveria nele no dia
# em que a origem tivesse um para registrar.
start_application() {
  docker rm -f nexus-recovery-app >/dev/null 2>&1 || true
  # Só a credencial de runtime: a aplicação nunca tem a de migração.
  docker run -d --name nexus-recovery-app --network "$network" -p "127.0.0.1:$app_port:8080" \
    -e NEXUS_DB_URL="jdbc:postgresql://$1:5432/nexus" \
    -e NEXUS_DB_APP_PASSWORD \
    -e NEXUS_OIDC_ISSUER_URI=http://localhost:8081/realms/nexus \
    -e NEXUS_OIDC_JWK_SET_URI=http://identity-provider.invalid/certs \
    -e NEXUS_OIDC_TOKEN_URI=http://identity-provider.invalid/token \
    -e NEXUS_BFF_CLIENT_SECRET=recovery-lab-unused \
    -e NEXUS_PUBLIC_BASE_URL="http://localhost:$app_port" \
    -e NEXUS_PAYMENTS_RECONCILIATION_ENABLED=false \
    -e NEXUS_ENTITLEMENTS_EXPIRATION_ENABLED=false \
    --read-only --tmpfs /tmp --cap-drop ALL --security-opt no-new-privileges:true \
    "$app_image" >/dev/null
  for _ in $(seq 1 90); do
    if [ "$(curl -s --noproxy '*' -o /dev/null -w '%{http_code}' \
      "http://127.0.0.1:$app_port/actuator/health/readiness")" = 200 ]; then
      return 0
    fi
    sleep 1
  done
  docker logs nexus-recovery-app 2>&1 | tail -n 20 >&2
  die "the application did not become ready"
}
applied_by() { printf '%s' "$1" | sed -n 's/.*applied \([0-9]*\) changeset.*/\1/p'; }

as_app() { # as_app <porta> <sql>
  PGPASSWORD="$NEXUS_DB_APP_PASSWORD" pg_tool "" psql -X -v ON_ERROR_STOP=1 -At \
    -h 127.0.0.1 -p "$1" -d nexus -U nexus_app -c "$2"
}
as_admin() { PGPASSWORD="$POSTGRES_SUPERUSER_PASSWORD" psql_query 127.0.0.1 "$1" nexus postgres "$2"; }

log "== 1-3. Source: provisioned cluster, real migrations"
t=$(date +%s); start_database nexus-recovery-source $source_port yes
job=$(migrate nexus-recovery-source)
start_application nexus-recovery-source
record "source migrated by the migration job: applied $(applied_by "$job") changesets, then the application started ($(elapsed "$t") s)"
docker rm -f nexus-recovery-app >/dev/null

log "== 4-5. Synthetic data through the runtime role"
for n in 1 2; do
  identity=$(as_admin $source_port "select gen_random_uuid()")
  tenant=$(as_admin $source_port "select gen_random_uuid()")
  as_app $source_port "insert into public.identities (id, issuer, subject)
                        values ('$identity', 'https://identity.recovery-lab.invalid/realms/nexus', 'synthetic-person-$n')" >/dev/null
  as_app $source_port "begin; select set_config('app.tenant_id', '$tenant', true);
                       insert into public.tenants (id, slug, name)
                       values ('$tenant', 'synthetic-org-$n', 'Organização Sintética $n'); commit;" >/dev/null
done
# Memberships (ORG-06), também gravadas pela role de runtime dentro da transação de cada
# organização: a pessoa 1 é OWNER da organização 1 e VIEWER da 2; a pessoa 2 é MEMBER da 1. Uma
# pessoa em duas organizações é o que a consulta de memberships ainda precisa resolver depois da
# restauração.
member() { # member <organização n> <pessoa n> <papel>
  local org person
  org=$(as_admin $source_port "select id from public.tenants where slug = 'synthetic-org-$1'")
  person=$(as_admin $source_port "select id from public.identities where subject = 'synthetic-person-$2'")
  as_app $source_port "begin; select set_config('app.tenant_id', '$org', true);
                       insert into public.memberships (tenant_id, identity_id, role)
                       values ('$org', '$person', '$3'); commit;" >/dev/null
}
member 1 1 OWNER
member 2 1 VIEWER
member 1 2 MEMBER
# O que o provisionamento grava além da organização e do OWNER dela (ORG-02, ENT-01, AUD-01): o
# registro de idempotência, a base FREE, o contador de uso e o evento de auditoria, gravados pela
# role de runtime dentro da transação de cada organização, exatamente como o caso de uso os grava.
provisioned() { # provisioned <organização n> <criador n>
  local org person
  org=$(as_admin $source_port "select id from public.tenants where slug = 'synthetic-org-$1'")
  person=$(as_admin $source_port "select id from public.identities where subject = 'synthetic-person-$2'")
  as_app $source_port "begin; select set_config('app.tenant_id', '$org', true);
                       insert into public.provisioning_requests
                         (identity_id, operation, idempotency_key, payload_hash, organization_id)
                       values ('$person', 'organization.create', 'recovery-lab-key-$1-0000000',
                               encode(sha256('synthetic-org-$1'::bytea), 'hex'), '$org');
                       insert into public.subscriptions (tenant_id, id, plan_code)
                       values ('$org', gen_random_uuid(), 'FREE');
                       insert into public.usage (tenant_id) values ('$org');
                       insert into public.audit_events
                         (tenant_id, id, actor_identity_id, action, resource_type, resource_id)
                       values ('$org', gen_random_uuid(), '$person', 'organization.provisioned',
                               'organization', '$org'); commit;" >/dev/null
}
provisioned 1 1
provisioned 2 2
# Projetos (PRJ-01, ENT-02): o que uma criação grava, pela role de runtime na transação de uma
# organização: o contador avançado, o projeto, a participação de quem criou e o evento de auditoria.
# A organização 1 ganha dois projetos, criados pelo OWNER, e a 2 nenhum, então a restauração precisa
# trazer de volta contadores diferentes por organização, cada um igual aos projetos ativos dela.
project() { # project <organização n> <criador n> <projeto n>
  local org person id
  org=$(as_admin $source_port "select id from public.tenants where slug = 'synthetic-org-$1'")
  person=$(as_admin $source_port "select id from public.identities where subject = 'synthetic-person-$2'")
  id=$(as_admin $source_port "select gen_random_uuid()")
  as_app $source_port "begin; select set_config('app.tenant_id', '$org', true);
                       update public.usage set active_projects = active_projects + 1, updated_at = now()
                        where tenant_id = '$org';
                       insert into public.projects (tenant_id, id, name, description, created_by)
                       values ('$org', '$id', 'Projeto Sintético $3', null, '$person');
                       insert into public.project_members (tenant_id, project_id, identity_id)
                       values ('$org', '$id', '$person');
                       insert into public.audit_events
                         (tenant_id, id, actor_identity_id, action, resource_type, resource_id)
                       values ('$org', gen_random_uuid(), '$person', 'project.created', 'project', '$id');
                       commit;" >/dev/null
}
project 1 1 1
project 1 1 2
# Tarefas (TSK-01 a TSK-03), como a role de runtime na organização 1: uma aberta do projeto ativo,
# com quem a criou; uma concluída; e uma aberta do projeto arquivado em seguida. Assim a restauração
# traz de volta situações, um responsável que ainda precisa ser participante e a tarefa de um
# projeto arquivado. O banco carimba a versão e as datas; a situação é mudada por um update, como a
# aplicação faz.
task() { # task <projeto n> <título> <situação>
  local org person project id
  org=$(as_admin $source_port "select id from public.tenants where slug = 'synthetic-org-1'")
  person=$(as_admin $source_port "select id from public.identities where subject = 'synthetic-person-1'")
  project=$(as_admin $source_port "select id from public.projects where tenant_id = '$org' and name = 'Projeto Sintético $1'")
  id=$(as_admin $source_port "select gen_random_uuid()")
  as_app $source_port "begin; select set_config('app.tenant_id', '$org', true);
                       insert into public.tasks
                         (tenant_id, id, project_id, title, assignee_identity_id, due_date, created_by)
                       values ('$org', '$id', '$project', '$2', '$person', date '2027-03-31', '$person');
                       update public.tasks set status = '$3' where tenant_id = '$org' and id = '$id' and '$3' <> 'TODO';
                       insert into public.audit_events
                         (tenant_id, id, actor_identity_id, action, resource_type, resource_id)
                       values ('$org', gen_random_uuid(), '$person', 'task.created', 'task', '$id');
                       commit;" >/dev/null
}
task 1 'Tarefa Sintética aberta' IN_PROGRESS
task 1 'Tarefa Sintética concluída' DONE
task 2 'Tarefa Sintética do arquivado' TODO
# O arquivamento (PRJ-04), como a role de runtime numa transação só: a situação (o banco carimba
# quando), uma vaga devolvida ao contador e o evento de auditoria. A restauração precisa trazer de
# volta um projeto arquivado com o contador ainda igual aos projetos ativos.
org1=$(as_admin $source_port "select id from public.tenants where slug = 'synthetic-org-1'")
archived=$(as_admin $source_port "select id from public.projects where tenant_id = '$org1' and name = 'Projeto Sintético 2'")
creator=$(as_admin $source_port "select id from public.identities where subject = 'synthetic-person-1'")
as_app $source_port "begin; select set_config('app.tenant_id', '$org1', true);
                     update public.projects set status = 'ARCHIVED' where tenant_id = '$org1' and id = '$archived';
                     update public.usage set active_projects = active_projects - 1, updated_at = now()
                      where tenant_id = '$org1';
                     insert into public.audit_events
                       (tenant_id, id, actor_identity_id, action, resource_type, resource_id)
                     values ('$org1', gen_random_uuid(), '$creator', 'project.archived', 'project', '$archived');
                     commit;" >/dev/null
# Pagamentos (PAY-02, PAY-04, PAY-06), como a role de runtime na organização 1, pelo que uma
# restauração não pode perder: um Pix cujo período do PRO já terminou; um que foi pago, com o
# período em vigor, o dinheiro de uma segunda cobrança registrado como divergência, uma terceira que
# o provedor anunciou e sobre a qual ainda não se perguntou (PAY-05), e a resposta em que ele passou
# a negar o pagamento, à espera de uma pessoa; e um que ainda espera quem vai pagar. Os eventos da
# confirmação e do fim não têm identidade: foi a plataforma. O provedor simulado é citado pelo nome,
# para nada aqui parecer uma cobrança de verdade. O banco escreve o histórico de todos; nenhuma
# instrução abaixo o menciona.
payment() { # payment <referência> <mudanças feitas depois de a cobrança ser criada>
  local id
  id=$(as_admin $source_port "select gen_random_uuid()")
  as_app $source_port "begin; select set_config('app.tenant_id', '$org1', true);
                       insert into public.payments
                         (tenant_id, id, requested_by, plan_code, period_days, amount_cents, currency,
                          method, provider, idempotency_key, payload_hash, expires_at)
                       values ('$org1', '$id', '$creator', 'PRO', 30, 4990, 'BRL', 'PIX', 'SIMULATED',
                               'recovery-lab-$1', encode(sha256('PRO PIX'), 'hex'),
                               now() + interval '30 minutes');
                       update public.payments
                          set status = 'AWAITING_PAYMENT', provider_reference = '$1',
                              pix_code = 'synthetic-pix-code'
                        where tenant_id = '$org1' and id = '$id';
                       $(printf '%s' "$2" | sed "s/PAYMENT_ID/$id/g")
                       commit;" >/dev/null
}
# O período do PRO que a organização 1 teve antes (PAY-06): ele terminou, e a plataforma registrou
# isso na trilha de auditoria. A restauração precisa trazer de volta a marca e o evento juntos.
payment SIMULATED-CHARGE-0 "update public.payments
                               set status = 'CONFIRMED', confirmed_at = now(), pix_code = null
                             where tenant_id = '$org1' and id = 'PAYMENT_ID';
                            insert into public.subscriptions
                              (tenant_id, id, plan_code, payment_id, starts_at, ends_at)
                            values ('$org1', gen_random_uuid(), 'PRO', 'PAYMENT_ID',
                                    now() - interval '31 days', now() - interval '1 day');
                            update public.subscriptions set expiration_recorded_at = clock_timestamp()
                             where tenant_id = '$org1' and ends_at <= now();
                            insert into public.audit_events
                              (tenant_id, id, action, resource_type, resource_id)
                            select tenant_id, gen_random_uuid(), 'subscription.expired',
                                   'subscription', id::text
                              from public.subscriptions where expiration_recorded_at is not null;"
payment SIMULATED-CHARGE-1 "update public.payments
                               set status = 'CONFIRMED', confirmed_at = now(), pix_code = null
                             where tenant_id = '$org1' and id = 'PAYMENT_ID';
                            insert into public.subscriptions
                              (tenant_id, id, plan_code, payment_id, starts_at, ends_at)
                            values ('$org1', gen_random_uuid(), 'PRO', 'PAYMENT_ID', now(),
                                    now() + interval '30 days');
                            insert into public.audit_events
                              (tenant_id, id, action, resource_type, resource_id)
                            values ('$org1', gen_random_uuid(), 'payment.confirmed', 'payment', 'PAYMENT_ID');
                            insert into public.payment_divergences
                              (tenant_id, id, payment_id, provider_reference, amount_cents, currency, reason)
                            values ('$org1', gen_random_uuid(), 'PAYMENT_ID', 'SIMULATED-CHARGE-2',
                                    4990, 'BRL', 'ANOTHER_CHARGE');
                            insert into public.payment_notifications
                              (tenant_id, payment_id, provider_reference)
                            values ('$org1', 'PAYMENT_ID', 'SIMULATED-CHARGE-4');
                            insert into public.payment_contradictions
                              (tenant_id, id, payment_id, answer)
                            values ('$org1', gen_random_uuid(), 'PAYMENT_ID', 'CANCELED');"
payment SIMULATED-CHARGE-3 ""
# A suspensão (ORG-04, GOV-35), pelo procedimento do operador, do jeito que o runbook a executa: um
# operador é registrado com uma role individual em nexus_platform_operator, e a mudança roda com
# essa role como usuário da sessão (o administrador troca a autorização da sessão em vez de entrar
# com uma senha, então não existe credencial neste script). A organização 2 é suspensa com um
# motivo, uma linha de histórico e um evento de auditoria. A restauração precisa trazê-la suspensa,
# com o histórico e a trilha, e o procedimento precisa continuar funcionando no destino.
as_admin $source_port "create role recovery_lab_operator nologin in role nexus_platform_operator" >/dev/null
as_admin $source_port "insert into public.platform_operators (id, handle, db_login)
                       values (gen_random_uuid(), 'recovery-lab-operator', 'recovery_lab_operator')" >/dev/null
org2=$(as_admin $source_port "select id from public.tenants where slug = 'synthetic-org-2'")
as_admin $source_port "set session authorization recovery_lab_operator;
                       select status from public.change_organization_status(
                         '$org2', 'SUSPENDED', 'CUSTOMER_REQUEST', 'RECOVERY-LAB-0001')" >/dev/null
# O dinheiro da segunda cobrança é tratado por um operador de pagamentos (PAY-06), com um login do
# outro grupo: a restauração precisa trazer o registro de volta com o evento de auditoria dele, e o
# procedimento precisa continuar funcionando no destino.
as_admin $source_port "create role recovery_lab_payments nologin in role nexus_payment_operator" >/dev/null
as_admin $source_port "insert into public.platform_operators (id, handle, db_login)
                       values (gen_random_uuid(), 'recovery-lab-payments', 'recovery_lab_payments')" >/dev/null
as_admin $source_port "set session authorization recovery_lab_payments;
                       select t.payment_status
                         from public.payments_to_treat() w,
                              public.treat_payment_divergence(w.organization_id, w.divergence_id,
                                'MONEY_RETURNED', 'RECOVERY-LAB-0002') t
                        where w.reason = 'ANOTHER_CHARGE'" >/dev/null
record "source state: $(as_admin $source_port "select count(*) from public.identities") identities, $(as_admin $source_port "select count(*) from public.tenants") organizations, $(as_admin $source_port "select count(*) from public.memberships") memberships, $(as_admin $source_port "select count(*) from public.projects") projects, $(as_admin $source_port "select count(*) from public.tasks") tasks, $(as_admin $source_port "select count(*) from public.subscriptions") plan periods, $(as_admin $source_port "select count(*) from public.payments") payments, $(as_admin $source_port "select count(*) from public.payment_status_changes") changes of their status, $(as_admin $source_port "select count(*) from public.payment_divergences") financial divergence(s), $(as_admin $source_port "select count(*) from public.payment_treatments") treated by an operator, $(as_admin $source_port "select count(*) from public.payment_notifications") charge(s) announced by the provider, $(as_admin $source_port "select count(*) from public.payment_contradictions") denial(s) of a confirmed payment, $(as_admin $source_port "select count(*) from public.audit_events") audit events, $(as_admin $source_port "select count(*) from public.provisioning_requests") idempotency records, $(as_admin $source_port "select count(*) from public.tenants where status = 'SUSPENDED'") suspended organization(s), $(as_admin $source_port "select count(*) from public.databasechangelog") changesets"

log "== 6-8. Backup and integrity"
t=$(date +%s)
dump=$(PGPASSWORD="$POSTGRES_SUPERUSER_PASSWORD" "$OPERATIONS_DIR/backup-postgres.sh" \
  --host 127.0.0.1 --port $source_port --database nexus --user postgres --output-dir "$backup_root")
record "backup: $(elapsed "$t") s end to end, $(file_bytes "$dump") bytes, checksum and table of contents verified"
base=$(basename "$dump" .dump)
# Uma gravação depois do backup: a restauração NÃO pode contê-la. É o ponto de recuperação tornado
# visível: um backup lógico tem o banco como ele estava quando o dump começou, e nada de depois.
late=$(as_admin $source_port "select gen_random_uuid()")
as_app $source_port "begin; select set_config('app.tenant_id', '$late', true);
                     insert into public.tenants (id, slug, name)
                     values ('$late', 'written-after-backup', 'Escrita depois do backup'); commit;" >/dev/null

log "== 9-10. Independent target, provisioned like a new environment"
t=$(date +%s); start_database nexus-recovery-target $target_port yes
record "target provisioned: $(elapsed "$t") s"

restore() { # restore <porta> <arquivo de backup> [confirm]: código de saída da restauração
  PGPASSWORD="$POSTGRES_SUPERUSER_PASSWORD" "$OPERATIONS_DIR/restore-postgres.sh" --backup "$2" \
    --host 127.0.0.1 --port "$1" --database nexus --user postgres \
    --confirm-target "${3:-nexus@127.0.0.1:$1}"
}
# refused <descrição> <causa> <comando...>: o comando precisa falhar, e dizer que foi por aquela
# causa. Um script que quebra também falha, e passaria por recusa se só o código de saída valesse.
refused() {
  local output
  if output=$("${@:3}" 2>&1); then
    record "NOT REFUSED: $1"
    lab_failures=$((lab_failures + 1))
  elif [[ "$output" != *"$2"* ]]; then
    record "FAILED FOR ANOTHER CAUSE: $1 -> $(sed -n 's/.*ERROR: //p' <<<"$output" | tail -n 1)"
    lab_failures=$((lab_failures + 1))
  else
    record "refused as expected: $1 -> $2"
  fi
}
verify() {
  PGPASSWORD="$POSTGRES_SUPERUSER_PASSWORD" "$OPERATIONS_DIR/verify-restored-database.sh" \
    --backup "$dump" --host 127.0.0.1 --port $target_port --database nexus --user postgres
}

# Toda conferência do exercício que não se comportou como devia: uma recusa que não aconteceu ou uma
# verificação que reprovou. São contadas, mostradas no resumo e transformadas no código de saída,
# para o exercício nunca anunciar sucesso com uma conferência reprovada.
lab_failures=0

log "== Failure scenarios (before the real restore, against the same empty target)"
refused "missing backup file" "does not exist" restore $target_port "$backup_root/does-not-exist.dump"
cp "$dump" "$backup_root/$base-tampered.dump"
for ext in manifest catalog data; do cp "$backup_root/$base.$ext" "$backup_root/$base-tampered.$ext"; done
(cd "$backup_root" && sha256_write "$base.dump" | sed "s/$base.dump/$base-tampered.dump/" >"$base-tampered.sha256")
printf 'corrupted' | dd of="$backup_root/$base-tampered.dump" bs=1 seek=4096 conv=notrunc 2>/dev/null
refused "corrupted backup (checksum mismatch)" "does not match" restore $target_port "$backup_root/$base-tampered.dump"
head -c "$(($(file_bytes "$dump") * 2 / 3))" "$dump" >"$backup_root/$base-truncated.dump"
for ext in manifest catalog data; do cp "$backup_root/$base.$ext" "$backup_root/$base-truncated.$ext"; done
(cd "$backup_root" && sha256_write "$base-truncated.dump" >"$base-truncated.sha256")
refused "truncated backup with a matching checksum (interrupted copy)" \
  "not a usable backup" restore $target_port "$backup_root/$base-truncated.dump"
# Cortado dentro da seção de dados: o índice do arquivo ainda pode ser lido, então a restauração
# começa, grava e falha pelos dados que faltam. A transação única precisa deixar o destino vazio.
head -c "$(($(file_bytes "$dump") * 97 / 100))" "$dump" >"$backup_root/$base-cut-in-data.dump"
for ext in manifest catalog data; do cp "$backup_root/$base.$ext" "$backup_root/$base-cut-in-data.$ext"; done
(cd "$backup_root" && sha256_write "$base-cut-in-data.dump" >"$base-cut-in-data.sha256")
refused "backup cut inside its data (restore starts and fails midway)" \
  "restore failed and was rolled back" restore $target_port "$backup_root/$base-cut-in-data.dump"
record "target after the failed restores: $(as_admin $target_port "select count(*) from pg_class c join pg_namespace n on n.oid = c.relnamespace where n.nspname in ('public','lookup')") application relations"
refused "restore into the source cluster" "the target is the source cluster itself" restore $source_port "$dump"
refused "target not confirmed by the operator" "--confirm-target must be exactly" restore $target_port "$dump" "nexus@127.0.0.1:9999"
refused "wrong administrator password" "cannot connect to the target database" env POSTGRES_SUPERUSER_PASSWORD=wrong-password \
  bash -c "PGPASSWORD=wrong-password '$OPERATIONS_DIR/restore-postgres.sh' --backup '$dump' --host 127.0.0.1 --port $target_port --database nexus --user postgres --confirm-target nexus@127.0.0.1:$target_port"
refused "server unreachable" "cannot connect to the target database" restore 15499 "$dump"
start_database nexus-recovery-bare $bare_port no
refused "target without the application roles (not provisioned)" \
  "the target is not provisioned" restore $bare_port "$dump"

log "== 11-12. Restore"
t=$(date +%s); restore $target_port "$dump"
record "restore: $(elapsed "$t") s end to end"
refused "second restore over a database that is no longer empty" \
  "restore only into a new, empty database" restore $target_port "$dump"

log "== 13-18. Verification"
t=$(date +%s)
if verify; then
  record "verification passed: $(elapsed "$t") s"
else
  record "VERIFICATION FAILED: $(elapsed "$t") s"
  lab_failures=$((lab_failures + 1))
fi

log "== 19-20. Application against the restored database"
t=$(date +%s); job=$(migrate nexus-recovery-target); start_application nexus-recovery-target
record "application ready on the restored database: $(elapsed "$t") s; the migration job applied $(applied_by "$job") changesets (0 expected: the restore brings the schema current)"
probe() { curl -s --noproxy '*' -o /dev/null -w '%{http_code}' "$@"; }
record "recovery point: source has $(as_admin $source_port "select count(*) from public.tenants") organizations now, the restored target $(as_admin $target_port "select count(*) from public.tenants"); the organization written after the backup is $( [ "$(as_admin $target_port "select count(*) from public.tenants where slug = 'written-after-backup'")" = 0 ] && echo absent || echo PRESENT)"
record "readiness $(probe "http://127.0.0.1:$app_port/actuator/health/readiness"), anonymous integration API $(probe "http://127.0.0.1:$app_port/api/v1/projects"), anonymous browser session $(probe "http://127.0.0.1:$app_port/app/api/v1/session")"

log "== Negative controls: the verification must reject a tampered restore"
docker rm -f nexus-recovery-app >/dev/null
as_admin $target_port "alter table public.tenants no force row level security" >/dev/null
refused "verification of a restore without FORCE ROW LEVEL SECURITY" \
  "catalog differs from the backup" verify
as_admin $target_port "alter table public.tenants force row level security" >/dev/null
as_admin $target_port "grant select on public.identities to nexus_app" >/dev/null
refused "verification of a restore where the runtime role can read identities" \
  "the runtime role can read identities directly" verify
as_admin $target_port "revoke select on public.identities from nexus_app" >/dev/null
# Um trigger desligado retiraria em silêncio a proteção da trilha de auditoria contra mudança
# (AUD-01).
as_admin $target_port "alter table public.audit_events disable trigger audit_events_reject_update_delete" >/dev/null
refused "verification of a restore where the audit trail trigger is disabled" \
  "audit_events_reject_update_delete" verify
as_admin $target_port "alter table public.audit_events enable trigger audit_events_reject_update_delete" >/dev/null
# Um pagamento cujo histórico se perdeu: a situação está lá e nada a explica (PAY-02). A proteção só
# é suspensa para estragar os dados, e volta antes da verificação, para só os dados serem julgados.
as_admin $target_port "alter table public.payment_status_changes disable trigger payment_status_changes_reject_direct_write;
                       create table public.lab_kept as select * from public.payment_status_changes where to_status = 'CONFIRMED';
                       delete from public.payment_status_changes where to_status = 'CONFIRMED';
                       alter table public.payment_status_changes enable trigger payment_status_changes_reject_direct_write" >/dev/null
# A impressão dos dados também recusa isto, então a resposta da própria conferência dos pagamentos é
# exigida.
refused "verification of a restore that lost part of the history of a payment" \
  "that their history does not explain" verify
as_admin $target_port "alter table public.payment_status_changes disable trigger payment_status_changes_reject_direct_write;
                       insert into public.payment_status_changes select * from public.lab_kept;
                       drop table public.lab_kept;
                       alter table public.payment_status_changes enable trigger payment_status_changes_reject_direct_write" >/dev/null
# Uma organização que pagou e não tem período (PAY-04): o pagamento voltou, e o plano não.
as_admin $target_port "create table public.lab_kept as select * from public.subscriptions where plan_code = 'PRO';
                       delete from public.subscriptions where plan_code = 'PRO'" >/dev/null
refused "verification of a restore that lost the period of a confirmed payment" \
  "paid for and not delivered" verify
as_admin $target_port "insert into public.subscriptions select * from public.lab_kept;
                       drop table public.lab_kept" >/dev/null
# O contrário: um período do PRO pendurado no Pix que ninguém pagou ainda.
as_admin $target_port "insert into public.subscriptions (tenant_id, id, plan_code, payment_id, starts_at, ends_at)
                       select tenant_id, 'e0000000-0000-4000-8000-000000000001', 'PRO', id, now(), now() + interval '30 days'
                         from public.payments where status = 'AWAITING_PAYMENT'" >/dev/null
refused "verification of a restore with a PRO period whose payment is not confirmed" \
  "1 PRO period(s) that nobody paid for" verify
as_admin $target_port "delete from public.subscriptions where id = 'e0000000-0000-4000-8000-000000000001'" >/dev/null
# Um Pix cuja próxima pergunta não voltou (PAY-06): ninguém jamais perguntaria ao provedor sobre
# ele.
as_admin $target_port "create table public.lab_kept as
                         select c.* from public.payment_checks c
                           join public.payments p on (p.tenant_id, p.id) = (c.tenant_id, c.payment_id)
                          where p.status = 'AWAITING_PAYMENT';
                       delete from public.payment_checks c using public.lab_kept k
                        where (c.tenant_id, c.payment_id) = (k.tenant_id, k.payment_id)" >/dev/null
refused "verification of a restore that lost the next check of a payment" \
  "1 payment(s) left out of the reconciliation" verify
as_admin $target_port "insert into public.payment_checks select * from public.lab_kept;
                       drop table public.lab_kept" >/dev/null
# Um pagamento confirmado com uma cobrança anunciada pelo provedor, e sem próxima pergunta (PAY-05).
as_admin $target_port "create table public.lab_kept as
                         select c.* from public.payment_checks c
                           join public.payment_notifications n
                             on (n.tenant_id, n.payment_id) = (c.tenant_id, c.payment_id);
                       update public.payment_checks c set next_check_at = null from public.lab_kept k
                        where (c.tenant_id, c.payment_id) = (k.tenant_id, k.payment_id)" >/dev/null
refused "verification of a restore that forgot a charge announced by the provider" \
  "1 payment(s) left out of the reconciliation" verify
as_admin $target_port "update public.payment_checks c set next_check_at = k.next_check_at
                         from public.lab_kept k
                        where (c.tenant_id, c.payment_id) = (k.tenant_id, k.payment_id);
                       drop table public.lab_kept" >/dev/null
# O que um operador fez sobre um pagamento, sem o evento de auditoria daquele ato (PAY-06).
as_admin $target_port "alter table public.audit_events disable trigger audit_events_reject_update_delete;
                       create table public.lab_kept as select * from public.audit_events where action = 'payment.divergence_treated';
                       delete from public.audit_events where action = 'payment.divergence_treated';
                       alter table public.audit_events enable trigger audit_events_reject_update_delete" >/dev/null
refused "verification of a restore that lost the audit event of a treatment" \
  "1 treatment(s) of payments without their audit event" verify
as_admin $target_port "insert into public.audit_events select * from public.lab_kept;
                       drop table public.lab_kept" >/dev/null
# Um período cujo fim foi registrado, sem o evento que o conta (PAY-06): ninguém o escreveria de
# novo.
as_admin $target_port "alter table public.audit_events disable trigger audit_events_reject_update_delete;
                       create table public.lab_kept as select * from public.audit_events where action = 'subscription.expired';
                       delete from public.audit_events where action = 'subscription.expired';
                       alter table public.audit_events enable trigger audit_events_reject_update_delete" >/dev/null
refused "verification of a restore that lost the audit event of a plan that ended" \
  "1 period(s) whose recorded end and audit event do not match" verify
as_admin $target_port "insert into public.audit_events select * from public.lab_kept;
                       drop table public.lab_kept" >/dev/null
if verify >/dev/null 2>&1; then record "verification passes again once every change is undone"; else record "VERIFICATION STILL FAILING after undoing the changes"; lab_failures=$((lab_failures + 1)); fi
as_admin $target_port "update public.tenants set name = name || ' (changed)' where slug = 'synthetic-org-1'" >/dev/null
refused "verification of a restore whose data differs from the backup" \
  "data differs from the backup in: public.tenants" verify

log "== Summary"
printf '%s\n' "${results[@]}"
printf 'backup kept in %s (%s.*)\n' "$backup_root" "$base"
printf 'environment: %s, %s CPUs, %s MiB of memory\n' "$(uname -sr)" "$(nproc 2>/dev/null || echo ?)" \
  "$(awk '/MemTotal/ {print int($2/1024)}' /proc/meminfo 2>/dev/null || echo ?)"
if [ "$lab_failures" -ne 0 ]; then
  printf 'RECOVERY EXERCISE FAILED: %s check(s) did not behave as required\n' "$lab_failures"
  exit 1
fi
printf 'recovery exercise passed: every refusal happened and every verification passed\n'

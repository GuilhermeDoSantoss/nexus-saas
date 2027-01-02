#!/usr/bin/env bash
# Massa de demonstração: três empresas fictícias com pessoas, projetos, tarefas, convites e um
# pagamento de testes, criadas do jeito que uma equipe criaria.
#
# Por que pela API, e não com SQL: cada linha passa pelas mesmas regras de quem usa o produto
# (permissão, limite do plano, transições de tarefa), e a auditoria registra quem fez o quê. Uma
# carga direta no banco mostraria telas que o produto talvez não conseguisse produzir.
#
# Uso (com o ambiente do Compose em execução: docker compose up --detach --build --wait):
#   scripts/demo-data.sh
#
# Depois, entre em http://localhost:8080 como qualquer pessoa da lista que o script imprime. A senha
# é a mesma das pessoas sintéticas do realm: NEXUS_SYNTHETIC_USER_PASSWORD, no .env. Ela não é
# impressa.
#
# Roda uma vez por volume: se as empresas já existem, avisa e não muda nada, mesmo que uma execução
# anterior tenha parado no meio. Para recomeçar, apague o volume (docker compose down --volumes) e suba
# o ambiente de novo.
#
# Tudo é fictício: nomes de pessoas e de empresas, projetos e e-mails (example.test é reservado para
# testes, RFC 6761). O plano PRO é contratado no provedor de pagamento simulado, que não move
# dinheiro.
#
# Precisa de bash 4 ou mais novo e do date do GNU. Foi executado só no Linux.
set -euo pipefail
cd "$(dirname "$0")/.."
set -a
# shellcheck disable=SC1091
. ./.env
set +a
# shellcheck source=scripts/lib/laboratory-identities.sh
. scripts/lib/laboratory-identities.sh

APP="http://localhost:${NEXUS_HTTP_PORT:-8080}"
API=/app/api/v1
jars=$(mktemp -d)
trap 'rm -rf "$jars"' EXIT

# O que já foi criado fica: desfazer pela API não é possível, porque o produto não apaga organizações.
fail() {
  echo "demo data: $1" >&2
  echo "demo data: to start over, run docker compose down --volumes and bring the environment up again" >&2
  exit 1
}

# ------------------------------------------------------------------ pessoas e sessão

# A pessoa no provedor de identidade local. As dos laboratórios são apagadas no fim; estas ficam,
# para alguém entrar como elas.
create_person() { # create_person <usuário> <nome> <sobrenome>
  local status
  status=$(printf '{"username":"%s","email":"%s@example.test","emailVerified":true,"enabled":true,"firstName":"%s","lastName":"%s","requiredActions":[],"credentials":[{"type":"password","value":"%s","temporary":false}]}' \
    "$1" "$1" "$2" "$3" "$NEXUS_SYNTHETIC_USER_PASSWORD" \
    | curl -sS --noproxy '*' --max-time 15 -o /dev/null -w '%{http_code}' -X POST \
      -H "Authorization: Bearer $(laboratory_admin_token)" -H "Content-Type: application/json" \
      --data @- "$laboratory_keycloak/admin/realms/nexus/users")
  # 409: a pessoa já existe, de uma execução anterior.
  case "$status" in
    201 | 409) ;;
    *) fail "the identity provider answered $status when creating $1" ;;
  esac
}

browser() { # browser <pessoa> <args do curl...>: cookies por pessoa, sem seguir redirecionamentos
  local person=$1
  shift
  curl -sS --noproxy '*' --max-time 30 -c "$jars/$person" -b "$jars/$person" "$@"
}

sign_in() { # sign_in <usuário>
  local action callback
  action=$(browser "$1" "$(browser "$1" -o /dev/null -w '%{redirect_url}' "$APP/oauth2/authorization/keycloak")" \
    | tr -d '\n' | sed -n 's/.*<form[^>]*id="kc-form-login"[^>]*action="\([^"]*\)".*/\1/p' | sed 's/&amp;/\&/g')
  # A senha vai pela entrada padrão, então não aparece na lista de processos.
  callback=$(printf '%s' "$NEXUS_SYNTHETIC_USER_PASSWORD" | browser "$1" -o /dev/null -w '%{redirect_url}' \
    --data-urlencode "username=$1" --data-urlencode password@- --data-urlencode "credentialId=" "$action")
  browser "$1" -o /dev/null "$callback"
  browser "$1" -o /dev/null "$APP$API/session"
}

csrf_of() { awk '$6 == "XSRF-TOKEN" { v = $7 } END { print v }' "$jars/$1"; }

# Uma requisição que precisa dar certo: a demonstração não fica pela metade em silêncio. A recusa
# mostra só o código do erro, nunca o corpo inteiro.
request() { # request <pessoa> <método> <caminho> [corpo] [cabeçalho extra]: imprime o corpo da resposta
  local answer status args=(-X "$2" -H "X-XSRF-TOKEN: $(csrf_of "$1")")
  [ -z "${4:-}" ] || args+=(-H "Content-Type: application/json" --data "$4")
  [ -z "${5:-}" ] || args+=(-H "$5")
  answer=$(browser "$1" -w ' %{http_code}' "${args[@]}" "$APP$API$3")
  status=${answer##* }
  case "$status" in
    2??) printf '%s' "${answer% *}" ;;
    *) fail "$2 $3 as $1 answered $status $(printf '%s' "$answer" | sed -n 's/.*"code":"\([^"]*\)".*/\1/p')" ;;
  esac
}

field() { sed -n "s/.*\"$1\":\"\\([^\"]*\\)\".*/\\1/p"; } # field <nome>: o valor em um JSON de um nível
key() { printf 'Idempotency-Key: %s' "$(od -An -N16 -tx1 /dev/urandom | tr -d ' \n')"; }

declare -A identity project

# ------------------------------------------------------------------ o que uma equipe faz

create_organization() { # create_organization <pessoa> <nome> <identificador>
  request "$1" POST /organizations "{\"name\":\"$2\",\"slug\":\"$3\"}" "$(key)" | field id
}

join() { # join <quem convida> <organização> <usuário> <papel>: convite e aceite, cada um na sua sessão
  local token
  token=$(request "$1" POST "/organizations/$2/invitations" \
    "{\"email\":\"$3@example.test\",\"role\":\"$4\"}" | field token)
  request "$3" POST /invitations/accept "{\"token\":\"$token\"}" >/dev/null
}

new_project() { # new_project <pessoa> <organização> <apelido> <nome> <descrição> [participante...]
  local who=$1 organization=$2 alias=$3 name=$4 description=$5 participant
  shift 5
  project[$alias]=$(request "$who" POST "/organizations/$organization/projects" \
    "{\"name\":\"$name\",\"description\":\"$description\"}" | field id)
  for participant in "$@"; do
    request "$who" PUT "/organizations/$organization/projects/${project[$alias]}/members/${identity[$participant]}" >/dev/null
  done
}

# Cria a tarefa e a leva até a situação pedida pelo caminho que o ciclo de vida permite. Quem muda a
# situação é o responsável, para o histórico ter mais de um autor.
new_task() { # new_task <pessoa> <organização> <projeto> <situação> <prazo em dias> <responsável|-> <título>
  local assignee="" path id step steps=() version=0 actor=$1
  path="/organizations/$2/projects/${project[$3]}/tasks"
  if [ "$6" != - ]; then
    assignee=",\"assigneeId\":\"${identity[$6]}\""
    actor=$6
  fi
  id=$(request "$1" POST "$path" \
    "{\"title\":\"$7\",\"dueDate\":\"$(date -u -d "$5 days" +%F)\"$assignee}" | field id)
  case "$4" in
    TODO) ;;
    IN_PROGRESS) steps=(IN_PROGRESS) ;;
    BLOCKED) steps=(IN_PROGRESS BLOCKED) ;;
    DONE) steps=(IN_PROGRESS DONE) ;;
    CANCELED) steps=(CANCELED) ;;
    *) fail "unknown task status $4" ;;
  esac
  for step in "${steps[@]}"; do
    request "$actor" PATCH "$path/$id" "{\"status\":\"$step\"}" "If-Match: \"$version\"" >/dev/null
    version=$((version + 1))
  done
}

# Contrata o PRO pelo Pix simulado e espera a confirmação, que vem da reconciliação, e não da
# resposta à compra. O documento é o exemplo que a Receita Federal publica para o CNPJ com letras.
subscribe() { # subscribe <proprietário> <organização>
  local payment status
  payment=$(request "$1" POST "/organizations/$2/payments" \
    '{"plan":"PRO","method":"PIX","payerDocument":"12.ABC.345/01DE-35"}' "$(key)" | field id)
  for _ in $(seq 1 60); do
    status=$(request "$1" GET "/organizations/$2/payments/$payment" | field status)
    [ "$status" != CONFIRMED ] || return 0
    sleep 3
  done
  fail "the simulated payment is still $status after three minutes"
}

# ------------------------------------------------------------------ as três empresas

echo "== pessoas"
people=(helena.prado marcos.tavares julia.nogueira rafael.lima beatriz.couto tiago.moraes)
create_person helena.prado Helena Prado
create_person marcos.tavares Marcos Tavares
create_person julia.nogueira Júlia Nogueira
create_person rafael.lima Rafael Lima
create_person beatriz.couto Beatriz Couto
create_person tiago.moraes Tiago Moraes
for person in "${people[@]}"; do
  sign_in "$person"
  identity[$person]=$(request "$person" GET /session | field identityId)
  [ -n "${identity[$person]}" ] || fail "$person could not sign in"
done
organizations=$(request helena.prado GET /organizations)
if [[ $organizations == *'"slug":"aurora-digital"'* ]]; then
  echo "As empresas da demonstração já existem neste volume; nada foi alterado."
  exit 0
fi

echo "== Aurora Digital: equipe completa, plano PRO"
aurora=$(create_organization helena.prado "Aurora Digital" aurora-digital)
join helena.prado "$aurora" marcos.tavares ADMIN
join helena.prado "$aurora" julia.nogueira MANAGER
join helena.prado "$aurora" rafael.lima MEMBER
join helena.prado "$aurora" beatriz.couto MEMBER
join helena.prado "$aurora" tiago.moraes VIEWER
request helena.prado POST "/organizations/$aurora/invitations" '{"email":"camila.reis@example.test","role":"MEMBER"}' >/dev/null

new_project helena.prado "$aurora" portal "Portal do cliente" \
  "Área em que cada cliente acompanha entregas, prazos e documentos do contrato." julia.nogueira rafael.lima beatriz.couto
new_project julia.nogueira "$aurora" campo "Aplicativo de campo" \
  "Registro de visitas técnicas pelo celular, com fotos e assinatura do responsável." rafael.lima beatriz.couto
new_project helena.prado "$aurora" faturamento "Migração do faturamento" \
  "Saída das planilhas para o sistema financeiro, com conferência mês a mês." marcos.tavares julia.nogueira
new_project julia.nogueira "$aurora" lancamento "Campanha de lançamento" \
  "Peças, calendário e canais do lançamento do primeiro trimestre." beatriz.couto tiago.moraes
new_project helena.prado "$aurora" site "Site institucional" \
  "Nova identidade, páginas de serviço e formulário de contato." julia.nogueira

# Com cinco projetos ativos o FREE está cheio: os próximos só existem porque o PRO foi contratado.
echo "== Aurora Digital: contratação do PRO (pagamento de testes; a confirmação leva alguns segundos)"
subscribe helena.prado "$aurora"
new_project marcos.tavares "$aurora" suporte "Central de atendimento" \
  "Base de respostas e fila única para os pedidos dos clientes." rafael.lima
new_project helena.prado "$aurora" dados "Painel de indicadores" \
  "Números de entrega e de prazo reunidos para a reunião mensal." marcos.tavares julia.nogueira

echo "== Aurora Digital: tarefas"
new_task julia.nogueira "$aurora" portal DONE -12 rafael.lima "Desenhar o fluxo de acesso do cliente"
new_task julia.nogueira "$aurora" portal DONE -6 beatriz.couto "Revisar os textos das telas de documento"
new_task julia.nogueira "$aurora" portal IN_PROGRESS 2 rafael.lima "Publicar o ambiente de homologação"
new_task julia.nogueira "$aurora" portal IN_PROGRESS -1 beatriz.couto "Organizar os contratos por cliente"
new_task julia.nogueira "$aurora" portal BLOCKED 4 rafael.lima "Integrar a assinatura digital"
new_task helena.prado "$aurora" portal TODO 9 julia.nogueira "Preparar o treinamento da equipe de contas"
new_task helena.prado "$aurora" portal TODO 14 - "Definir a política de retenção dos documentos"
new_task helena.prado "$aurora" portal CANCELED 3 - "Importar os contratos anteriores a 2020"
new_task julia.nogueira "$aurora" campo DONE -9 rafael.lima "Mapear as visitas da equipe técnica"
new_task julia.nogueira "$aurora" campo DONE -4 rafael.lima "Validar o modo sem conexão"
new_task julia.nogueira "$aurora" campo IN_PROGRESS 3 beatriz.couto "Testar a câmera em aparelhos antigos"
new_task julia.nogueira "$aurora" campo TODO 8 rafael.lima "Escrever o guia de instalação"
new_task helena.prado "$aurora" faturamento DONE -7 marcos.tavares "Conferir os saldos de dezembro"
new_task helena.prado "$aurora" faturamento IN_PROGRESS 5 marcos.tavares "Conciliar os lançamentos de janeiro"
new_task helena.prado "$aurora" faturamento BLOCKED -2 julia.nogueira "Receber o plano de contas do contador"
new_task julia.nogueira "$aurora" lancamento DONE -3 beatriz.couto "Aprovar o conceito da campanha"
new_task julia.nogueira "$aurora" lancamento IN_PROGRESS 6 beatriz.couto "Produzir as peças para redes sociais"
new_task julia.nogueira "$aurora" lancamento TODO 12 beatriz.couto "Montar o calendário de publicação"
new_task helena.prado "$aurora" site DONE -5 julia.nogueira "Reunir os textos das páginas de serviço"
new_task helena.prado "$aurora" site TODO 10 julia.nogueira "Revisar o formulário de contato"
new_task marcos.tavares "$aurora" suporte TODO 7 rafael.lima "Escrever as vinte respostas mais pedidas"

echo "== Horizonte Tecnologia: no limite do plano FREE"
horizonte=$(create_organization marcos.tavares "Horizonte Tecnologia" horizonte-tecnologia)
join marcos.tavares "$horizonte" helena.prado MANAGER
join marcos.tavares "$horizonte" rafael.lima MEMBER
for entry in "nuvem|Mudança para a nuvem" "chamados|Fila de chamados" "backup|Cópias de segurança" \
  "rede|Rede do novo escritório" "inventario|Inventário de equipamentos"; do
  new_project marcos.tavares "$horizonte" "${entry%%|*}" "${entry#*|}" "Projeto interno da equipe de infraestrutura." rafael.lima
done
new_task marcos.tavares "$horizonte" nuvem IN_PROGRESS 11 rafael.lima "Mover o servidor de arquivos"
new_task marcos.tavares "$horizonte" backup DONE -2 rafael.lima "Testar a restauração de um arquivo"
new_task marcos.tavares "$horizonte" rede TODO 15 marcos.tavares "Pedir orçamento do cabeamento"

echo "== Atlas Engenharia: começando"
atlas=$(create_organization beatriz.couto "Atlas Engenharia" atlas-engenharia)
join beatriz.couto "$atlas" julia.nogueira ADMIN
new_project beatriz.couto "$atlas" obra "Reforma da sede" "Etapas, fornecedores e prazos da obra." julia.nogueira
new_project beatriz.couto "$atlas" laudos "Laudos técnicos" "Modelos e acompanhamento dos laudos em aberto."
new_task beatriz.couto "$atlas" obra IN_PROGRESS 6 julia.nogueira "Comparar as propostas dos fornecedores"
new_task beatriz.couto "$atlas" obra TODO 13 - "Solicitar a licença da prefeitura"

cat <<'TEXT'

Pronto. Ambiente de demonstração com dados sintéticos.

Entre em http://localhost:8080 com um destes usuários (senha: NEXUS_SYNTHETIC_USER_PASSWORD, no .env):

  helena.prado     proprietária da Aurora Digital (PRO) e gestora na Horizonte Tecnologia
  marcos.tavares   administrador na Aurora Digital e proprietário da Horizonte Tecnologia (FREE, no limite)
  julia.nogueira   gestora na Aurora Digital e administradora na Atlas Engenharia
  rafael.lima      membro na Aurora Digital e na Horizonte Tecnologia
  beatriz.couto    membro na Aurora Digital e proprietária da Atlas Engenharia
  tiago.moraes     leitor na Aurora Digital
TEXT

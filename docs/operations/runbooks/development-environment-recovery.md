# Runbook: recuperação do ambiente de desenvolvimento

> **Summary (EN):** Resetting a broken local environment, from the least to the most destructive
> action: restart one service, bring stopped services back, realign database role passwords
> without losing the volume, and delete the volume. The project rule was confirmed in runtime:
> recreating `.env` while keeping the PostgreSQL volume leaves the application crash-looping with
> `password authentication failed`, because the volume keeps the passwords it was initialised
> with. Also covered: missing `.env`, a host port already in use (which leaves the application
> container without network until it is recreated). Every level was executed on 2026-12-20, when
> the application itself ran Liquibase with the migration credential. Since `GOV-36` (2026-12-26)
> the separate `migrate` service applies the migrations before the application starts: a password
> mismatch of the migration role now makes that job exit with status 1 and leaves the application
> not started (`Created`), instead of crash-looping it.

Relacionados: [subida do ambiente local](environment-startup.md),
[a aplicação não alcança o PostgreSQL](postgresql-connection-failure.md),
[Keycloak indisponível](keycloak-unavailable.md).

## Sintoma

- `scripts/smoke-test.sh` reprova e a causa não é uma mudança de código em andamento.
- Containers do projeto parados, pausados ou em ciclo de reinício.
- `.env` apagado, recriado ou copiado de outro checkout.
- `docker compose up` falha antes de os containers ficarem saudáveis.

## Impacto

Só o ambiente local. As migrations recriam o schema e o catálogo de planos, não os dados: apagar o
volume descarta as organizações, os projetos e tudo o mais que foi criado pela aplicação ou à mão.

## Diagnóstico

Antes de apagar qualquer coisa, identifique o que está quebrado:

```bash
docker compose ps --all
docker inspect nexus-saas-app-1 \
  --format 'status={{.State.Status}} exitCode={{.State.ExitCode}} restartCount={{.RestartCount}}'
curl -sS -w ' HTTP %{http_code}\n' http://127.0.0.1:8080/actuator/health/readiness
```

| O que se vê | Causa | Ação |
|---|---|---|
| Todo comando `docker compose` falha com `required variable ... is missing a value: set ... in .env` | `.env` ausente | Criar o `.env` (seção ".env ausente") |
| `up` falha com `failed to bind host port 127.0.0.1:8080/tcp: address already in use` | Porta do host ocupada | Seção "Porta ocupada" |
| Serviço `exited` | Parado manualmente | Nível 2 |
| Serviço `paused` | Pausado | `docker compose unpause <serviço>` |
| `password authentication failed for user "nexus_migrator"`: até o GOV-36, aplicação em ciclo de reinício; desde então, serviço `migrate` encerrado com código 1 (`docker compose logs migrate`) e aplicação em `Created`, sem iniciar | Senhas do `.env` diferentes das do volume | Nível 3 ou nível 4 |
| Aplicação em ciclo de reinício, log com `UnknownHostException: postgres`, e o PostgreSQL `healthy` | Container da aplicação sem rede (depois de uma falha de porta) | Seção "Porta ocupada" |
| Aplicação `healthy`, tokens recusados com `401` depois de reiniciar o Keycloak | Chaves novas do Keycloak | Pedir token novo ([Keycloak indisponível](keycloak-unavailable.md)) |

Causa de uma falha do job de migrations (texto simples, a última linha `migration job: ...` diz o
motivo; [falha de migration](migration-failure.md)):

```bash
docker compose logs --no-log-prefix migrate | tail -n 5
```

Causa do ciclo de reinício da aplicação (requer `jq`):

```bash
docker compose logs --no-log-prefix --since 5m app | grep '^{' \
  | jq -c 'select(.log.level == "ERROR")' | tail -1 \
  | jq -r '.message, (.error.stack_trace | split("\n") | map(select(startswith("Caused by"))) | .[])'
```

Os containers em execução foram criados com a configuração atual? O hash calculado do
`compose.yaml` e do `.env` deve ser igual ao gravado no container:

```bash
docker compose config --hash app
docker inspect nexus-saas-app-1 --format '{{index .Config.Labels "com.docker.compose.config-hash"}}'
```

Formato observado (o primeiro comando prefixa o nome do serviço; em estado correto os dois
valores de 64 caracteres hexadecimais são iguais):

```text
app <hash>
<hash>
```

Não use `docker compose config` sem `--hash`: ele imprime os valores do `.env`.

O volume já existia quando o PostgreSQL subiu? Se sim, o script de roles **não** roda de novo e
as senhas antigas continuam valendo:

```bash
docker compose logs --no-log-prefix postgres | grep -i 'skipping initialization'
```

Linha observada: `PostgreSQL Database directory appears to contain a database; Skipping initialization`.
Em um volume recém-criado o comando não imprime nada.

## Causas prováveis

| Causa | Observada? |
|---|---|
| Serviço parado manualmente e não religado (`unless-stopped` não religa após `stop`) | Sim |
| `.env` recriado sem apagar o volume | Sim |
| Senha de role alterada diretamente no banco | Sim |
| `.env` ausente | Sim |
| Porta do host ocupada por outro processo | Sim |
| Override temporário deixado ativo | Sim |

## Recuperação

Use o menor nível que resolve.

### Nível 1: reiniciar um serviço

```bash
docker compose restart app
```

Mantém volume, `.env` e os outros serviços. A aplicação perde as chaves do Keycloak em cache e o
pool de conexões; as chaves são refeitas no primeiro uso, e o pool já na inicialização, quando a
verificação do schema consulta o banco (`GOV-36`). Reiniciar a aplicação não executa migrations:
o job de migrations roda no `up` (nível 2).

Não reinicie o Keycloak sem necessidade: o realm local fica em memória e cada início gera chaves
novas, o que invalida todos os tokens já emitidos.

### Nível 2: religar o que está parado e reaplicar a configuração

```bash
docker compose up --detach --build --wait
```

Inicia serviços parados e recria os containers cuja configuração mudou (por exemplo, depois de
remover um override ou de alterar o `.env`). Não toca no volume.

### Nível 3: realinhar as senhas do banco com o `.env`, preservando o volume

Para quando o `.env` mudou, ou uma senha foi alterada no banco, e o volume deve ser mantido. Se
foi o `.env` que mudou, rode antes o nível 2, para que o container do PostgreSQL seja recriado
com o `.env` atual; nesse caso o `up` terminou com erro (código 1), porque a role de migration
ainda não autenticava (em 2026-12-20, na aplicação; desde o `GOV-36`, no serviço `migrate`).
Depois:

```bash
docker compose exec -T postgres psql -v ON_ERROR_STOP=1 --username postgres --dbname nexus <<'SQL'
\getenv migrator_password NEXUS_DB_MIGRATOR_PASSWORD
alter role nexus_migrator password :'migrator_password';
\getenv app_password NEXUS_DB_APP_PASSWORD
alter role nexus_app password :'app_password';
\getenv superuser_password POSTGRES_PASSWORD
alter role postgres password :'superuser_password';
SQL
```

Saída observada: três linhas `ALTER ROLE`. Os valores são lidos das variáveis de ambiente
**dentro** do container (`\getenv`): nenhuma senha aparece no comando ou na saída.
`POSTGRES_PASSWORD` é o nome da variável dentro do container; no `.env` ela se chama
`POSTGRES_SUPERUSER_PASSWORD`. O superusuário entra sem senha pelo socket local do container, por
isso o comando funciona mesmo com as senhas divergentes. Em 2026-12-20 a aplicação não precisou
ser reiniciada: voltou na tentativa seguinte da política de reinício. Desde o `GOV-36` o job de
migrations falhado não é reiniciado (`restart: "no"`) e a aplicação nem chegou a iniciar: rode de
novo `docker compose up --detach --wait`, que executa o job e, se ele terminar com código 0, inicia
a aplicação.

### Nível 4: apagar o volume e recomeçar

Regra do projeto (`CLAUDE.md`, seção 12): **se o `.env` for recriado, o volume do PostgreSQL
precisa ser apagado junto.** É o caminho mais simples quando o volume não tem nada a preservar.

```bash
docker compose down --volumes
docker compose up --detach --build --wait
scripts/smoke-test.sh
```

`down --volumes` removeu os três containers, a rede `nexus-saas_default` e o volume
`nexus-saas_postgres-data`; a saída listou apenas esses recursos, e a imagem `nexus-saas-app`
permaneceu. Na subida seguinte o PostgreSQL inicializou o volume e criou as roles com as senhas
do `.env` atual, e o Liquibase reaplicou a migration de base. Desde o `GOV-36` quem aplica as
migrations nessa subida é o serviço `migrate`, antes de a aplicação iniciar.

### `.env` ausente

```bash
scripts/generate-local-env.sh
```

Saída observada: `.env created with random local credentials (file mode 600).` Se já existir um
`.env`, o script recusa:
`error: .env already exists; remove it (and the postgres-data volume) to start over`.

Um `.env` gerado traz senhas novas. Se já existe volume, siga com o nível 4 (ou o nível 3, para
preservar o volume). Enquanto o `.env` falta, os containers que já estavam em execução continuam
funcionando; só os comandos `docker compose` falham.

### Porta ocupada

1. Encerrar o processo que ocupa a porta. A alternativa de mudar a porta no `.env`
   (`NEXUS_HTTP_PORT`, `NEXUS_DB_PORT`, `KEYCLOAK_PORT`; segundo `.env.example`, trocar
   `NEXUS_HTTP_PORT` exige também editar o realm) **não foi validada**.
2. **Recriar o container que falhou.** Depois da falha de porta, o container da aplicação ficou
   criado sem rede; um novo `docker compose up` o iniciou assim, e ele entrou em ciclo de reinício
   com `UnknownHostException: postgres`, mesmo com o PostgreSQL saudável.

```bash
docker compose up --detach --build --wait --force-recreate app
```

## Verificação

```bash
docker compose ps --all
curl -sS -w ' HTTP %{http_code}\n' http://127.0.0.1:8080/actuator/health/readiness
scripts/smoke-test.sh
```

Esperado: três containers `healthy` (mais o serviço `migrate`, encerrado com código 0),
`{"status":"UP"} HTTP 200` e `smoke test passed`.

Depois do nível 4, o log confirma a inicialização do volume e a migration:

```bash
docker compose logs --no-log-prefix postgres \
  | grep -E 'running /docker-entrypoint-initdb.d|CREATE ROLE|init process complete'
```

```text
/usr/local/bin/docker-entrypoint.sh: running /docker-entrypoint-initdb.d/10-provision-roles.sh
CREATE ROLE
CREATE ROLE
CREATE ROLE
PostgreSQL init process complete; ready for start up.
```

A saída é de 2026-12-20, quando o script criava três roles. Hoje há uma linha `CREATE ROLE` para cada
`create role` de [`10-provision-roles.sh`](../../../infra/postgres/init/10-provision-roles.sh).

## Prevenção

- Não recriar o `.env` de um ambiente em uso. `scripts/generate-local-env.sh` já recusa
  sobrescrever um `.env` existente.
- Arquivos de override ficam fora do repositório (por exemplo em `/tmp`) e são removidos ao fim
  do diagnóstico.
- Depois de qualquer recuperação, rodar o smoke test: `docker compose up --wait` retornou sucesso
  com a readiness em `DOWN` ([a aplicação não alcança o PostgreSQL](postgresql-connection-failure.md)).
- Nunca usar `docker system prune` nem remover imagens ou volumes de outros projetos para
  "limpar" o ambiente: os comandos acima só tocam o projeto `nexus-saas`.

## Validação em runtime

Executado em 2026-12-20 no Compose local (Docker 29.9.3, Compose v5.7.1, x86_64, sandbox de
nuvem), em três rodadas: 12:49 a 13:01 UTC, com a imagem construída do commit `79603d2` (níveis
1 a 3 com senha alterada no banco); 17:19 a 17:23 UTC, com a imagem reconstruída no intervalo (id
`sha256:d688e51b65ba`, já com o contexto de tenant por transação: o jar da imagem contém
`JdbcTenantTransactionRunner`); e 17:27 a 17:29 UTC, com a mesma imagem, repetindo o reset completo
com um `.env` gerado e, depois, com o original. `docker compose up` foi executado com `--no-build`
sobre imagem construída antes, porque o build neste sandbox exige argumentos de proxy.

| Situação injetada | Como | Observado | Recuperação e tempo medido |
|---|---|---|---|
| Aplicação reiniciada (nível 1) | `docker compose restart app` | Comando retornou em 0,4 s | Readiness `200` 3,2 s depois |
| Serviço parado (nível 2) | `docker compose stop keycloak` | `exited` | `up --wait`: retornou 0 em 10,8 s |
| Override temporário ativo (nível 2) | Aplicação recriada com URL de chaves alterada | `503` em toda requisição com token | `up --wait` sem o override: 6,2 s; hash do container igual ao de `docker compose config --hash app` |
| Senha de role alterada no banco (nível 3) | `ALTER ROLE` em `nexus_app` e, depois, em `nexus_migrator` | Readiness `503` (runtime) e ciclo de reinício (migration) | `\getenv` e `alter role`: readiness `200` em 0,16 s e em 7,2 s |
| `.env` ausente | `.env` movido para fora do diretório | `docker compose ps` e `up` terminaram com código 1 e `required variable NEXUS_DB_APP_PASSWORD is missing a value: set NEXUS_DB_APP_PASSWORD in .env`; containers em execução não foram afetados (readiness `200`) | `scripts/generate-local-env.sh`: arquivo criado com modo 600, os 10 nomes de `.env.example`, nenhum placeholder; segunda execução recusada com código 1 |
| **`.env` recriado, volume mantido** | `up --wait` com o `.env` recém-gerado | PostgreSQL: `Skipping initialization`. Aplicação em ciclo de reinício com `password authentication failed for user "nexus_migrator"`; `up --wait` retornou 1 em 23,3 s com `container nexus-saas-app-1 is unhealthy`, e `restartCount` já estava em 5 | Nível 3 (três `ALTER ROLE`): readiness `200` em 6,9 s; superusuário autenticou por TCP com a senha nova; smoke test `passed` |
| Reset completo (nível 4) | `docker compose down --volumes` (cinco execuções; tempo medido em três) | Retornou em 1,5 a 1,6 s; 0 containers e 0 volumes do projeto restantes nas três vezes em que isso foi conferido | `up --wait` em volume novo: retornou 0 em 26,2 s, 26,0 s e 21,1 s; log do PostgreSQL com a execução de `10-provision-roles.sh`; changeset de base executado; aplicação iniciada em 5,9 a 6,6 s; smoke test 18 de 18 |
| Porta 8080 ocupada | Servidor HTTP temporário em `127.0.0.1:8080` antes do `up` | `failed to bind host port 127.0.0.1:8080/tcp: address already in use`, código 1; aplicação em `Created`, sem rede | Porta liberada e novo `up --wait`: **não bastou** (código 1 em 7,3 s; ciclo de reinício com `UnknownHostException: postgres`; container sem nenhuma rede em `docker inspect`; smoke test com 15 verificações reprovadas, com o Keycloak ainda iniciando). `up --wait --force-recreate app`: retornou 0 em 5,8 s; container na rede `nexus-saas_default`; `smoke test passed` |

O `.env` original do diretório de trabalho foi guardado antes dessas injeções e restaurado ao
fim (cópia idêntica byte a byte), seguido de um reset completo. O estado final é: `.env`
original, volume novo, três containers `healthy`, smoke test 18 de 18.

As execuções acima antecedem o `GOV-36` ([ADR-018](../../adr/ADR-018-separate-migration-job.md)):
as linhas que citam ciclo de reinício por `nexus_migrator` descrevem a aplicação executando o
Liquibase. Com o job de migrations, a mesma injeção para no serviço `migrate`, como registrado no
[runbook de falha de migration](migration-failure.md); os níveis 3 e 4 não foram repetidos com o
job neste runbook.

Achado registrado, não corrigido: **depois de uma falha de porta, `docker compose up` não
conserta o container que falhou**; ele precisa ser recriado.

## Não validado em runtime

- `docker compose down` sem `--volumes` seguido de subida.
- Troca de `NEXUS_HTTP_PORT`, `NEXUS_DB_PORT` ou `KEYCLOAK_PORT` no `.env` como solução para
  porta ocupada (inclusive a edição do realm exigida para `NEXUS_HTTP_PORT`). Só a liberação da
  porta foi exercitada.
- Conflito nas portas 5432 e 8081: só a 8080 foi ocupada.
- `.env` copiado de outro checkout com senhas diferentes: equivale ao `.env` recriado, mas não foi
  exercitado por esse caminho.
- Volume com dados de negócio: as tabelas de negócio são posteriores a esta validação; "preservar o
  volume" foi exercitado apenas com as tabelas do Liquibase.
- Reconstrução da imagem (`--build`) como parte da recuperação.
- A máquina de referência de 4 GB (`FND-10`) e arm64.

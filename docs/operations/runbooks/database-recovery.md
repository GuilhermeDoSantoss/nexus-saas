# Backup e recuperação do PostgreSQL

> **Summary (EN):** Logical backup (`pg_dump`, custom format) of the whole application database,
> restore into a new provisioned and empty database in a single transaction, and a verification
> that compares the catalog and the data with fingerprints taken at backup time and probes the
> isolation as the runtime role. Proven end to end in a disposable laboratory with real
> migrations, synthetic data, ten refusal scenarios and eight tampered restores. Durations
> below are laboratory observations, not targets: no RTO or RPO is promised for production.

**Estado:** procedimento implementado e executado em laboratório descartável (`VAL-03`), em
2026-12-21. Não executado em produção (não existe produção).

<p align="center">
  <a href="../../architecture/diagrams/rendered/30-database-recovery.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="../../architecture/diagrams/rendered/30-database-recovery.dark.svg">
      <img src="../../architecture/diagrams/rendered/30-database-recovery.light.svg" width="640" alt="Recuperação do banco. O administrador faz o backup lógico da origem com impressões digitais de catálogo e de dados. Um destino novo é provisionado com as roles e os schemas. A restauração recusa destino errado, arquivo inválido e banco não vazio, e roda em uma única transação. A verificação compara catálogo e dados e testa o isolamento como a role da aplicação. Só então a aplicação sobe, sem reaplicar migrations.">
    </picture>
  </a>
</p>

Fonte e variantes da imagem: [índice dos diagramas](../../architecture/diagrams/README.md), visão 30.

## Sintoma

O banco de dados se perdeu ou ficou inutilizável: volume apagado, corrupção, alteração destrutiva
por engano, migração para outro servidor. É preciso recolocar os dados em um banco novo sem perder
o modelo de isolamento entre organizações.

## Impacto

Enquanto o banco não volta, a aplicação responde `503` em readiness e nada funciona. O risco
específico de uma restauração malfeita é pior que a indisponibilidade: um banco que volta sem
`FORCE ROW LEVEL SECURITY`, com dono errado em uma função `SECURITY DEFINER` ou com um grant a
mais deixaria uma organização ler dados de outra, e tudo funcionaria normalmente.

## Diagnóstico

Antes de restaurar, confirme que restaurar é a saída certa: falha de conexão, credencial e
migration têm runbooks próprios ([conexão](postgresql-connection-failure.md),
[migration](migration-failure.md)). Restaure quando os dados, e não o acesso a eles, se perderam.

## Causas prováveis

Perda do volume do PostgreSQL, comando destrutivo executado no banco errado, corrupção de disco,
troca de servidor.

## Recuperação

Quem executa: o **administrador do cluster**, o mesmo nível que provisiona roles e schemas. A
aplicação e a role de migrations não podem restaurar: transferir uma função de lookup para
`nexus_lookup` exige `CREATE` no schema `lookup`, que nenhuma role da aplicação tem fora da própria
migration ([ADR-013](../../adr/ADR-013-lookup-function-ownership.md)). Nenhuma role da aplicação
recebe superusuário, `BYPASSRLS` ou privilégio extra para restaurar.

Senhas entram só por variável de ambiente (`PGPASSWORD`, `NEXUS_DB_APP_PASSWORD`), nunca na linha
de comando. Os scripts usam o `pg_dump`, o `pg_restore` e o `psql` da mesma imagem do PostgreSQL
fixada no `compose.yaml`, então a versão das ferramentas é sempre a do servidor.

### 1. Backup (rotina, antes de qualquer incidente)

```bash
PGPASSWORD=<senha do administrador> scripts/operations/backup-postgres.sh \
  --host 127.0.0.1 --port 5432 --database nexus --user postgres \
  --output-dir /caminho/seguro/fora/do/repositorio
```

Gera, com permissão `0600` e só depois de completos:

| Arquivo | Conteúdo |
|---|---|
| `nexus-<UTC>.dump` | `pg_dump` em formato custom do banco inteiro: schemas `public`, `lookup` e `identity_profile` e os privilégios padrão da role de migrations |
| `nexus-<UTC>.sha256` | Checksum do dump |
| `nexus-<UTC>.manifest` | Identificador do cluster de origem, versão, horário de início (o ponto de recuperação), duração e tamanho |
| `nexus-<UTC>.catalog` | Impressão digital do catálogo: donos, grants (inclusive por coluna), RLS e `FORCE`, policies, funções de lookup, triggers e se estão habilitados, constraints, índices, atributos e membros das roles |
| `nexus-<UTC>.data` | Por tabela: número de linhas e checksum do conteúdo, histórico do Liquibase incluído |

O script recusa diretório dentro do repositório, e o `.gitignore` ignora `*.dump`: backup tem
dados de clientes e não pode estar a um `git add` de ser publicado.

### 2. Destino novo e provisionado

Um PostgreSQL novo, da mesma versão ou mais nova, provisionado pelo mesmo
`infra/postgres/init/10-provision-roles.sh` de um ambiente novo: as oito roles do script e os schemas
`public`, `lookup` e `identity_profile`, com dono `nexus_migrator`. A restauração confere cada um e
recusa o destino a que falte algum. As roles nunca vêm do dump: são objetos do cluster, e seus
atributos (sem superusuário, sem `BYPASSRLS`) ficam sob controle do script de provisionamento.

Os logins individuais dos operadores também são objetos do cluster e não estão no script nem no dump.
A comparação de catálogo os deixa de fora. Depois da restauração, cada operador que continuar
autorizado é cadastrado de novo com um login novo, e o antigo é desativado, como descreve o runbook de
[suspensão](organization-suspension.md). O histórico do que cada um fez volta com os dados.

### 3. Restauração

```bash
PGPASSWORD=<senha do administrador do destino> scripts/operations/restore-postgres.sh \
  --backup /caminho/seguro/nexus-<UTC>.dump \
  --host <destino> --port <porta> --database nexus --user postgres \
  --confirm-target nexus@<destino>:<porta>
```

Antes de escrever qualquer coisa, o script recusa:

| Situação | Mensagem (resumo) |
|---|---|
| Arquivo inexistente ou arquivo companheiro faltando | `backup file ... does not exist` |
| Checksum diferente | `checksum ... does not match` |
| Índice do dump ilegível | `the table of contents ... cannot be read` |
| Destino é o próprio cluster de origem (mesmo identificador de sistema, qualquer endereço) | `the target is the source cluster itself` |
| `--confirm-target` diferente do destino | `--confirm-target must be exactly ...` |
| Servidor inacessível ou credencial errada | `cannot connect to the target database` |
| Usuário não é o administrador | `the restore must run as the cluster administrator` |
| Servidor de destino mais antigo que a origem | `the target server ... is older than the source` |
| Destino com qualquer objeto da aplicação | `the target already holds ...; restore only into a new, empty database` |
| Destino sem as roles ou schemas provisionados | `the target is not provisioned (...)` |

A restauração roda em **uma transação** (`--single-transaction --exit-on-error`), com donos e
grants como no dump (sem `--no-owner`, sem `--no-privileges`). Falhou no meio: nada fica no
destino, e a mensagem diz quantas relações sobraram (zero).

### 4. Verificação, antes de qualquer conexão da aplicação

```bash
PGPASSWORD=<senha do administrador> NEXUS_DB_APP_PASSWORD=<senha da role de runtime> \
  scripts/operations/verify-restored-database.sh \
  --backup /caminho/seguro/nexus-<UTC>.dump \
  --host <destino> --port <porta> --database nexus --user postgres
```

Reprova o banco restaurado se qualquer item falhar:

1. Catálogo idêntico ao do backup (547 fatos no laboratório de 2026-12-30: tabelas, policies, grants,
   funções restritas, triggers, constraints e roles).
2. Dados idênticos: contagem e checksum por tabela, histórico do Liquibase incluído.
3. Isolamento testado **como `nexus_app`**: sem contexto, nenhuma organização; com o contexto de
   cada organização, só ela; contexto malformado falha; `identities` ilegível diretamente; sem
   `UPDATE` de `id`, `slug`, `status` ou `created_at` em `tenants`, e a alteração do nome (`ORG-03`)
   alcança só a organização da transação (nenhuma sem contexto; testada com rollback); a função
   de lookup resolve uma identidade registrada e nada para uma desconhecida; sem contexto, nenhuma membership; cada organização vê exatamente as suas
   memberships; o lookup de memberships devolve, para a pessoa com mais vínculos ativos, o mesmo
   conjunto que o administrador calcula, e nada para um principal desconhecido; o lookup de
   provisionamento responde à própria identidade e nada a outra; `provisioning_requests` ilegível
   diretamente; um período de plano não pode ser gravado para outra organização; a trilha de
   auditoria recusa alteração até do administrador (o trigger sobreviveu à restauração).
4. Constraints ainda recusam dado inválido (em transação desfeita).
5. Pagamentos: histórico coerente com o estado atual, período PRO de cada pagamento confirmado, e **a próxima
   consulta ao provedor marcada em todo pagamento sem desfecho** (`PAY-06`). Um pagamento que perdesse essa linha
   nunca mais seria consultado: o cliente teria pago, ou não conseguiria contratar, e ninguém saberia.
6. Planos: todo período PRO cujo fim foi registrado tem o evento `subscription.expired`, e nenhum evento está sem a
   marca no período (`PAY-06`). Uma marca sem o evento seria um fim que a organização nunca leria, porque ninguém o
   grava de novo.

### 5. Aplicação

Rode o job de migrations contra o banco verificado e só depois suba a aplicação (`GOV-36`,
[ADR-018](../../adr/ADR-018-separate-migration-job.md)): no Compose, o serviço `migrate`; no host,
`./gradlew :backend:migrateDatabase`. Com um backup da mesma versão do código, o job deve informar
`migration job: applied 0 changeset(s)`: o histórico restaurado impede que migrations rodem de
novo; com um backup de versão anterior, ele aplica só os changesets que faltam. A aplicação recebe
apenas a credencial de runtime e recusa iniciar se algum changeset do seu changelog não estiver
aplicado. Confira readiness `200`.

**A verificação vem antes da aplicação, e nesta ordem por um motivo:** segundos depois de subir, a rotina de
reconciliação começa a consultar o provedor pelos pagamentos sem desfecho e a remarcar as consultas, e o banco deixa
de ser igual ao backup. É o que se quer numa recuperação de verdade: os pagamentos feitos depois do backup não
voltam, mas os que estavam em aberto, com a cobrança conhecida, se resolvem sozinhos. Numa cópia para estudo ou
comparação, suba a aplicação com `NEXUS_PAYMENTS_RECONCILIATION_ENABLED=false` e
`NEXUS_ENTITLEMENTS_EXPIRATION_ENABLED=false` (no Compose, no `.env`). A primeira rotina só consulta: nunca cria cobrança. A segunda grava na
auditoria o fim dos períodos PRO que acabaram entre o backup e a restauração; o plano dessas organizações já é o FREE
sem ela.

## Verificação

O passo 4 é a verificação. Depois que a aplicação subir, o [smoke test](../../../scripts/smoke-test.sh)
confere a superfície HTTP.

## Prevenção

- Backups com a frequência que a perda aceitável exigir (o ponto de recuperação é o início do
  último dump), guardados fora do servidor e do repositório, com acesso restrito: contêm dados de
  todas as organizações.
- Exercitar a restauração periodicamente: um backup que nunca foi restaurado não está provado.
- Toda capacidade nova que crie tabela entra automaticamente nas impressões digitais (catálogo e
  dados). Verificações de isolamento específicas entram na seção 3 do verificador junto com a
  capacidade, como já entraram as de `memberships` (`ORG-06`) e as de pagamentos
  (`PAY-02`, `PAY-04`, `PAY-06`).

## Validação em runtime

Exercício executado em 2026-12-21 por `scripts/operations/recovery-lab.sh`, com rede, containers,
portas e senhas aleatórias próprios, sem tocar no ambiente de desenvolvimento. Máquina do
laboratório: Linux 6.18, 4 CPUs, 16 GiB, Docker local. Origem migrada pela própria aplicação (5
changesets), 2 identidades e 2 organizações sintéticas gravadas como `nexus_app`. As execuções da
tabela antecedem o `GOV-36`: nelas a aplicação executava o Liquibase ao iniciar, e `Run: 0` é a
contagem do Liquibase no log da aplicação. Desde o `GOV-36` o laboratório roda o job de migrations
antes da aplicação, na origem e no destino, e registra quantos changesets o job aplicou.

| Etapa | Resultado observado |
|---|---|
| Backup | 1 a 2 s, 13,8 KB, checksum e índice conferidos |
| Destino provisionado | 1 a 2 s |
| Restauração | 2 s, uma transação |
| Verificação | 2 a 3 s, todos os itens aprovados |
| Aplicação no banco restaurado | Pronta em 3 a 4 s, Liquibase `Run: 0`, readiness `200`, API anônima `401` |
| Ponto de recuperação | Organização gravada na origem depois do backup: ausente no destino (origem com 3, destino com 2) |
| Recusas da restauração | 10 de 10 pela causa esperada: arquivo inexistente; checksum divergente; dump truncado (índice ilegível); dump cortado nos dados (a restauração começou, falhou e desfez tudo: 0 relações no destino); destino igual à origem; destino não confirmado; senha errada; servidor inacessível; destino não provisionado; segundo restore sobre banco não vazio |
| Controles negativos da verificação | Sem `FORCE ROW LEVEL SECURITY`: reprovado; `SELECT` em `identities` para `nexus_app`: reprovado (catálogo e sonda); dado alterado: reprovado; desfeitas as mudanças de privilégio, aprovado de novo |
| Repetição com memberships (`ORG-06`, 2026-12-21) | Origem com 8 changesets, 2 identidades, 2 organizações e 3 memberships gravadas como `nexus_app`; catálogo idêntico (81 fatos) e dados idênticos (5 tabelas); isolamento de memberships e lookup de memberships aprovados no banco restaurado; 13 recusas pela causa esperada (10 da restauração, 3 da verificação); restauração 2 s, verificação 6 s, aplicação pronta em 3 s com `Run: 0`; exercício completo em 61 s |
| Repetição com o espaço de trabalho das organizações (`ORG-03`, 2026-12-23) | Origem com 22 changesets; catálogo idêntico (161 fatos) e dados idênticos (10 tabelas); 15 verificações de isolamento `PASS`, incluindo as duas novas sobre `tenants`; recusas esperadas mantidas. A primeira execução reprovou corretamente a verificação antiga ("a runtime não altera organizações"), que foi substituída pela garantia mais estreita |
| Repetição com tarefas (`TSK-04`, 2026-12-25) | Origem com 52 changesets e 3 tarefas sintéticas (aberta, concluída, de projeto arquivado); catálogo idêntico (286 fatos) e dados idênticos (15 tabelas); 25 verificações `PASS`, três novas: cada organização vê só as próprias tarefas; alteração move a versão e nada é excluído; nenhuma tarefa aberta de projeto ativo com VIEWER responsável. Controle negativo da última à parte: rebaixamento injetado e desfeito, 600 desvios apontados |
| Repetição com a leitura da auditoria (`AUD-03`, 2026-12-25) | Origem com 54 changesets e 8 eventos de auditoria; catálogo idêntico (288 fatos) e dados idênticos (15 tabelas); 27 verificações `PASS`, duas novas: cada organização lê exatamente os próprios eventos de auditoria; a runtime não lê `correlation_id` nem altera ou apaga eventos. Controles negativos com as mesmas contagens da execução anterior |
| Repetição com a segurança da auditoria (`AUD-04`, 2026-12-25) | Origem com 55 changesets; catálogo idêntico (289 fatos, a constraint `audit_events_resource_id_identifier` incluída) e dados idênticos; 27 verificações `PASS`. Um restore sem a constraint seria reprovado pela comparação do catálogo |
| Repetição com pagamentos (`PAY-02`, 2026-12-29) | Origem com 78 changesets e 2 cobranças sintéticas de Pix (uma confirmada, com uma divergência financeira, e uma à espera do pagador); catálogo idêntico (444 fatos) e dados idênticos (20 tabelas); 34 verificações `PASS`, cinco novas: cada organização vê só os próprios pagamentos; o histórico termina no estado atual; a runtime não lê histórico nem divergências; uma confirmação não é desfeita; nenhum registro financeiro é apagado, nem pelo administrador. 15 recusas pela causa esperada (10 da restauração, 5 da verificação), uma nova: restore que perdeu parte do histórico de um pagamento. Restauração 2 s, verificação 16 s, exercício completo em 2 min 26 s |
| Repetição com a ativação do PRO (`PAY-04`, 2026-12-29) | Origem com 81 changesets; a cobrança confirmada tem o período PRO que comprou e um evento de auditoria sem identidade. Catálogo idêntico (452 fatos) e dados idênticos (20 tabelas); 36 verificações `PASS`, duas novas: todo pagamento confirmado tem o seu período, ou a divergência que explica por que não; todo período PRO pertence a um pagamento confirmado. 17 recusas pela causa esperada (10 da restauração, 7 da verificação), duas novas: restore que perdeu o período de um pagamento confirmado; restore com um PRO cujo pagamento não foi confirmado. Restauração 3 s, verificação 17 s, exercício completo em 3 min 11 s |
| Repetição com a reconciliação (`PAY-06`, 2026-12-29) | Origem com 86 changesets; as duas cobranças têm a sua linha na fila de consultas, e a que espera o pagador tem a próxima marcada. Catálogo idêntico (468 fatos) e dados idênticos (21 tabelas); 37 verificações `PASS`, uma nova: todo pagamento sem desfecho continua com a próxima consulta ao provedor marcada. 18 recusas pela causa esperada (10 da restauração, 8 da verificação), uma nova: restore que perdeu a próxima consulta de um pagamento. A aplicação do exercício sobe com a reconciliação desligada, para não mudar o banco que ainda será comparado. Restauração 2 s, verificação 16 s, exercício completo em 3 min 16 s |
| Repetição com o tratamento por um operador (`PAY-06`, 2026-12-29) | Origem com 100 changesets; o dinheiro que não conferia foi tratado por um operador de pagamentos antes do backup. Catálogo idêntico (527 fatos) e dados idênticos (22 tabelas); 39 verificações `PASS`, duas novas: todo tratamento voltou com o seu evento de auditoria; um operador ainda consegue registrar uma contestação, em transação desfeita, e a runtime não. 19 recusas pela causa esperada (10 da restauração, 9 da verificação), uma nova: restore que perdeu o evento de auditoria de um tratamento. Restauração 2 s, verificação 18 s, exercício completo em 3 min 49 s |
| Repetição com o fim do PRO na auditoria (`PAY-06`, 2026-12-30) | Origem com 103 changesets e um período PRO que acabou e foi registrado na auditoria. Catálogo idêntico (532 fatos) e dados idênticos (22 tabelas); 40 verificações `PASS`, uma nova: todo fim registrado voltou com o seu evento de auditoria. 20 recusas pela causa esperada (10 da restauração, 10 da verificação), uma nova: restore que perdeu o evento do fim de um plano, que a rotina nunca mais gravaria, porque a marca voltou. Restauração 3 s, verificação 17 s, exercício completo em cerca de 4 min 30 s |
| Repetição com o histórico de pagamentos (`PAY-10`, 2026-12-30) | Origem com 106 changesets. Catálogo idêntico (533 fatos) e dados idênticos (22 tabelas); 40 verificações `PASS`, duas alteradas, porque a role da aplicação passou a ler o que o Proprietário vê das divergências e dos tratamentos: cada organização vê só os próprios pagamentos e o que houve com o dinheiro deles; a runtime não lê as situações por que um pagamento passou, a cobrança no provedor, o operador nem o chamado. As mesmas 20 recusas pela causa esperada. Restauração 2 s, verificação 18 s, exercício completo em 4 min 24 s |
| Repetição com as notificações do provedor (`PAY-05`, 2026-12-30) | Origem com 111 changesets. Catálogo idêntico (547 fatos) e dados idênticos (23 tabelas); 40 verificações `PASS`, duas alteradas: o que o provedor anunciou é visto só pela organização do pagamento, e um pagamento com cobrança anunciada e sem resposta volta com a próxima consulta marcada. 21 recusas pela causa esperada, uma nova: o restore que esqueceu essa consulta. Restauração 3 s, verificação 19 s, exercício completo em 4 min 44 s |
| Repetição com as contradições do provedor (`PAY-06`, 2026-12-31) | Origem com 115 changesets e, no pagamento confirmado, uma contradição à espera de um operador. Catálogo idêntico (572 fatos) e dados idênticos (24 tabelas); 40 verificações `PASS`, três alteradas: a contradição é vista só pela organização do pagamento; a runtime não lê o que o provedor respondeu; nenhuma contradição é apagada, nem pelo administrador. As mesmas 21 recusas pela causa esperada. Restauração 3 s, verificação 18 s, exercício completo em 4 min 40 s |

Três defeitos encontrados pelo próprio exercício e corrigidos antes do registro:

- A primeira versão fazia `pg_dump --schema=public --schema=lookup` e perdia o `ALTER DEFAULT
  PRIVILEGES ... REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC` da role de migrations, que não pertence a
  schema. Num banco restaurado assim, toda função criada depois nasceria executável por `PUBLIC`.
  A verificação de catálogo acusou a linha ausente; o backup passou a cobrir o banco inteiro.
- O arquivo `.dump` saía com permissão `0644`, porque o `pg_dump` grava dentro do container; o
  script passou a forçar `0600`.
- Um erro de SQL na verificação do tratamento de pagamentos a interrompia no meio (2026-12-29), e quatro controles
  negativos aceitaram isso como recusa: bastava falhar. Toda recusa do exercício passou a exigir a sua causa, e uma
  verificação que quebra reprova o exercício.

**Duração observada não é RTO.** Do destino provisionado ao banco verificado, cerca de 6 s, e mais
3 a 4 s até a aplicação ficar pronta, com um banco de 14 KB. Em produção o tempo cresce com o
volume de dados, a rede e o tempo de decisão humana, que o laboratório não mede.

| Medida | Observado no laboratório | Proposta (não é SLA) |
|---|---|---|
| Duração da recuperação | ~10 s para 14 KB | RTO a definir com o volume real e um ensaio no ambiente alvo |
| Ponto dos dados restaurados | Início do dump | — |
| Perda demonstrada | A escrita feita depois do backup não voltou | — |
| RPO | Igual ao intervalo entre backups lógicos | Para perda menor que esse intervalo, arquivamento contínuo de WAL com recuperação para um instante (PITR), fora do escopo atual |

## Não validado em runtime

- Restauração com volume de dados real ou grande, nem em outro servidor fisicamente separado.
- Backup simultâneo a escrita intensa (o `pg_dump` lê um snapshot consistente; a carga não foi
  medida).
- Recuperação para um instante (PITR) e arquivamento de WAL: não existem.
- Agendamento, retenção, criptografia e cópia externa dos backups: decisões de operação que
  dependem do ambiente alvo.
- Verificações de tabelas que ainda não existem: entram no verificador com cada capacidade; até lá,
  só as impressões digitais as cobririam.

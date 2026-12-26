# ADR-018 — Migrations em um job separado, fora da aplicação

- **Status:** Aceito (decisão `GOV-36`, aprovada pelo responsável em 2026-12-26)
- **Data:** 2026-12-26
- **Capacidades afetadas:** Engineering Foundation (`FND`), Tenant Isolation (`ISO`), Security (`SEC`), Homologation (`VAL`)
- **Prioridade:** P0

## Contexto

Até aqui, a aplicação executava o Liquibase na própria inicialização, com a credencial da role de
migrations (`nexus_migrator`). Essa role é dona de todas as tabelas: pode desligar o
`FORCE ROW LEVEL SECURITY`, desabilitar os triggers que tornam a auditoria imutável e assumir as
roles donas das funções restritas. O processo de longa duração que atende requisições recebia essa
senha pelo ambiente (`NEXUS_DB_MIGRATOR_PASSWORD`) e a mantinha durante toda a vida.

O modelo de privilégios do projeto (ADR-002) promete que a aplicação não possui objetos nem ignora
RLS. Essa promessa valia para a conexão de runtime, mas não para o processo: um comprometimento da
aplicação (execução remota de código, vazamento das variáveis de ambiente) entregava a credencial
de dono do schema. A revisão independente do backend registrou o problema (`BACKEND_AUDIT.md`,
seção 9.2, P2).

## Decisão

1. **Um job de migração separado** (`DatabaseMigrationJob`) aplica o changelog com
   `nexus_migrator` e termina, com código de saída 0 quando tudo foi aplicado e 1 em qualquer falha.
   É o único processo que recebe a credencial de migrations. No Compose, é o serviço `migrate`: a
   mesma imagem da aplicação, com outro ponto de entrada. Em outra plataforma, é um init container
   ou um passo de release.
2. **A aplicação não migra e não recebe a credencial:** `spring.liquibase.enabled=false`, nenhuma
   propriedade de migrations na configuração, e o serviço `app` do Compose só tem a credencial de
   runtime.
3. **A aplicação não sobe sem o schema em dia.** No Compose, ela depende de `migrate` com
   `service_completed_successfully`: um job que falhou a mantém parada. Além disso, ela própria
   confere, antes de ficar pronta, se todos os changesets do changelog empacotado nela estão
   aplicados (`SchemaCurrencyCheck`). Como a role de runtime não lê o histórico de migrations, a
   pergunta passa pela função restrita `lookup.missing_changesets`: a aplicação envia os
   identificadores do próprio changelog e recebe só os que faltam. Schema atrasado impede a subida,
   com a contagem e os primeiros identificadores na mensagem. Schema adiantado (changeset mais novo
   aplicado) não impede, porque as migrations são forward-only e escritas para que a versão anterior
   continue funcionando durante uma troca de versão.
4. **Concorrência e reexecução:**
   - o job toma primeiro um advisory lock do PostgreSQL na própria conexão, que serializa jobs
     iniciados ao mesmo tempo, inclusive num banco vazio. Só o lock do Liquibase não basta: a
     tabela de lock ainda não existe na primeira execução, e dois jobs disputariam sua criação (o
     teste de concorrência reproduziu esse erro antes da correção);
   - cada changeset roda na própria transação, e o registro no histórico é feito na mesma
     transação;
   - um changeset que falha não deixa rastro, e a próxima execução recomeça dele;
   - uma execução sem nada pendente não aplica nada.
5. **Fluxo local:** `docker compose up` roda o job antes da aplicação. No host, `./gradlew
   :backend:migrateDatabase` roda o mesmo job antes do `bootRun`. Os testes de integração migram o
   banco compartilhado com o mesmo código do job antes de qualquer contexto Spring.

## Alternativas consideradas

| Alternativa | Vantagens | Desvantagens | Motivo do descarte |
|---|---|---|---|
| Manter o Liquibase na aplicação e registrar o risco | Nenhum trabalho; uma peça a menos | A aplicação continua com a credencial de dono do schema | O responsável aprovou a separação |
| Liquibase CLI em imagem própria | Ferramenta oficial, sem código nosso | Mais uma imagem para fixar, varrer e atualizar; changelog e driver duplicados fora do jar | Infraestrutura desnecessária: o jar já contém Liquibase, driver e changelog |
| Spring Boot em modo "só migrar" (perfil sem servidor web) | Reaproveita a autoconfiguração | Sobe o contexto inteiro (segurança, OIDC, pools) só para migrar, e exige a configuração de runtime no job | Mais acoplamento e mais superfície que uma classe com `main` |
| Checar só pela ordem do Compose | Simples | Fora do Compose (outro orquestrador, execução manual) nada impede a aplicação de subir sobre um schema antigo | A checagem na aplicação é a garantia independente da plataforma |

## Consequências

- **Positivas:**
  - a aplicação comprometida não alcança a credencial de dono do schema;
  - uma migração que falha mantém a versão nova fora do ar, em vez de colocá-la em ciclo de
    reinício;
  - migrar e iniciar viram passos separados e observáveis.
- **Negativas e trade-offs aceitos:**
  - uma peça a mais na implantação;
  - na primeira subida do Compose, o job roda por alguns segundos antes da aplicação;
  - a aplicação lê o changelog empacotado na inicialização, o que custa pouco e é medido pelo
    tempo de subida.

## Invariantes e impacto de mudança

- Nenhum processo de longa duração recebe a credencial de migrations. Provas: o
  `RuntimeWithoutMigrationCredentialIntegrationTest` confere que não há credencial nem bean do
  Liquibase no contexto e que a sessão é `nexus_app`; o contêiner `app` do Compose não tem a
  variável (conferido em runtime).
- A aplicação recusa schema atrasado. Prova: `DatabaseMigrationJobIntegrationTest`, com o caso de
  changeset faltando; em runtime, um contêiner da aplicação sobre schema atrasado terminou com a
  mensagem da checagem.
- Jobs simultâneos aplicam cada changeset uma única vez, e falha não deixa rastro. Prova:
  `DatabaseMigrationJobIntegrationTest`, com banco vazio, reexecução, falha no meio de um changeset
  e três jobs concorrentes num banco vazio.
- A função `lookup.missing_changesets` só lê `id` e `author` do histórico. Provas: verificador do
  lookup restrito, inventário de privilégios efetivos e verificador de isolamento (única leitura
  aprovada do histórico).

## Itens não verificados

- Implantação fora do Compose (Kubernetes, por exemplo): o desenho prevê init container ou passo de
  release, mas não há ambiente desses no P0.

## Referências

- [Runbook de falha de migração](../operations/runbooks/migration-failure.md)
- [ADR-002](ADR-002-shared-database-row-level-security.md), [ADR-013](ADR-013-lookup-function-ownership.md)
- `backend/src/main/java/com/guilhermedosantoss/nexus/bootstrap/migration/`

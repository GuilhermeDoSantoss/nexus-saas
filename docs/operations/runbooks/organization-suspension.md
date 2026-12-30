# Runbook: suspender e reativar uma organização

> **Summary (EN):** Only a registered platform operator suspends or reactivates an organization
> (`ORG-04`, `GOV-21`, `GOV-35`), through this runbook, connected with **their own PostgreSQL
> login**, by calling the versioned procedure `public.change_organization_status`. The procedure
> identifies the operator by that login (`session_user`), never by an argument, and runs with the
> narrow privileges of `nexus_lifecycle`. One transaction changes the state, writes the history row
> and the audit event, or changes nothing. The database administrator only registers and disables
> operators. The application has no privilege on any of it and no HTTP route for it. The SQL blocks
> below are executed verbatim by `OrganizationSuspensionIntegrationTest` and by the laboratories, so
> a change to them is tested.

Relacionados: [máquinas de estado](../../architecture/data/state-machines.md) (seção 3),
[decisão `GOV-21`](../../PROJECT_CHECKLIST.md#decisões-tomadas),
[suspensão de organizações](../../architecture/ORGANIZATION_SUSPENSION.md).

## Quando usar

- **Suspender:** violação dos termos, incidente de segurança, pedido legal ou pedido do próprio
  cliente, com uma referência de chamado registrada fora do produto.
- **Reativar:** o motivo foi resolvido, o cliente pediu, ou a suspensão foi um erro.

Estorno ou chargeback **não** suspendem a organização: suspendem a assinatura PRO (`GOV-15`,
ADR-012), assunto do módulo de pagamentos.

## O que acontece e o que não acontece

| Durante a suspensão | Depois da reativação |
|---|---|
| Toda operação de negócio, de pessoas e de integrações, responde `403 tenant.suspended`, inclusive para sessões abertas antes da suspensão | As mesmas sessões e integrações voltam a operar na requisição seguinte |
| A organização continua na lista "minhas organizações" de cada membro, com `status` `SUSPENDED` | A lista volta a mostrar `ACTIVE` |
| Nada é apagado: membros, convites, projetos, tarefas, consumo, assinatura e auditoria ficam como estavam | Cada membro tem exatamente o acesso que tinha: uma membership revogada continua revogada |
| A vigência do PRO continua correndo pelo calendário | Se o PRO venceu durante a suspensão, a organização volta no FREE |

**Requisições em andamento.** A suspensão vale para toda requisição cujo acesso é resolvido depois
do commit da suspensão. Uma requisição que já tinha passado pela resolução pode terminar; cada
instrução dela está limitada a 8 s (`R-17`), e as requisições de negócio são curtas. O procedimento
trava a linha da organização em modo `FOR NO KEY UPDATE`: serializa com a alteração das
configurações e com outra mudança de ciclo de vida (uma espera a outra, sem deadlock), mas não com
as inserções do trabalho de negócio, que só referenciam a organização.

## Quem faz o quê (`GOV-35`)

| Papel | Conexão | Pode |
|---|---|---|
| Administrador do banco | `psql` como `postgres`, só para cadastrar e desativar operadores (raro) | Criar e desativar o login de um operador |
| Operador da plataforma | `psql` com o **próprio login**, membro de `nexus_platform_operator` | Suspender, reativar, consultar estado e histórico. Nada mais: não lê nem altera tabela nenhuma diretamente |
| Aplicação (`nexus_app`) | — | Nada disso: nem `EXECUTE` nas funções, nem privilégio nas tabelas |

O operador não informa quem é: o procedimento lê o login da sessão (`session_user`), que nem
`SET ROLE` nem a função mudam. Quem age com o login de outra pessoa age como ela: logins são
individuais, nunca compartilhados.

## Pré-requisitos

- O operador cadastrado e com o próprio login (seção abaixo).
- O identificador da organização (`tenant_id`).
- Uma **referência** da mudança, de 8 a 64 caracteres (letras, dígitos, `.`, `_`, `-`), por
  exemplo `OPS-2026-0042`. Ela vai para o histórico e para o `correlation_id` do evento de
  auditoria. Nunca coloque dado pessoal, segredo ou texto livre na referência.
- Nenhuma senha, token ou segredo entra nestes blocos.

## Cadastrar um operador (administrador)

Uma vez por pessoa da equipe de operação, como administrador, numa única transação
(`psql --single-transaction -v handle=... -v login=...`). O bloco cria o login da pessoa, membro de
`nexus_platform_operator`, e o registro que o liga ao operador; se qualquer parte falhar, nada é
criado. O `handle` identifica o operador no histórico e segue `^[a-z][a-z0-9.-]*[a-z0-9]$`, de 3 a 63
caracteres; o `login` segue `^[a-z][a-z0-9_]{2,62}$`. Os dois não aceitam os mesmos sinais: `ana.souza` ou
`ana-souza` no `handle`, `ana_souza` no `login`.

<!-- runbook:register-operator -->
```sql
select set_config('nexus.operator_login', :'login', true);
do $$
begin
  execute format(
    'create role %I login nosuperuser nocreatedb nocreaterole noreplication nobypassrls'
      || ' in role nexus_platform_operator',
    current_setting('nexus.operator_login'));
end
$$;
insert into public.platform_operators (id, handle, db_login)
values (gen_random_uuid(), :'handle', :'login')
returning id, handle, db_login, status;
```

Em seguida, a senha inicial, digitada sem eco e enviada já cifrada (nunca num arquivo ou numa
variável): `\password <login>`. O operador troca a senha no primeiro acesso, com o mesmo comando.

Depois de uma recuperação de backup, os logins não voltam (são objetos do cluster, fora do dump):
cada operador ativo é cadastrado de novo com um login novo, e o antigo é desativado (seção
"Desativar um operador").

## Suspender (operador, com o próprio login)

Motivos aceitos: `TERMS_VIOLATION`, `SECURITY_INCIDENT`, `LEGAL_REQUEST`, `CUSTOMER_REQUEST`.

<!-- runbook:suspend -->
```sql
select * from public.change_organization_status(
  :'tenant_id', 'SUSPENDED', :'reason', :'reference');
```

A saída é uma linha com a organização, o novo estado, a nova versão e o instante da mudança.

## Reativar (operador, com o próprio login)

Motivos aceitos: `ISSUE_RESOLVED`, `CUSTOMER_REQUEST`, `SUSPENDED_IN_ERROR`.

<!-- runbook:reactivate -->
```sql
select * from public.change_organization_status(
  :'tenant_id', 'ACTIVE', :'reason', :'reference');
```

## Consultar o estado e o histórico (operador, com o próprio login)

<!-- runbook:status -->
```sql
select * from public.organization_lifecycle_status(:'tenant_id');
```

<!-- runbook:history -->
```sql
select * from public.organization_lifecycle_history(:'tenant_id');
```

## Desativar um operador (administrador)

Numa única transação, como administrador. O operador desativado continua no histórico, não pode
mais suspender, reativar nem consultar, nem [tratar pagamentos](payment-treatment.md), e o login dele
deixa de entrar no banco e de pertencer aos dois grupos. Uma mudança que o operador já tinha começado termina antes (a desativação espera por ela);
uma que comece depois é recusada.

<!-- runbook:disable-operator -->
```sql
select set_config('nexus.operator_login',
  coalesce((select db_login from public.platform_operators where handle = :'handle'), ''), true);
update public.platform_operators set status = 'DISABLED' where handle = :'handle';
do $$
begin
  if current_setting('nexus.operator_login') <> '' then
    execute format('alter role %I nologin', current_setting('nexus.operator_login'));
    execute format('revoke nexus_platform_operator, nexus_payment_operator from %I',
      current_setting('nexus.operator_login'));
  end if;
end
$$;
```

## Erros

Todo erro desfaz a transação inteira: nada muda.

| SQLSTATE | Mensagem | Causa | O que fazer |
|---|---|---|---|
| `NXO01` | `the session's login is not an active platform operator` | O login da sessão não é de um operador cadastrado e ativo | Conectar com o próprio login; pedir o cadastro ao administrador |
| `42501` | `permission denied for function change_organization_status` | O login não é membro de `nexus_platform_operator` (por exemplo, a aplicação ou um operador desativado) | Nada a contornar: só operadores executam |
| `NXO02` | `the organization does not exist` | `tenant_id` inexistente | Conferir o identificador |
| `NXO03` | `the organization is already SUSPENDED` (ou `ACTIVE`) | Repetição da mesma operação | Nada a fazer: o estado já é o pedido; conferir o histórico |
| `NXO04` | `the reason is not one of the reasons of this change`, `the target status is neither ACTIVE nor SUSPENDED` ou `every argument is required` | Motivo fora da lista daquela direção, alvo inválido ou argumento ausente | Usar um motivo da lista e os blocos deste runbook |
| `23514` | `... organization_status_changes_reference_valid` | Referência fora do formato | Corrigir a referência |

## Não validado em runtime

- Notificação dos membros e do cliente sobre a suspensão: fora do produto no P0.

# Runbook: suspender e reativar uma organização

> **Summary (EN):** Only a registered platform operator suspends or reactivates an organization
> (`ORG-04`, `GOV-21`), through this runbook, as the database administrator, by calling the
> versioned procedure `public.change_organization_status`. One transaction changes the state, writes
> the history row and the audit event, or changes nothing. The application has no privilege on any
> of it and no HTTP route for it. The SQL blocks below are executed verbatim by
> `OrganizationSuspensionIntegrationTest` and by the laboratories, so a change to them is tested.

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

## Pré-requisitos

- Acesso de administrador ao PostgreSQL (`psql` como `postgres`). A role da aplicação não executa
  estes blocos: não tem privilégio nas tabelas nem `EXECUTE` na função.
- O identificador da organização (`tenant_id`).
- Uma **referência** da mudança, de 8 a 64 caracteres (letras, dígitos, `.`, `_`, `-`), por
  exemplo `OPS-2026-0042`. Ela vai para o histórico e para o `correlation_id` do evento de
  auditoria. Nunca coloque dado pessoal, segredo ou texto livre na referência.
- O operador cadastrado (seção abaixo). Nenhuma senha, token ou segredo entra nestes blocos.

## Cadastrar um operador

Uma vez por pessoa da equipe de operação. O `handle` identifica o operador na saída e na auditoria
(pelo identificador devolvido).

<!-- runbook:register-operator -->
```sql
insert into public.platform_operators (id, handle)
values (gen_random_uuid(), :'handle')
returning id, handle, status;
```

Guarde o `id` devolvido: é o `operator_id` dos blocos seguintes.

## Suspender

Motivos aceitos: `TERMS_VIOLATION`, `SECURITY_INCIDENT`, `LEGAL_REQUEST`, `CUSTOMER_REQUEST`.

<!-- runbook:suspend -->
```sql
select * from public.change_organization_status(
  :'operator_id', :'tenant_id', 'SUSPENDED', :'reason', :'reference');
```

A saída é uma linha com a organização, o novo estado, a nova versão e o instante da mudança.

## Reativar

Motivos aceitos: `ISSUE_RESOLVED`, `CUSTOMER_REQUEST`, `SUSPENDED_IN_ERROR`.

<!-- runbook:reactivate -->
```sql
select * from public.change_organization_status(
  :'operator_id', :'tenant_id', 'ACTIVE', :'reason', :'reference');
```

## Consultar o estado e o histórico

<!-- runbook:status -->
```sql
select status, suspension_reason, suspended_at, version
from public.tenants where id = :'tenant_id';
```

<!-- runbook:history -->
```sql
select c.changed_at, c.from_status, c.to_status, c.reason, o.handle, c.reference
from public.organization_status_changes c
join public.platform_operators o on o.id = c.operator_id
where c.tenant_id = :'tenant_id'
order by c.changed_at, c.id;
```

## Desativar um operador

O operador desativado continua no histórico e não pode mais suspender nem reativar.

<!-- runbook:disable-operator -->
```sql
update public.platform_operators set status = 'DISABLED' where handle = :'handle';
```

## Erros

Todo erro desfaz a transação inteira: nada muda.

| SQLSTATE | Mensagem | Causa | O que fazer |
|---|---|---|---|
| `NXO01` | `the operator is not an active platform operator` | Operador inexistente ou desativado | Conferir o `operator_id` |
| `NXO02` | `the organization does not exist` | `tenant_id` inexistente | Conferir o identificador |
| `NXO03` | `the organization is already SUSPENDED` (ou `ACTIVE`) | Repetição da mesma operação | Nada a fazer: o estado já é o pedido; conferir o histórico |
| `NXO04` | `the reason is not one of the reasons of this change`, `the target status is neither ACTIVE nor SUSPENDED` ou `every argument is required` | Motivo fora da lista daquela direção, alvo inválido ou argumento ausente | Usar um motivo da lista e os blocos deste runbook |
| `23514` | `... organization_status_changes_reference_valid` | Referência fora do formato | Corrigir a referência |

## Não validado em runtime

- Notificação dos membros e do cliente sobre a suspensão: fora do produto no P0.

# Runbook: tratar um pagamento (dinheiro que não confere, pagamento que o provedor nega, devolução, contestação, cobrança perdida)

> **Summary (EN):** What a person does about a payment that the platform cannot settle by itself
> (`PAY-06`, `GOV-39`): money that did not fit its payment, a confirmed payment that the provider
> now denies, a refund, a chargeback, and a card whose answer was lost. Only a registered platform
> operator of the payments group acts, connected with **their own PostgreSQL login**, by calling
> versioned functions that write the record, the change and the audit event in one transaction.
> **None of them moves money, confirms a payment or starts a plan**: the money goes back at the
> provider, by hand, and this procedure records that it was done.
> The SQL blocks below are executed verbatim by `PaymentTreatmentIntegrationTest`, so a change to
> them is tested.

Relacionados: [pagamentos](../../architecture/PAYMENTS.md) (seção 4.6),
[pagamento sem desfecho](payment-without-outcome.md) (o diagnóstico que leva até aqui),
[ADR-012](../../adr/ADR-012-subscription-expiration-and-reversals.md) (o que acontece com o plano),
[suspensão de organização](organization-suspension.md) (o mesmo modelo de operador).

## Quando usar

| Sinal | O que fazer |
|---|---|
| Alerta `NexusPaymentDivergenceUntreated` | [Ver o que está esperando](#1-ver-o-que-está-esperando) e tratar cada divergência |
| Alerta `NexusPaymentContradicted` | [Pagamento confirmado que o provedor passou a negar](#pagamento-confirmado-que-o-provedor-passou-a-negar) |
| Alerta `NexusPaymentWithoutOutcome`, com um cartão sem referência de cobrança | [Cartão cuja resposta se perdeu](#cartão-cuja-resposta-se-perdeu) |
| O provedor avisou de uma contestação, ou a equipe devolveu um pagamento confirmado | [Devolução ou contestação](#devolução-ou-contestação-de-um-pagamento-confirmado) |
| O extrato do provedor mostra dinheiro de um pagamento que aqui está recusado, vencido ou cancelado | [Dinheiro que só aparece no provedor](#dinheiro-que-só-aparece-no-provedor) |

Não use para um pagamento em aberto **com** referência de cobrança: a aplicação sabe o que perguntar, e o caso é do
[pagamento sem desfecho](payment-without-outcome.md).

## O que o procedimento faz e o que não faz

| Ato | O que registra | O que muda |
|---|---|---|
| Tratar uma divergência | O que foi feito do dinheiro | A divergência sai da lista. Se o pagamento só estava em aberto por causa dela, ele é encerrado e a organização volta a poder contratar |
| Registrar devolução ou contestação | Que o dinheiro de um pagamento confirmado saiu | O pagamento continua confirmado, porque foi. O período do PRO que ele comprou, se ainda corre, é interrompido na hora: a organização volta ao limite do FREE, sem perder projetos nem dados |
| Registrar que o pagamento contradito continua pago | Que o painel do provedor mostra o dinheiro lá | O pagamento sai da lista. Nada muda nele nem no PRO, que nunca deixaram de valer |
| Informar qual é a cobrança | O identificador da cobrança no provedor, como o operador o encontrou | Nada, por si só: a aplicação pergunta ao provedor sobre ela em segundos, e só a resposta dele vale |
| Encerrar um cartão que não foi cobrado | Que o provedor não mostra cobrança paga | O pagamento é encerrado e a organização volta a poder contratar |

- **O dinheiro não se move por aqui.** Devolver é feito no painel do provedor, antes, e só depois registrado. O
  projeto está em homologação: nenhuma movimentação de dinheiro real está autorizada.
- **Ninguém confirma um pagamento nem ativa o PRO por aqui.** O banco recusa, seja qual for o comando.
- **Nenhum ato se desfaz**, e um registro não se altera. O que foi registrado por engano se explica no chamado.
- **O Proprietário vê o resultado** no histórico de pagamentos: a divergência com o que foi feito dela, a devolução e a
  contestação, com a hora do registro. Não vê quem registrou nem o número do chamado. Confira antes de registrar: um
  engano fica à vista do cliente.
- **Uma nova contratação continua possível** depois de uma devolução ou contestação.

## Quem faz o quê

| Papel | Conexão | Pode |
|---|---|---|
| Administrador do banco | `psql` como `postgres`, só para cadastrar, autorizar e desativar operadores (raro) | Criar o login de um operador e incluí-lo no grupo dos pagamentos |
| Operador de pagamentos | `psql` com o **próprio login**, membro de `nexus_payment_operator` | Os atos e as consultas deste runbook. Não lê nem altera tabela nenhuma diretamente |
| Operador do ciclo de vida | `psql` com o próprio login, membro de `nexus_platform_operator` | Nada daqui. Suspender uma organização e tratar o dinheiro dela são autorizações separadas; a mesma pessoa pode ter as duas |
| Aplicação (`nexus_app`) | — | Nada disso: nem `EXECUTE` nas funções, nem escrita na tabela dos tratamentos. Lê dela só o que o histórico mostra ao Proprietário |

O operador não informa quem é: as funções leem o login da sessão (`session_user`). Logins são individuais, nunca
compartilhados.

## Pré-requisitos

- O operador cadastrado no grupo dos pagamentos (seção [Cadastrar](#cadastrar-um-operador-de-pagamentos-administrador)).
- Acesso da pessoa ao painel do provedor.
- Uma **referência** da mudança, de 8 a 64 caracteres (letras, dígitos, `.`, `_`, `-`), por exemplo
  `PAG-2026-0042`: o número do chamado onde está a explicação. Ela vai para o registro e para o `correlation_id` da
  auditoria. **Nunca coloque nome, documento, número de cartão ou texto livre na referência.**

## 1. Ver o que está esperando

De todas as organizações, o que espera há mais tempo primeiro, até 100 linhas:

<!-- runbook:waiting -->
```sql
select * from public.payments_to_treat();
```

| `reason` | O que é | Onde continuar |
|---|---|---|
| `LATE_PAYMENT` | Dinheiro de um pagamento que já tinha terminado aqui | [Tratar uma divergência](#tratar-uma-divergência) |
| `AMOUNT_MISMATCH` | O valor ou a moeda não são os da cobrança | [Tratar uma divergência](#tratar-uma-divergência) |
| `ANOTHER_CHARGE` | Uma segunda cobrança da mesma contratação | [Tratar uma divergência](#tratar-uma-divergência): devolver a segunda, e não a do pagamento |
| `DUPLICATE_PAYMENT` | Pagamento válido de quem já tinha o PRO em vigor | [Tratar uma divergência](#tratar-uma-divergência). Não registre como devolução: o plano em vigor é de outro pagamento. Tratada a divergência, o provedor pode passar a mostrar a cobrança cancelada, e isso não chama mais ninguém |
| `CONTRADICTED` | O provedor passou a mostrar recusado ou cancelado um pagamento que está confirmado aqui | [Pagamento confirmado que o provedor passou a negar](#pagamento-confirmado-que-o-provedor-passou-a-negar) |
| `WITHOUT_OUTCOME` | Em aberto 15 minutos além do prazo | Se o mesmo pagamento também aparece com uma divergência, trate a divergência. Senão, ver o pagamento abaixo: `provider_reference` vazio em cartão é [resposta perdida](#cartão-cuja-resposta-se-perdeu); preenchido é o [outro runbook](payment-without-outcome.md) |

Um pagamento, com o que é preciso para achá-lo no painel do provedor:

<!-- runbook:payment -->
```sql
select * from public.payment_to_treat(:'organization_id', :'payment_id');
```

Tudo o que se sabe dele, do mais antigo ao mais novo: situações, divergências, contradições e o que cada operador
registrou:

<!-- runbook:history -->
```sql
select * from public.payment_treatment_history(:'organization_id', :'payment_id');
```

## Tratar uma divergência

1. Ache a cobrança no painel do provedor pela `provider_reference` da divergência (está no histórico acima).
2. Devolva o dinheiro no painel, ou confirme ali que não há o que devolver.
3. Registre, com um dos dois resultados: `MONEY_RETURNED` ou `NOTHING_TO_RETURN`.

<!-- runbook:treat-divergence -->
```sql
select * from public.treat_payment_divergence(
  :'organization_id', :'divergence_id', :'outcome', :'reference');
```

A saída diz o pagamento, a situação em que ele ficou e o instante. Se ele estava em aberto só por causa desse dinheiro
(`AMOUNT_MISMATCH`), foi encerrado agora e aparece como `CANCELED`: avise a organização de que ela já pode contratar de
novo. Um `LATE_PAYMENT` já estava encerrado antes, e nada muda para ela.

## Pagamento confirmado que o provedor passou a negar

A aplicação perguntou ao provedor sobre uma cobrança que está confirmada aqui, e ele respondeu que ela foi recusada
(`DECLINED`) ou cancelada (`CANCELED`). Pode ser o dinheiro saindo, ou uma resposta antiga. A aplicação não tem como
distinguir, e por isso não decide: **o pagamento continua confirmado e o PRO continua valendo até você registrar o que
apurou.**

1. Veja o que o provedor respondeu, no histórico do pagamento: `CONTRADICTION_DETECTED`, com a resposta em `detail`.
2. Ache a cobrança no painel do provedor pela `provider_reference` do bloco `payment`.
3. Registre o que o painel mostra:

| No painel, a cobrança está | O que registrar | O que acontece com o PRO |
|---|---|---|
| Paga | O bloco abaixo | Nada |
| Devolvida, pela equipe ou pelo provedor | [Devolução](#devolução-ou-contestação-de-um-pagamento-confirmado), `REFUND` | É interrompido na hora |
| Tomada de volta pelo banco do pagador | [Contestação](#devolução-ou-contestação-de-um-pagamento-confirmado), `CHARGEBACK` | É interrompido na hora |
| Recusada ou cancelada, sem sinal de que o dinheiro entrou | Nada ainda: abra um chamado no provedor | Continua valendo até haver resposta |

**Se o histórico mostra uma divergência `DUPLICATE_PAYMENT`,** o pagamento não comprou período nenhum, e o que registrar é
outro: [trate a divergência](#tratar-uma-divergência). Ela encerra também a contradição.

<!-- runbook:dismiss-contradiction -->
```sql
select * from public.dismiss_payment_contradiction(
  :'organization_id', :'payment_id', :'reference');
```

- **Só registre como pago o que o painel mostra pago.** O registro apaga o alerta, e ninguém mais será chamado por essa
  resposta.
- Se o provedor voltar a negar o pagamento depois do registro, é uma contradição nova: ela volta à lista, e o alerta
  volta a disparar. Depois de uma devolução ou contestação registrada, não: o motivo já é conhecido.
- O Proprietário não vê nada disso no histórico de pagamentos. Ele vê a devolução ou a contestação, se houver uma.

## Devolução ou contestação de um pagamento confirmado

Só depois de a devolução estar feita no painel do provedor (`REFUND`), ou de o provedor mostrar que o banco do pagador
tomou o dinheiro de volta (`CHARGEBACK`). Cada uma se registra uma vez por pagamento; um pagamento pode ter as duas.

<!-- runbook:record-reversal -->
```sql
select * from public.record_payment_reversal(
  :'organization_id', :'payment_id', :'kind', :'reference');
```

`period_suspended` igual a `t` quer dizer que o PRO foi interrompido agora. As pessoas da organização veem na
auditoria que o plano foi interrompido, sem o motivo nem nada do pagamento, e só o Proprietário vê a devolução ou a
contestação, no histórico de pagamentos. A plataforma não envia mensagem: **avise o Proprietário**. Se ela tem mais
projetos ativos que o limite do FREE, todos continuam acessíveis, e só a criação de novos fica recusada.

## Cartão cuja resposta se perdeu

O cartão pode ter sido cobrado, e a aplicação não sabe por qual cobrança perguntar. Se o provedor a
tivesse anunciado e respondido sobre ela, o caso já estaria resolvido sozinho. Procure no painel do provedor pelo
`payment_id`, que vai na cobrança como nosso identificador, e pela hora de criação.

**A cobrança está lá, paga, recusada ou ainda em análise.** Informe qual é:

<!-- runbook:locate-charge -->
```sql
select * from public.locate_payment_charge(
  :'organization_id', :'payment_id', :'charge', :'reference');
```

Em até 10 segundos a aplicação pergunta ao provedor. Consulte o pagamento de novo (bloco `payment`):

| O que se vê | O que aconteceu |
|---|---|
| `status` `CONFIRMED`, `provider_reference` preenchida | O dinheiro era deste pagamento, e o PRO começou |
| `status` `DECLINED` ou `CANCELED`, `provider_reference` preenchida, nenhuma divergência | A cobrança é deste pagamento e não foi paga. A organização já pode contratar de novo |
| `provider_reference` preenchida e uma divergência nova na lista | O dinheiro era deste pagamento, que já tinha terminado. [Tratar](#tratar-uma-divergência) |
| `status` `PROCESSING`, `provider_reference` preenchida | A cobrança é deste pagamento e está em análise. Daqui em diante a aplicação pergunta sozinha até o fim |
| `located_charge` preenchida e `provider_reference` vazia | O provedor não respondeu, ou a cobrança é de outro pagamento. O log da aplicação diz qual dos dois. Um identificador digitado errado se corrige informando o certo |

**A cobrança não está lá.** Só então encerre o pagamento. Só vale para cartão, sem referência e criado há pelo menos 15
minutos:

<!-- runbook:close-uncharged -->
```sql
select * from public.close_uncharged_payment(
  :'organization_id', :'payment_id', :'reference');
```

> **Nunca encerre porque demorou.** Encerrar libera a organização para contratar de novo: se o cartão foi cobrado, ela
> paga duas vezes. Se isso acontecer, nada se perde: informe a cobrança com o bloco anterior, e o dinheiro aparece como
> divergência a devolver.

Informou uma cobrança? Espere a resposta do provedor antes de encerrar: se ela estiver paga, o cliente fica sem o PRO e
com um dinheiro a devolver.

Um **Pix** sem referência não passa por aqui: ninguém recebeu o código, e ele expira sozinho. Se o provedor anunciou uma
cobrança dele e não responde sobre ela, isso leva até um dia.

## Dinheiro que só aparece no provedor

A aplicação para de perguntar 24 horas depois da validade de um Pix, e não pergunta por um cartão recusado, a não ser
que o provedor avise de algo. Se o extrato do provedor mostra dinheiro depois disso, informe a cobrança que o pagamento **já tem** (`provider_reference`, no bloco
`payment`) com o mesmo bloco da [cobrança localizada](#cartão-cuja-resposta-se-perdeu). A aplicação pergunta de novo em
até 10 segundos. Se o provedor mostrar o dinheiro, ele vira uma divergência a tratar; o pagamento não é confirmado, e o
PRO não começa.

## Cadastrar um operador de pagamentos (administrador)

Uma vez por pessoa, como administrador, numa única transação (`psql --single-transaction -v handle=... -v login=...`).
O `handle` identifica a pessoa no histórico e segue `^[a-z][a-z0-9.-]*[a-z0-9]$`, de 3 a 63 caracteres; o `login`
segue `^[a-z][a-z0-9_]{2,62}$`. Os dois não aceitam os mesmos sinais: `ana.souza` ou `ana-souza` no `handle`,
`ana_souza` no `login`.

<!-- runbook:register-operator -->
```sql
select set_config('nexus.operator_login', :'login', true);
do $$
begin
  execute format(
    'create role %I login nosuperuser nocreatedb nocreaterole noreplication nobypassrls'
      || ' in role nexus_payment_operator',
    current_setting('nexus.operator_login'));
end
$$;
insert into public.platform_operators (id, handle, db_login)
values (gen_random_uuid(), :'handle', :'login')
returning id, handle, db_login, status;
```

Em seguida, a senha inicial, digitada sem eco e enviada já cifrada: `\password <login>`.

Quem **já é operador** (do ciclo de vida das organizações) não ganha outro login. O administrador o inclui no grupo:

<!-- runbook:authorize-operator -->
```sql
select set_config('nexus.operator_login',
  (select db_login from public.platform_operators where handle = :'handle' and status = 'ACTIVE'),
  true);
do $$
begin
  execute format('grant nexus_payment_operator to %I', current_setting('nexus.operator_login'));
end
$$;
select handle, db_login, status from public.platform_operators where handle = :'handle';
```

Com um `handle` desconhecido ou desativado, o bloco falha (`zero-length delimited identifier`) e nada muda.

**Desativar** é um ato só, para os dois grupos: o bloco está em
[suspensão de organização](organization-suspension.md#desativar-um-operador-administrador).

## Erros

Todo erro desfaz a transação inteira: nada muda.

| SQLSTATE | Mensagem | Causa | O que fazer |
|---|---|---|---|
| `NXO01` | `the session's login is not an active platform operator` | O login da sessão não é de um operador cadastrado e ativo | Conectar com o próprio login; pedir o cadastro ao administrador |
| `42501` | `permission denied for function ...` | O login não está no grupo dos pagamentos | Pedir a autorização ao administrador. Não há contorno |
| `NXO02` | `the organization has no such payment` (ou `divergence`) | Os dois identificadores não são do mesmo registro | Copiar os dois da mesma linha da lista |
| `NXO03` | `the divergence was already treated`, `the payment already has a REFUND` (ou `CHARGEBACK`) | Repetição | Nada a fazer: conferir o histórico |
| `NXO03` | `the payment is ..., and only the money of a confirmed one can be reversed` | Devolução de um pagamento que não foi confirmado | Se há dinheiro dele, tratar a divergência. Se não há divergência, é [dinheiro que só aparece no provedor](#dinheiro-que-só-aparece-no-provedor) |
| `NXO03` | `no contradiction of the payment waits for a person` | Já foi registrado, ou o provedor não negou este pagamento | Conferir o histórico |
| `NXO03` | `the payment has another charge` | A cobrança informada não é a do pagamento | Copiar a `provider_reference` do bloco `payment` |
| `NXO03` | `the charge of the payment is known, and the provider says how it ends` | Só se encerra um cartão sem referência de cobrança | [Pagamento sem desfecho](payment-without-outcome.md) |
| `NXO03` | `a Pix ends by itself at its deadline`, `the payment is recent, and its answer may still arrive`, `the payment is ...` | O pagamento não pode ser encerrado por uma pessoa | Esperar, ou conferir a situação atual |
| `NXO04` | `every argument is required`, `the outcome is neither ...`, `the kind is neither ...`, `this is not the reference of a charge` | Argumento ausente ou fora da lista | Usar os blocos deste runbook |
| `23514` | `... payment_treatments_reference_valid` | Referência fora do formato | Corrigir a referência |
| `23514` | `... platform_operators_handle_valid` (ou `platform_operators_db_login_valid`) | No cadastro, `handle` ou `login` fora do formato | Corrigir e repetir: nem o login foi criado |

## Verificação

- A linha sai da lista (`waiting`), e o histórico do pagamento mostra o ato com o seu `handle` e a referência.
- `NexusPaymentDivergenceUntreated` apaga quando a última divergência é tratada, e `NexusPaymentContradicted`, quando
  alguém registra o que apurou sobre o último pagamento contradito.
- Depois de uma devolução ou contestação, a página **Plano** da organização mostra o FREE.

## Validação em runtime

**2026-12-29**, Compose com o profile `observability` e o provedor simulado, por
`scripts/observability-alerts-demo.sh treatment`. Os blocos foram lidos deste documento e executados com o login do
próprio operador, por TCP e com senha. Só no laboratório, os dois pagamentos foram envelhecidos 16 minutos no banco.

| Situação provocada | O que se observou |
|---|---|
| Dois cartões cuja resposta de criação se perdeu | `waiting` mostra os dois, `WITHOUT_OUTCOME`. O operador não lê nenhuma tabela |
| Cobrança do primeiro informada, com `subscriptions` trancada por outra sessão | A resposta do provedor não pôde ser aplicada; `NexusPaymentChecksFailing` disparou em 21 s. Solta a trava, a consulta seguinte confirmou o pagamento e ativou o PRO, sem ninguém tocar nele |
| Segundo encerrado como não cobrado, e a cobrança dele apareceu depois | O dinheiro virou divergência, nenhum plano começou, e `NexusPaymentDivergenceUntreated` disparou em 24 s |
| Divergência tratada | O alerta apagou em 16 s e a lista ficou vazia |
| Devolução do primeiro registrada | A organização voltou ao limite do FREE na consulta seguinte; o histórico traz o operador em cada ato |

Cada bloco também é executado, literalmente, por `PaymentTreatmentIntegrationTest` a cada build, inclusive as recusas da
tabela de erros.

**Defeito achado pela validação:** este texto não dizia o formato do `handle`, que não aceita o `_` do `login`, e o
cadastro era recusado. O formato e o erro foram acrescentados aqui e no runbook de
[suspensão de organização](organization-suspension.md).

**2026-12-31**, o pagamento que o provedor passa a negar, do mesmo modo, por
`scripts/observability-alerts-demo.sh provider`. O provedor simulado passou a responder que a cobrança de um pagamento
confirmado está cancelada, e a mudança foi anunciada como uma notificação a anunciaria.

| Situação provocada | O que se observou |
|---|---|
| O provedor nega um pagamento confirmado | `NexusPaymentContradicted` disparou em 30 s. O pagamento continuou `CONFIRMED`, a organização continuou no PRO, e o operador o viu em `waiting` como `CONTRADICTED` |
| Registrado que continua pago | O alerta apagou em 15 s, e o PRO não mudou |
| O provedor nega o mesmo pagamento de novo | O alerta voltou em 16 s: a resposta já apurada não esconde a nova |
| Contestação registrada (`CHARGEBACK`) | O alerta apagou em 15 s, e só então a organização voltou ao limite do FREE. O histórico conta as duas negativas e o que foi feito de cada uma |

## Não validado em runtime

- **O painel do provedor.** Achar a cobrança pelo nosso identificador, devolver e ver uma contestação dependem da conta
  de homologação do PagBank (`EXT-03`).
- **Uma negativa que o provedor não anuncia.** Um pagamento confirmado só volta a ser perguntado quando chega uma
  notificação sobre ele, e isso depende do endereço público (`EXT-04`).
- **Se uma assinatura interrompida pode voltar, e se uma contestação deve impedir nova contratação.** São decisões de
  produto ainda abertas ([ADR-012](../../adr/ADR-012-subscription-expiration-and-reversals.md)). Hoje a resposta é não, para as duas.

--liquibase formatted sql

--changeset nexus:payments-notifications-table
--comment: As cobranças que o provedor anunciou e sobre as quais ainda não foi consultado (PAY-05), isoladas por organização com Row-Level Security.

-- O que é uma linha: uma cobrança de um pagamento sobre a qual o provedor enviou uma notificação. É
-- um motivo para perguntar, e nunca evidência: o que aconteceu com a cobrança é só o que o provedor
-- responde quando é consultado com as nossas credenciais (ADR-007, seção 6). Por isso nada do que a
-- notificação diz sobre o dinheiro fica aqui, nem nada sobre quem pagou.
--
-- Por que uma linha por cobrança, e não uma por mensagem. A mensagem oficial não traz identificador
-- próprio, então não há por onde reconhecer uma repetição. E não é preciso: uma repetição, ou uma
-- mensagem fora de ordem, encontra a mesma linha e provoca a mesma pergunta. A tabela cresce com as
-- cobranças, e não com quantas vezes o provedor insiste.
--
-- Por que não uma coluna de payment_checks, onde fica a cobrança que uma pessoa localizou. Duas
-- cobranças de um pagamento podem ser anunciadas com segundos de diferença, e é exatamente esse
-- caso que não pode se perder: a segunda esconderia a primeira, e o dinheiro de alguém com ela.
--
-- answered_at nulo quer dizer que o provedor ainda não respondeu sobre a cobrança desde a última
-- vez que anunciou alguma coisa.
--
-- A chave estrangeira bloqueia as escritas em payments enquanto é criada. Ela espera cinco segundos
-- no máximo: passado isso, a migration falha sem ter mudado nada e pode ser executada de novo.
set local lock_timeout = '5s';

create table public.payment_notifications (
  tenant_id          uuid        not null,
  payment_id         uuid        not null,
  provider_reference text        not null,
  -- A última vez em que foi anunciada.
  received_at        timestamptz not null default clock_timestamp(),
  answered_at        timestamptz,
  constraint payment_notifications_pkey
    primary key (tenant_id, payment_id, provider_reference),
  constraint payment_notifications_payment_fkey
    foreign key (tenant_id, payment_id) references public.payments (tenant_id, id),
  -- O mesmo formato de payments.provider_reference: o valor entra no caminho de uma requisição.
  constraint payment_notifications_provider_reference_valid
    check (provider_reference ~ '^[A-Za-z0-9_-]{1,64}$')
);

alter table public.payment_notifications enable row level security;
alter table public.payment_notifications force row level security;

create policy payment_notifications_tenant_isolation on public.payment_notifications
  for all to nexus_app
  using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

-- Nada é apagado: uma cobrança anunciada e nunca respondida é o que explica, a quem investiga, por
-- que o pagamento ainda está sendo consultado.
grant select on public.payment_notifications to nexus_app;
grant insert (tenant_id, payment_id, provider_reference) on public.payment_notifications to nexus_app;
grant update (received_at, answered_at) on public.payment_notifications to nexus_app;

--changeset nexus:payments-identifier-index
--comment: Um pagamento é achado só pelo próprio identificador, sem conhecer a organização (PAY-05).

-- A chave de payments começa pela organização, que é justamente o que uma notificação não sabe
-- dizer. O índice é único porque a resposta precisa ser um só pagamento, seja qual for a
-- organização: o identificador é aleatório, então nenhuma linha legítima é recusada.
--
-- Criar o índice segura as escritas da tabela até terminar. A espera por esse lock é limitada:
-- passado o limite, a migration falha sem ter mudado nada e pode ser executada de novo.
set local lock_timeout = '5s';

create unique index payments_identifier_once on public.payments (id);

--changeset nexus:payments-notification-lookup-reads
--comment: O que as duas funções abaixo leem além do que a role de lookup já lê (ADR-013). Declarado em ApprovedLookupAccess.APPLICATION.

-- Qual cobrança, em qual provedor. É aquilo com que as funções comparam, e nunca o que respondem.
set local lock_timeout = '5s';

grant select (provider, provider_reference) on public.payments to nexus_lookup;

--changeset nexus:payments-lookup-payment-of-charge splitStatements:true
--comment: lookup.payment_of_charge: qual pagamento tem exatamente esta cobrança neste provedor (PAY-05, ADR-013).

-- Contrato: a organização e o identificador do único pagamento que tem a cobrança, ou nenhuma
-- linha. Nada mais sobre ele: nem estado, nem valor, nem pessoa.
--
-- Por que existe: uma notificação cita uma cobrança, e não se pode confiar nela para dizer a
-- organização. A organização vem desta associação, que a plataforma gravou ao criar a cobrança, e é
-- conhecida antes de existir uma transação da organização em que trabalhar.
create function lookup.payment_of_charge(p_provider text, p_charge text)
  returns table (tenant_id uuid, payment_id uuid)
  language sql
  stable
  strict
  security definer
  set search_path = pg_catalog, pg_temp
as $$
  select p.tenant_id, p.id
    from public.payments p
   where p.provider = p_provider and p.provider_reference = p_charge
$$;

revoke all on function lookup.payment_of_charge(text, text) from public;
grant execute on function lookup.payment_of_charge(text, text) to nexus_app;
grant create on schema lookup to nexus_lookup;
alter function lookup.payment_of_charge(text, text) owner to nexus_lookup;
revoke create on schema lookup from nexus_lookup;

--changeset nexus:payments-lookup-payment-by-identifier splitStatements:true
--comment: lookup.payment_by_identifier: a organização de um pagamento deste provedor, pelo nosso identificador (PAY-05, ADR-013).

-- Contrato: o mesmo da anterior, para um pagamento que ainda não conhece a sua cobrança, porque a
-- resposta à criação se perdeu ou não chegou. O provedor devolve o nosso identificador na
-- notificação, e este é o único caminho automático até um pagamento assim (ADR-007, seção 3).
--
-- O provedor faz parte da pergunta: a notificação de um provedor nunca alcança um pagamento feito
-- em outro, como um do provedor simulado.
create function lookup.payment_by_identifier(p_provider text, p_payment uuid)
  returns table (tenant_id uuid, payment_id uuid)
  language sql
  stable
  strict
  security definer
  set search_path = pg_catalog, pg_temp
as $$
  select p.tenant_id, p.id
    from public.payments p
   where p.id = p_payment and p.provider = p_provider
$$;

revoke all on function lookup.payment_by_identifier(text, uuid) from public;
grant execute on function lookup.payment_by_identifier(text, uuid) to nexus_app;
grant create on schema lookup to nexus_lookup;
alter function lookup.payment_by_identifier(text, uuid) owner to nexus_lookup;
revoke create on schema lookup from nexus_lookup;

--liquibase formatted sql

--changeset nexus:payments-contradictions-table
--comment: O provedor passou a negar um pagamento que está confirmado aqui: o registro que chama uma pessoa, isolado por organização com Row-Level Security.

-- O que é uma linha: uma resposta do provedor, à nossa pergunta, que contradiz um pagamento
-- confirmado. A cobrança que ele mostrou paga passou a aparecer recusada ou cancelada. Pode ser o
-- dinheiro saindo (uma devolução, uma contestação no banco de quem pagou), ou a resposta a uma
-- pergunta antiga. A aplicação não tem como distinguir, e por isso não decide: o pagamento continua
-- CONFIRMED, o período do PRO continua valendo, e uma pessoa olha o painel do provedor.
--
-- Por que uma tabela, e não só o log. Uma linha de log não diz se alguém já cuidou do assunto. O
-- alerta precisa durar enquanto ninguém cuidou e terminar quando alguém cuidou, inclusive depois de
-- a aplicação reiniciar.
--
-- Por que não uma linha de payment_divergences. Uma divergência é dinheiro que o provedor recebeu e
-- que não serve ao pagamento, com valor e moeda. Aqui é o contrário: o dinheiro que serviu pode não
-- estar mais lá, e não há valor nenhum a registrar.
--
-- O que não está aqui: a mensagem do provedor, o valor, a cobrança e qualquer dado de quem pagou.
--
-- Uma contradição deixa de esperar por alguém quando uma pessoa registra que o dinheiro saiu
-- (REFUND ou CHARGEBACK, que já existiam) ou que ele continua lá (STILL_PAID, abaixo). O dinheiro
-- de um pagamento em duplicidade é registrado de outro jeito, na divergência dele: tratada, com
-- qualquer dos dois resultados, ela diz que uma pessoa conferiu e que não há mais dinheiro lá.
--
-- Enquanto uma espera, a mesma resposta não é novidade, e nada é registrado. Depois de registrado
-- que o dinheiro saiu, também não. Depois de STILL_PAID, é: ela volta a chamar alguém.
--
-- A chave estrangeira bloqueia as escritas em payments enquanto é criada. Ela espera cinco segundos
-- no máximo: passado isso, a migration falha sem ter mudado nada e pode ser executada de novo.
set local lock_timeout = '5s';

create table public.payment_contradictions (
  tenant_id   uuid        not null,
  id          uuid        not null,
  payment_id  uuid        not null,
  -- O que o provedor passou a mostrar.
  answer      text        not null,
  detected_at timestamptz not null default clock_timestamp(),
  constraint payment_contradictions_pkey primary key (tenant_id, id),
  constraint payment_contradictions_payment_fkey
    foreign key (tenant_id, payment_id) references public.payments (tenant_id, id),
  -- O que permite a um tratamento nomear a contradição junto com o pagamento dela, e nunca a de
  -- outro.
  constraint payment_contradictions_of_a_payment unique (tenant_id, payment_id, id),
  constraint payment_contradictions_id_is_uuid_v4
    check (substr(id::text, 15, 1) = '4' and substr(id::text, 20, 1) in ('8', '9', 'a', 'b')),
  constraint payment_contradictions_answer_valid
    check (answer in ('DECLINED', 'CANCELED'))
);

alter table public.payment_contradictions enable row level security;
alter table public.payment_contradictions force row level security;

create policy payment_contradictions_tenant_isolation on public.payment_contradictions
  for all to nexus_app
  using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

-- A aplicação registra e sabe se já há uma esperando. O que o provedor disse e quando ela não lê:
-- nada no produto mostra isso à organização, porque ainda não é um fato sobre o dinheiro dela.
grant select (tenant_id, id, payment_id) on public.payment_contradictions to nexus_app;
grant insert (tenant_id, id, payment_id, answer) on public.payment_contradictions to nexus_app;

-- Só acrescenta, para todos e pela mesma regra dos outros registros financeiros.
create trigger payment_contradictions_reject_update_delete
  before update or delete on public.payment_contradictions
  for each row execute function public.payments_protect_records();

create trigger payment_contradictions_reject_truncate
  before truncate on public.payment_contradictions
  for each statement execute function public.payments_protect_records();

-- Quem cuida dos pagamentos lê as da organização em que está; a role das consultas restritas lê
-- quais existem, de qualquer organização, e não o que o provedor disse (ADR-013).
grant select (tenant_id, id, payment_id, answer, detected_at)
  on public.payment_contradictions to nexus_payment_operations;
create policy payment_contradictions_operations_read on public.payment_contradictions
  for select to nexus_payment_operations
  using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

grant select (tenant_id, id, payment_id, detected_at) on public.payment_contradictions
  to nexus_lookup;
create policy payment_contradictions_lookup_read on public.payment_contradictions
  for select to nexus_lookup
  using (true);

--changeset nexus:payments-treatments-still-paid
--comment: Uma pessoa pode registrar que o pagamento contradito continua pago no provedor (STILL_PAID).

-- STILL_PAID é o sexto tipo de tratamento, e o único que não diz que algo saiu errado: a pessoa
-- conferiu o painel do provedor e o dinheiro está lá. Ele nomeia a contradição que encerra, para
-- que uma nova resposta do mesmo tipo volte a chamar alguém.
--
-- REFUND e CHARGEBACK não nomeiam contradição nenhuma. Eles são do pagamento, existem com ou sem
-- ela, e encerram a que estiver esperando: se o dinheiro saiu, está explicado por que o provedor
-- deixou de mostrar o pagamento. O tratamento de um DUPLICATE_PAYMENT encerra pelo mesmo motivo.
set local lock_timeout = '5s';

alter table public.payment_treatments
  add column contradiction_id uuid,
  add constraint payment_treatments_contradiction_fkey
    foreign key (tenant_id, payment_id, contradiction_id)
    references public.payment_contradictions (tenant_id, payment_id, id),
  drop constraint payment_treatments_kind_valid,
  add constraint payment_treatments_kind_valid
    check (kind in ('DIVERGENCE', 'REFUND', 'CHARGEBACK', 'CHARGE_LOCATED', 'NOT_CHARGED',
                    'STILL_PAID')),
  add constraint payment_treatments_contradiction_consistent
    check ((kind = 'STILL_PAID') = (contradiction_id is not null));

create unique index payment_treatments_one_per_contradiction
  on public.payment_treatments (tenant_id, contradiction_id)
  where contradiction_id is not null;

-- A aplicação já lia o tipo de cada tratamento, para o histórico de pagamentos do Proprietário
-- (PAY-10). Agora lê também qual contradição ele encerra, para reconhecer a que alguém já explicou.
-- Quem tratou e sob qual pedido continua fora do alcance dela.
grant select (contradiction_id) on public.payment_treatments to nexus_app;

grant select (contradiction_id), insert (contradiction_id)
  on public.payment_treatments to nexus_payment_operations;

grant select (payment_id, kind, contradiction_id) on public.payment_treatments to nexus_lookup;

--changeset nexus:payments-lookup-contradictions splitStatements:true
--comment: lookup.payments_to_treat passa a listar os pagamentos contraditos, e lookup.untreated_contradictions diz quantos são (ADR-013, OBS-02).

-- A condição de "esperando por alguém" é a mesma nos quatro lugares que perguntam por ela: nas duas
-- funções daqui, em dismiss_payment_contradiction e no registro feito pela aplicação. Mudar uma
-- exige mudar as quatro. São três "not exists", e não um só com "or", para que cada um use o índice
-- que responde por ele: alguém disse que o dinheiro continua lá; o dinheiro saiu; ou o pagamento é
-- uma duplicidade que alguém já tratou. A divergência de uma segunda cobrança (ANOTHER_CHARGE) não
-- conta: o dinheiro dela não é o que pagou o plano.
--
-- payments_to_treat pertence a nexus_lookup, e só o dono substitui uma função. A role de migração é
-- membro dela sem herdar nada, então assume a role por um comando e volta. O CREATE no schema existe
-- só durante a troca (ADR-013, alternativa A2).
grant create on schema lookup to nexus_lookup;
set local role nexus_lookup;

create or replace function lookup.payments_to_treat(p_limit integer)
  returns table (tenant_id uuid, payment_id uuid, divergence_id uuid, reason text,
                 since timestamptz)
  language sql
  stable
  strict
  security definer
  set search_path = pg_catalog, pg_temp
as $$
  select w.tenant_id, w.payment_id, w.divergence_id, w.reason, w.since
    from (
      select d.tenant_id, d.payment_id, d.id as divergence_id, d.reason, d.detected_at as since
        from public.payment_divergences d
       where not exists (select 1
                           from public.payment_treatments t
                          where t.tenant_id = d.tenant_id and t.divergence_id = d.id)
      union all
      select c.tenant_id, c.payment_id, null, 'CONTRADICTED', c.detected_at
        from public.payment_contradictions c
       where not exists (select 1
                           from public.payment_treatments t
                          where t.tenant_id = c.tenant_id and t.contradiction_id = c.id)
         and not exists (select 1
                           from public.payment_treatments t
                          where t.tenant_id = c.tenant_id and t.payment_id = c.payment_id
                            and t.kind in ('REFUND', 'CHARGEBACK'))
         and not exists (select 1
                           from public.payment_divergences d
                           join public.payment_treatments t
                             on t.tenant_id = d.tenant_id and t.divergence_id = d.id
                          where d.tenant_id = c.tenant_id and d.payment_id = c.payment_id
                            and d.reason = 'DUPLICATE_PAYMENT')
      union all
      select p.tenant_id, p.id, null, 'WITHOUT_OUTCOME', p.created_at
        from public.payments p
       where p.status in ('CREATED', 'AWAITING_PAYMENT', 'PROCESSING')
         and coalesce(p.expires_at, p.created_at) < statement_timestamp() - interval '15 minutes'
    ) w
   order by w.since, w.payment_id
   limit least(p_limit, 100)
$$;

reset role;

-- Contrato: um número da plataforma inteira, para o alerta que chama uma pessoa. Cada um é um
-- pagamento confirmado aqui cujo dinheiro talvez não esteja mais no provedor; o PRO que ele comprou
-- continua valendo, se ainda não terminou. Conta as contradições, e não as vezes em que o provedor
-- respondeu: diminui quando, e só quando, alguém registra o que apurou.
-- STRICT não muda nada sem argumentos; a regra do catálogo o pede em toda função de consulta.
create function lookup.untreated_contradictions()
  returns bigint
  language sql
  stable
  strict
  security definer
  set search_path = pg_catalog, pg_temp
as $$
  select count(*)
    from public.payment_contradictions c
   where not exists (select 1
                       from public.payment_treatments t
                      where t.tenant_id = c.tenant_id and t.contradiction_id = c.id)
     and not exists (select 1
                       from public.payment_treatments t
                      where t.tenant_id = c.tenant_id and t.payment_id = c.payment_id
                        and t.kind in ('REFUND', 'CHARGEBACK'))
     and not exists (select 1
                       from public.payment_divergences d
                       join public.payment_treatments t
                         on t.tenant_id = d.tenant_id and t.divergence_id = d.id
                      where d.tenant_id = c.tenant_id and d.payment_id = c.payment_id
                        and d.reason = 'DUPLICATE_PAYMENT')
$$;

revoke all on function lookup.untreated_contradictions() from public;
grant execute on function lookup.untreated_contradictions() to nexus_app;
alter function lookup.untreated_contradictions() owner to nexus_lookup;

-- Contrato: quantos pagamentos ainda não têm desfecho agora, vencidos ou não, na plataforma
-- inteira. É um indicador, e não um alerta: um Pix recém-criado está aberto, e isso é o esperado.
-- Os que passaram da hora são os de lookup.overdue_payments.
create function lookup.open_payments()
  returns bigint
  language sql
  stable
  strict
  security definer
  set search_path = pg_catalog, pg_temp
as $$
  select count(*)
    from public.payments p
   where p.status in ('CREATED', 'AWAITING_PAYMENT', 'PROCESSING')
$$;

revoke all on function lookup.open_payments() from public;
grant execute on function lookup.open_payments() to nexus_app;
alter function lookup.open_payments() owner to nexus_lookup;

revoke create on schema lookup from nexus_lookup;

--changeset nexus:payments-operations-contradictions splitStatements:false
--comment: dismiss_payment_contradiction: a pessoa registra que o pagamento continua pago no provedor; a contradição aparece no histórico do pagamento (GOV-39).

-- Registra que o pagamento contradito continua pago. Vale para o caso em que o painel do provedor
-- mostra a cobrança paga: a resposta que recebemos era antiga, ou o provedor a corrigiu.
--
-- Nada muda no pagamento nem no plano: eles nunca deixaram de valer. O que termina é a espera por
-- uma pessoa. Quando o painel mostra que o dinheiro saiu, o ato é outro, record_payment_reversal,
-- que encerra a contradição e suspende o período; e, num pagamento em duplicidade, que não comprou
-- período nenhum, treat_payment_divergence.
--
-- Recebe o pagamento, e não a contradição, porque só há uma esperando por vez: a aplicação não
-- registra outra enquanto ninguém cuidou da primeira. O pagamento é bloqueado contra a confirmação,
-- que registra as contradições sob o mesmo lock.
--
-- As recusas têm o significado das outras funções do operador: NXO01 quem age não é um operador
-- ativo; NXO02 a organização não tem o pagamento; NXO03 nada nele espera por isto; NXO04 falta um
-- argumento.
create function public.dismiss_payment_contradiction(
    p_tenant uuid, p_payment uuid, p_reference text)
  returns table (payment_id uuid, payment_status text, period_suspended boolean,
                 treated_at timestamptz)
  language plpgsql
  security definer
  set search_path = pg_catalog, pg_temp
as $$
declare
  v_operator      uuid := public.acting_payment_operator();
  v_status        text;
  v_contradiction uuid;
  v_at            timestamptz;
begin
  if p_tenant is null or p_payment is null or p_reference is null then
    raise exception 'every argument is required' using errcode = 'NXO04';
  end if;

  perform pg_catalog.set_config('app.tenant_id', p_tenant::text, true);

  select p.status into v_status
    from public.payments p
   where p.tenant_id = p_tenant and p.id = p_payment
     for no key update;
  if not found then
    raise exception 'the organization has no such payment' using errcode = 'NXO02';
  end if;

  select c.id into v_contradiction
    from public.payment_contradictions c
   where c.tenant_id = p_tenant and c.payment_id = p_payment
     and not exists (select 1
                       from public.payment_treatments t
                      where t.tenant_id = p_tenant and t.contradiction_id = c.id)
     and not exists (select 1
                       from public.payment_treatments t
                      where t.tenant_id = p_tenant and t.payment_id = p_payment
                        and t.kind in ('REFUND', 'CHARGEBACK'))
     and not exists (select 1
                       from public.payment_divergences d
                       join public.payment_treatments t
                         on t.tenant_id = d.tenant_id and t.divergence_id = d.id
                      where d.tenant_id = p_tenant and d.payment_id = p_payment
                        and d.reason = 'DUPLICATE_PAYMENT')
   order by c.detected_at
   limit 1;
  if not found then
    raise exception 'no contradiction of the payment waits for a person' using errcode = 'NXO03';
  end if;

  v_at := pg_catalog.clock_timestamp();

  insert into public.payment_treatments
      (tenant_id, id, payment_id, kind, contradiction_id, operator_id, reference, treated_at)
    values (p_tenant, pg_catalog.gen_random_uuid(), p_payment, 'STILL_PAID', v_contradiction,
            v_operator, p_reference, v_at);
  perform public.record_payment_operation(p_tenant, v_operator, 'payment.contradiction_dismissed',
                                          'payment', p_payment, v_at, p_reference);

  return query select p_payment, v_status, false, v_at;
end;
$$;

revoke all on function public.dismiss_payment_contradiction(uuid, uuid, text) from public;
grant execute on function public.dismiss_payment_contradiction(uuid, uuid, text)
  to nexus_payment_operator;

-- A role que é dona das funções do operador precisa de CREATE no schema só durante a troca, como na
-- criação delas (ADR-013, alternativa A2).
grant create on schema public to nexus_payment_operations;
alter function public.dismiss_payment_contradiction(uuid, uuid, text)
  owner to nexus_payment_operations;

set local role nexus_payment_operations;

-- Tudo o que está registrado sobre um pagamento, do mais antigo ao mais novo: os estados dele, o
-- dinheiro que não serviu, o que o provedor passou a negar e o que cada operador fez.
create or replace function public.payment_treatment_history(p_tenant uuid, p_payment uuid)
  returns table (happened_at timestamptz, event text, detail text, provider_reference text,
                 amount_cents bigint, currency text, divergence_id uuid, operator_handle text,
                 reference text)
  language plpgsql
  security definer
  set search_path = pg_catalog, pg_temp
as $$
begin
  perform public.acting_payment_operator();
  perform pg_catalog.set_config('app.tenant_id', p_tenant::text, true);
  return query
    select h.changed_at, 'STATUS'::text, h.to_status, null::text, null::bigint, null::text,
           null::uuid, null::text, null::text
      from public.payment_status_changes h
     where h.tenant_id = p_tenant and h.payment_id = p_payment
    union all
    select d.detected_at, 'DIVERGENCE_DETECTED', d.reason, d.provider_reference, d.amount_cents,
           d.currency, d.id, null, null
      from public.payment_divergences d
     where d.tenant_id = p_tenant and d.payment_id = p_payment
    union all
    select c.detected_at, 'CONTRADICTION_DETECTED', c.answer, null, null, null, null, null, null
      from public.payment_contradictions c
     where c.tenant_id = p_tenant and c.payment_id = p_payment
    union all
    select t.treated_at, t.kind, t.outcome, t.provider_reference, null, null, t.divergence_id,
           o.handle, t.reference
      from public.payment_treatments t
      join public.platform_operators o on o.id = t.operator_id
     where t.tenant_id = p_tenant and t.payment_id = p_payment
     order by 1, 2;
end;
$$;

reset role;
revoke create on schema public from nexus_payment_operations;

-- Cria <fn_schema>.memberships_of_principal. Quem chama define :fn_schema. O corpo é idêntico em
-- todas as alternativas: busca exata por (issuer, subject), quatro colunas de saída, referências
-- com o schema no nome e search_path fixado com pg_temp por último.
create function :fn_schema.memberships_of_principal(p_issuer text, p_subject text)
  returns table (tenant_id uuid, role text, membership_status text, tenant_status text)
  language sql
  stable
  strict
  security definer
  set search_path = pg_catalog, pg_temp
as $$
  select m.tenant_id, m.role, m.status, t.status
    from public.identities i
    join public.memberships m on m.identity_id = i.id
    join public.tenants t on t.id = m.tenant_id
   where i.issuer = p_issuer
     and i.subject = p_subject
$$;

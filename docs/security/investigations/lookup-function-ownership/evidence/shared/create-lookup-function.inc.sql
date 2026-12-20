-- Creates <fn_schema>.memberships_of_principal. The caller sets :fn_schema. The body is identical in
-- every alternative: exact-match lookup by (issuer, subject), four output columns, schema-qualified
-- references, search_path pinned with pg_temp last.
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

-- Catalog fingerprint of the Nexus application database (VAL-03).
--
-- One line per security-relevant catalog fact, in a stable order, so that the fingerprint of a
-- restored database can be compared line by line with the one taken from its source when the
-- backup was made. Any difference in ownership, privileges, Row-Level Security, policies, lookup
-- functions (SECURITY DEFINER, pinned search_path, owner, EXECUTE grants), triggers and whether
-- they are enabled (the append-only audit trail depends on one), columns, constraints or indexes
-- shows up as a changed line; an identical fingerprint is what "the security model
-- survived the restore" means operationally.
--
-- Privileges are compared as they take effect: a NULL ACL means the object's default privileges
-- (acldefault), so an explicit ACL that grants exactly the defaults compares equal to it, as it
-- behaves.
--
-- Scope: the application roles (nexus_*), the three application schemas (public, lookup and
-- identity_profile, which holds the SECURITY DEFINER function that records display names) and
-- everything in them. Must run as a role that can read every catalog row (the cluster
-- administrator in the recovery procedure). Read only.
with app_schemas as (
  select oid, nspname from pg_namespace where nspname in ('public', 'lookup', 'identity_profile')
),
lines as (
  -- Roles: attributes that decide whether a role can bypass isolation.
  select 'role|' || rolname || '|super=' || rolsuper || '|login=' || rolcanlogin
         || '|bypassrls=' || rolbypassrls || '|createrole=' || rolcreaterole
         || '|createdb=' || rolcreatedb || '|inherit=' || rolinherit as line
    from pg_roles where rolname like 'nexus\_%'
  union all
  -- Role memberships with their options (ADR-013: SET without INHERIT, never ADMIN): every
  -- membership that involves an application role, so a grant of one to any other login is seen.
  -- One exception: the individual logins of platform operators (GOV-35, PAY-06), members of
  -- nexus_platform_operator or nexus_payment_operator, belong to the cluster, not to the dump;
  -- after a restore they are registered again (organization suspension and payment treatment
  -- runbooks), so only they are left out.
  select 'membership|' || pg_get_userbyid(m.roleid) || '>' || pg_get_userbyid(m.member)
         || '|admin=' || m.admin_option || '|inherit=' || m.inherit_option
         || '|set=' || m.set_option
    from pg_auth_members m
   where (pg_get_userbyid(m.roleid) like 'nexus\_%' or pg_get_userbyid(m.member) like 'nexus\_%')
     and not (pg_get_userbyid(m.roleid) in ('nexus_platform_operator', 'nexus_payment_operator')
              and pg_get_userbyid(m.member) not like 'nexus\_%')
  union all
  select 'schema|' || n.nspname || '|owner=' || pg_get_userbyid(n.nspowner)
         || '|acl=' || coalesce((select string_agg(a::text, ',' order by a::text)
                                   from unnest(coalesce(n.nspacl, acldefault('n', n.nspowner))) a), '')
    from pg_namespace n join app_schemas s on s.oid = n.oid
  union all
  select 'relation|' || s.nspname || '.' || c.relname || '|kind=' || c.relkind::text
         || '|owner=' || pg_get_userbyid(c.relowner)
         || '|rls=' || c.relrowsecurity || '|force=' || c.relforcerowsecurity
         || '|acl=' || coalesce((select string_agg(a::text, ',' order by a::text)
                                   from unnest(coalesce(c.relacl, acldefault(
                                     case when c.relkind = 'S' then 's'::"char" else 'r'::"char" end,
                                     c.relowner))) a), '')
         || '|options=' || coalesce(array_to_string(c.reloptions, ','), '')
    from pg_class c join app_schemas s on s.oid = c.relnamespace
   where c.relkind in ('r', 'p', 'v', 'm', 'f', 'S')
  union all
  select 'column|' || s.nspname || '.' || c.relname || '.' || a.attname
         || '|type=' || format_type(a.atttypid, a.atttypmod) || '|notnull=' || a.attnotnull
         || '|default=' || coalesce(pg_get_expr(d.adbin, d.adrelid), '')
         || '|acl=' || coalesce((select string_agg(x::text, ',' order by x::text)
                                   from unnest(a.attacl) x), '')
    from pg_attribute a
    join pg_class c on c.oid = a.attrelid
    join app_schemas s on s.oid = c.relnamespace
    left join pg_attrdef d on d.adrelid = a.attrelid and d.adnum = a.attnum
   where c.relkind in ('r', 'p') and a.attnum > 0 and not a.attisdropped
  union all
  -- PostgreSQL stores a constraint as a parsed tree and prints it back with its own grouping:
  -- "a BETWEEN 1 AND 3" written by a changeset reads back as ((a >= 1) AND (a <= 3)), and after a
  -- restore the same tree may print with one pair of parentheses less. Parentheses are removed
  -- before comparing; operators, columns, literals and their order still have to match.
  select 'constraint|' || s.nspname || '.' || c.relname || '.' || k.conname
         || '|' || regexp_replace(pg_get_constraintdef(k.oid), '[()]', '', 'g')
    from pg_constraint k
    join pg_class c on c.oid = k.conrelid
    join app_schemas s on s.oid = c.relnamespace
  union all
  select 'index|' || i.schemaname || '.' || i.indexname || '|' || i.indexdef
    from pg_indexes i where i.schemaname in ('public', 'lookup', 'identity_profile')
  union all
  select 'policy|' || p.schemaname || '.' || p.tablename || '.' || p.policyname
         || '|cmd=' || p.cmd || '|permissive=' || p.permissive
         || '|roles=' || array_to_string(p.roles, ',')
         || '|using=' || coalesce(p.qual, '') || '|check=' || coalesce(p.with_check, '')
    from pg_policies p where p.schemaname in ('public', 'lookup', 'identity_profile')
  union all
  -- Lookup functions: the body is hashed, the security attributes are spelled out.
  select 'function|' || s.nspname || '.' || p.oid::regprocedure::text
         || '|owner=' || pg_get_userbyid(p.proowner) || '|definer=' || p.prosecdef
         || '|volatility=' || p.provolatile::text || '|strict=' || p.proisstrict
         || '|config=' || coalesce(array_to_string(p.proconfig, ','), '')
         || '|acl=' || coalesce((select string_agg(a::text, ',' order by a::text)
                                   from unnest(coalesce(p.proacl, acldefault('f', p.proowner))) a), '')
         || '|body_md5=' || md5(p.prosrc)
    from pg_proc p join app_schemas s on s.oid = p.pronamespace
  union all
  -- tgenabled 'O' is enabled; 'D' (disabled) would silently lift the append-only protection.
  select 'trigger|' || s.nspname || '.' || c.relname || '|' || t.tgname
         || '|enabled=' || t.tgenabled::text || '|' || pg_get_triggerdef(t.oid)
    from pg_trigger t
    join pg_class c on c.oid = t.tgrelid
    join app_schemas s on s.oid = c.relnamespace
   where not t.tgisinternal
  union all
  select 'default_acl|' || pg_get_userbyid(d.defaclrole) || '|'
         || coalesce((select nspname from pg_namespace where oid = d.defaclnamespace), '*')
         || '|' || d.defaclobjtype::text || '|' || array_to_string(d.defaclacl, ',')
    from pg_default_acl d
)
select line from lines order by line;

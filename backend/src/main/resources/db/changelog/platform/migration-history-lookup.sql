--liquibase formatted sql

--changeset nexus:platform-missing-changesets-lookup splitStatements:true
--comment: lookup.missing_changesets: which of the changesets the application was built with are not applied. Lets the application refuse to start on a schema that is behind, without reading the migration history (GOV-36).

-- The application no longer runs migrations: a separate job does, before it starts. If that job
-- failed or did not run, the application must not serve on a schema older than its code. The
-- runtime role cannot read the migration history (it belongs to the migration role and receives no
-- grant), so the check goes through this function: the application passes the identifiers of every
-- entry of its own changelog ("<id>::<author>") and receives back those that are not recorded.
-- Nothing the application does not already know is returned: no file name, checksum, date or
-- entry outside its list. Empty answer: the schema is current. STRICT: a null list answers nothing.
-- (No comment line here may start with the word that opens a Liquibase entry: the parser reads it.)
grant select (id, author) on public.databasechangelog to nexus_lookup;

create function lookup.missing_changesets(p_expected text[])
  returns setof text
  language sql
  stable
  strict
  security definer
  set search_path = pg_catalog, pg_temp
as $$
  select e.key
    from unnest(p_expected) as e(key)
   where not exists (select 1
                       from public.databasechangelog c
                      where c.id || '::' || c.author = e.key)
$$;

revoke all on function lookup.missing_changesets(text[]) from public;
grant execute on function lookup.missing_changesets(text[]) to nexus_app;
grant create on schema lookup to nexus_lookup;
alter function lookup.missing_changesets(text[]) owner to nexus_lookup;
revoke create on schema lookup from nexus_lookup;

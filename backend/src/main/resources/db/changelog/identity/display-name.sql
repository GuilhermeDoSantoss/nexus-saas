--liquibase formatted sql

--changeset nexus:identity-display-name-preconditions
--preconditions onFail:HALT onError:HALT
--precondition-sql-check expectedResult:2 select (select count(*) from pg_roles where rolname = 'nexus_profile_writer') + (select count(*) from pg_namespace where nspname = 'identity_profile')
--comment: The display name writer role and its schema are provisioned by infrastructure (infra/postgres/init), never by a migration. An existing database needs the step of the migration failure runbook.
select 1;

--changeset nexus:identity-display-name-column
--comment: Display name of an identity (GOV-27, ADR-015): optional, from the provider's name claim at sign-in. Never a key, never unique, never an authentication or authorization input.

-- Absent for identities registered before this change and whenever the provider sends no usable
-- name. The rules mirror the DisplayName value object character by character, so the application
-- and the database accept the same values: NFC, 1 to 150 code points, no control or text direction
-- characters, single ASCII spaces, nothing at the ends. Equal names are allowed: two people may
-- share a name, and nothing ever looks an identity up by it.
alter table public.identities
  add column display_name text,
  add constraint identities_display_name_valid
    check (
      display_name is null
      or (
        char_length(display_name) between 1 and 150
        and display_name is nfc normalized
        and display_name !~ '[\x01-\x1f\x7f-\x9f\u202a-\u202e\u2066-\u2069]'
        and display_name !~ '[\u0085\u00a0\u1680\u2000-\u200a\u2028\u2029\u202f\u205f\u3000]'
        and display_name !~ '^ | $|  '
      )
    );

--changeset nexus:identity-display-name-writer-privileges
--comment: The writer role may find an identity by issuer and subject, read its display name and change only that. Nothing else, for no other role.

-- The runtime role still cannot read or update identities: its only way to change a display name
-- is the function below, which changes nothing else. An UPDATE reads every column its WHERE
-- compares, so the writer role reads issuer and subject (to find the row) and display_name (to skip
-- a write that would change nothing), and updates display_name only. Row-Level Security is forced
-- on the table, so it also needs a policy per command.
-- The function runs with the writer's privileges, so the writer needs to reach the table's schema.
grant usage on schema public to nexus_profile_writer;
grant select (issuer, subject, display_name) on public.identities to nexus_profile_writer;
grant update (display_name) on public.identities to nexus_profile_writer;
create policy identities_profile_writer_read on public.identities
  for select to nexus_profile_writer
  using (true);
create policy identities_profile_writer_update on public.identities
  for update to nexus_profile_writer
  using (true)
  with check (true);

--changeset nexus:identity-display-name-writer-function splitStatements:true
--comment: identity_profile.record_display_name: records the display name of the identity of one issuer and subject. Owned by nexus_profile_writer, executable by nexus_app only.

-- Trust boundary. The database cannot know who is calling: the application guarantees that issuer
-- and subject come from an ID token it has just validated at sign-in (IdentityRegisteringOidcUser-
-- Service). What PostgreSQL guarantees, whatever the caller passes: only display_name of the row
-- with exactly that issuer and subject changes; the value obeys the column constraint; nothing is
-- returned, so the function cannot be used to learn whether an issuer and subject exist; the
-- identifier, issuer, subject and creation time can never change. A caller abusing the runtime
-- role could at worst overwrite a display name, which is not used for any decision.
-- Not STRICT on purpose: a null name records that the provider sent no usable name. A null issuer
-- or subject matches no row. The write happens only when the value differs, so repeated logins do
-- not rewrite the row.
create function identity_profile.record_display_name(
    p_issuer text, p_subject text, p_display_name text)
  returns void
  language sql
  volatile
  security definer
  set search_path = pg_catalog, pg_temp
as $$
  update public.identities
     set display_name = p_display_name
   where issuer = p_issuer
     and subject = p_subject
     and display_name is distinct from p_display_name
$$;

revoke all on function identity_profile.record_display_name(text, text, text) from public;
grant execute on function identity_profile.record_display_name(text, text, text) to nexus_app;
grant usage on schema identity_profile to nexus_app;
-- The new owner needs CREATE on the schema only for the transfer (ADR-013, alternative A2).
grant create on schema identity_profile to nexus_profile_writer;
alter function identity_profile.record_display_name(text, text, text) owner to nexus_profile_writer;
revoke create on schema identity_profile from nexus_profile_writer;

--changeset nexus:identity-display-names-lookup splitStatements:true
--comment: lookup.display_names: display names of the given identities that are active members of the organization of the current transaction. Never anyone else's.

-- Read side of GOV-27. The runtime role cannot read identities, so the names of the people of a
-- page of members come from this function, in the transaction of the organization being listed.
-- The organization is the transaction's own (app.tenant_id, set by the runner after the tenant
-- resolver authorized the caller); without a context it answers nothing. Asking for an identity
-- that is not an active member of that organization, or that belongs to another one, returns no
-- row for it. One call per page: no query per person.
grant select (display_name) on public.identities to nexus_lookup;

create function lookup.display_names(p_identities uuid[])
  returns table (identity_id uuid, display_name text)
  language sql
  stable
  strict
  security definer
  set search_path = pg_catalog, pg_temp
as $$
  select i.id, i.display_name
    from public.memberships m
    join public.identities i on i.id = m.identity_id
   where m.tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid
     and m.status = 'ACTIVE'
     and m.identity_id = any (p_identities)
$$;

revoke all on function lookup.display_names(uuid[]) from public;
grant execute on function lookup.display_names(uuid[]) to nexus_app;
grant create on schema lookup to nexus_lookup;
alter function lookup.display_names(uuid[]) owner to nexus_lookup;
revoke create on schema lookup from nexus_lookup;

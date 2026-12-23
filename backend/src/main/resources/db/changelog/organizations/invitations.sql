--liquibase formatted sql

--changeset nexus:organizations-invitations-table
--comment: Invitations of an organization (ACC-03): tenant-scoped, one pending per address, only the SHA-256 of the token stored. An invitation never grants access by itself; only acceptance (ACC-04) creates a membership.

-- Columns:
--   email       the intended recipient, already normalized by the application (trimmed, lower case);
--               compared with the verified e-mail of the person who accepts (ACC-04, GOV-30).
--   token_hash  SHA-256 of the 256-bit token, never the token: the token is shown once to the
--               inviter and cannot be recovered from this column. The runtime role cannot read it.
--   created_at  the instant of the application clock at creation (the clock is injectable, so the
--               same rule runs in tests); the listing is ordered by it.
--   expires_at  created_at plus seven days (GOV-28, pinned by invitations_validity_is_seven_days).
--               An invitation is expired from that instant on, whether or not its row says so yet.
--   invited_by  the member who invited, a membership of the same organization at that moment.
--   accepted_by the identity that accepted; only ACC-04 sets it.
create table public.invitations (
  tenant_id   uuid        not null,
  id          uuid        not null,
  email       text        not null,
  role        text        not null,
  token_hash  bytea       not null,
  status      text        not null default 'PENDING',
  expires_at  timestamptz not null,
  invited_by  uuid        not null,
  accepted_by uuid,
  created_at  timestamptz not null default now(),
  constraint invitations_pkey primary key (tenant_id, id),
  constraint invitations_tenant_fkey foreign key (tenant_id) references public.tenants (id),
  constraint invitations_invited_by_fkey
    foreign key (tenant_id, invited_by) references public.memberships (tenant_id, identity_id),
  constraint invitations_accepted_by_fkey foreign key (accepted_by) references public.identities (id),
  constraint invitations_token_hash_key unique (token_hash),
  constraint invitations_id_is_uuid_v4
    check (substr(id::text, 15, 1) = '4' and substr(id::text, 20, 1) in ('8', '9', 'a', 'b')),
  -- Mirrors InvitationEmail: lower case, no whitespace or control characters, one @ with a dotted
  -- domain, at most 254 characters (RFC 5321 path limit). No provider-specific rewriting.
  constraint invitations_email_valid
    check (
      char_length(email) between 6 and 254
      and email = lower(email)
      and email ~ '^[^@[:space:][:cntrl:]]{1,64}@[^@[:space:][:cntrl:]]+\.[^@[:space:][:cntrl:]]+$'
    ),
  constraint invitations_role_valid
    check (role in ('OWNER', 'ADMIN', 'MANAGER', 'MEMBER', 'VIEWER')),
  constraint invitations_token_hash_is_sha256 check (octet_length(token_hash) = 32),
  -- GOV-28: the validity is exactly seven days from creation, whoever writes the row. Written in
  -- hours on purpose: adding '7 days' to a timestamptz adds calendar days in the session time zone,
  -- which is not 168 hours across a daylight saving change.
  constraint invitations_validity_is_seven_days
    check (expires_at = created_at + interval '168 hours'),
  constraint invitations_status_valid
    check (status in ('PENDING', 'ACCEPTED', 'REVOKED', 'EXPIRED')),
  -- Only an accepted invitation names who accepted it.
  constraint invitations_acceptance_consistent
    check ((status = 'ACCEPTED') = (accepted_by is not null))
);

-- One pending invitation per address and organization. Pending is a stored state, not a clock
-- comparison: an invitation past its expiry still counts here until an operation on that address
-- marks it EXPIRED, which the creation of a new invitation does in the same transaction. The index
-- is what makes two concurrent invitations to the same address end in exactly one.
create unique index invitations_one_pending_per_email
  on public.invitations (tenant_id, email) where status = 'PENDING';

-- Listing of an organization's invitations, newest first, by keyset.
create index invitations_listing on public.invitations (tenant_id, created_at, id);

alter table public.invitations enable row level security;
alter table public.invitations force row level security;

create policy invitations_tenant_isolation on public.invitations
  for all to nexus_app
  using      (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

-- Every column but the token hash is readable; the hash is reachable only by the restricted
-- acceptance lookup of ACC-04. Insert gets no status (the default PENDING applies) and no
-- accepted_by; update gets the status only. Known limit: the runtime chooses created_at, so a
-- compromised runtime could store an invitation that starts in the future and so lasts longer; it
-- could equally create a fresh invitation at any time, and acceptance (ACC-04) still requires the
-- verified e-mail of the recipient.
grant select (tenant_id, id, email, role, status, expires_at, invited_by, accepted_by, created_at)
  on public.invitations to nexus_app;
grant insert (tenant_id, id, email, role, token_hash, created_at, expires_at, invited_by)
  on public.invitations to nexus_app;
grant update (status) on public.invitations to nexus_app;

--changeset nexus:organizations-invitations-transition-function splitStatements:false
--comment: Only a pending invitation changes, and only to a terminal state. Terminal states never change.

-- PENDING to ACCEPTED, REVOKED or EXPIRED; nothing else, from anyone the trigger sees. The domain
-- enforces the same rule; this keeps a bug or a manual statement from reopening an invitation.
create function public.invitations_guard_transition()
  returns trigger
  language plpgsql
  set search_path = pg_catalog, pg_temp
as $$
begin
  if old.status <> 'PENDING' or new.status not in ('ACCEPTED', 'REVOKED', 'EXPIRED') then
    raise exception 'invitation % cannot go from % to %', old.id, old.status, new.status
      using errcode = 'check_violation';
  end if;
  return new;
end
$$;

--changeset nexus:organizations-invitations-transition-trigger
--comment: Fires the transition guard on every update of an invitation.

revoke all on function public.invitations_guard_transition() from public;

create trigger invitations_guard_transition
  before update on public.invitations
  for each row execute function public.invitations_guard_transition();

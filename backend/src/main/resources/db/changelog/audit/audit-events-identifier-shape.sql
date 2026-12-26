--liquibase formatted sql

--changeset nexus:audit-events-resource-id-identifier
--comment: Audit security (AUD-04): a resource identifier is a generated UUID or a pair of them, nothing else. The database enforces what the action catalog demands, for any path that bypasses it.

-- Why: the trail is immutable, so whatever personal data reaches it can never be removed. The
-- older constraint audit_events_resource_id_format only bounded the characters
-- ([A-Za-z0-9._:-], up to 128), which still admits short tokens, some names and a card number.
-- Every action of the catalog (AuditAction) identifies its resource by a lower-case canonical UUID
-- or, for a project assignment, by <project>:<identity>; this constraint accepts exactly those two
-- shapes. An e-mail address, a token, a name or digits of a card are refused here even if a future
-- code path writes without the catalog. The application's own check comes first and says why;
-- this one is the last barrier.
--
-- Every stored row already has this shape: every capability has always passed a UUID or a pair
-- of them. PostgreSQL checks the existing rows when the constraint is added (it is not NOT VALID),
-- so a row of another shape would stop the migration instead of being kept unchecked.
alter table public.audit_events
  add constraint audit_events_resource_id_identifier
    check (resource_id ~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}(:[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})?$');

--rollback alter table public.audit_events drop constraint audit_events_resource_id_identifier;

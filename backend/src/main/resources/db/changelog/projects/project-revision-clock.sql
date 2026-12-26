--liquibase formatted sql

--changeset nexus:projects-stamp-revision-clock splitStatements:false
--comment: The change time of a project is the moment of the change (clock_timestamp), not the start of the writing transaction, so it never precedes the project's creation.

-- Same defect and correction as tasks_stamp_revision (tasks/task-revision-clock.sql): a transaction
-- that began before a project existed, waited for a lock and then changed it would stamp updated_at
-- earlier than created_at and be refused by projects_updated_after_created.
create or replace function public.projects_stamp_revision()
  returns trigger
  language plpgsql
  set search_path = pg_catalog, pg_temp
as $$
begin
  new.version := old.version + 1;
  new.updated_at := clock_timestamp();
  return new;
end
$$;

--changeset nexus:projects-stamp-archive-clock splitStatements:false
--comment: The archive time is the moment of the archive (clock_timestamp), consistent with the change time stamped by the same update.

-- archived_at and updated_at are stamped by the same update; reading both from the same clock keeps
-- an archive from appearing to happen before the project was created or before its last change.
-- The rules are unchanged: an archived project is never reactivated, and an archive is stamped once.
create or replace function public.projects_stamp_archive()
  returns trigger
  language plpgsql
  set search_path = pg_catalog, pg_temp
as $$
begin
  if old.status = 'ARCHIVED' and new.status <> 'ARCHIVED' then
    raise exception 'an archived project cannot be reactivated'
      using errcode = 'check_violation', constraint = 'projects_archive_is_final';
  elsif old.status = 'ACTIVE' and new.status = 'ARCHIVED' then
    new.archived_at := clock_timestamp();
  else
    new.archived_at := old.archived_at;
  end if;
  return new;
end
$$;

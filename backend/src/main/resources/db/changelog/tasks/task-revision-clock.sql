--liquibase formatted sql

--changeset nexus:tasks-stamp-revision-clock splitStatements:false
--comment: The change time of a task is the moment of the change (clock_timestamp), not the start of the writing transaction (now()), so it never precedes the creation of a row the writer waited for.

-- Why: now() is the start of the transaction. A transaction that begins, waits for a lock, and then
-- changes a task created by a transaction that began after it (a member leaving while a task is
-- being created for that member, ADR-006 order) stamped updated_at earlier than created_at, and
-- tasks_updated_after_created refused the whole change: the member could not leave and the task
-- stayed assigned to the person leaving. clock_timestamp() is read when the row changes, after
-- every lock the writer waited for, so it is never earlier than the creation of a row the writer
-- can see (that row's transaction committed before). Same decision as D1 for the plan's clock.
-- Everything else is unchanged: the version still moves by exactly one, and a value a writer put in
-- either column is still discarded. Grants and the trigger keep pointing at this function.
create or replace function public.tasks_stamp_revision()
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

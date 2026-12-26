--liquibase formatted sql

--changeset nexus-test:failing-migration-creates-then-fails
--comment: A migration that fails halfway (GOV-36): it creates a table, then divides by zero. Nothing of it may remain, and it may not be recorded.
create table public.failing_migration_probe (id int primary key);
select 1 / 0;

--liquibase formatted sql

--changeset nexus-test:failing-migration-creates-then-fails
--comment: Uma migration que falha no meio (GOV-36): cria uma tabela e depois divide por zero. Nada dela pode ficar, e ela não pode ser registrada como aplicada.
create table public.failing_migration_probe (id int primary key);
select 1 / 0;

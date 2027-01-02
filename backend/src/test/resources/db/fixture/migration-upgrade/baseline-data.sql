-- Dados sintéticos de um banco que já estava em uso antes das migrations do ciclo de vida das
-- organizações (de organizations-platform-operators em diante), carregados por
-- MigrationUpgradeIntegrationTest naquele schema e levados por todo changeset posterior.
--
-- Regras: só colunas que existem naquele schema; pelo menos uma linha em cada tabela, para nenhuma
-- migration posterior rodar sobre uma vazia; duas organizações com dados, para o isolamento poder
-- ser observado depois da atualização; uma organização já suspensa, o estado que a migration da
-- suspensão tem de completar. Roda como o administrador, porque toda tabela está sob FORCE ROW
-- LEVEL SECURITY.

insert into public.identities (id, issuer, subject, display_name) values
  ('a0000000-0000-4000-8000-000000000001', 'https://identity.upgrade.invalid/realms/nexus', 'upgrade-owner', 'Pessoa Um'),
  ('a0000000-0000-4000-8000-000000000002', 'https://identity.upgrade.invalid/realms/nexus', 'upgrade-member', null);

insert into public.tenants (id, slug, name, status, version, created_at) values
  ('b0000000-0000-4000-8000-000000000001', 'upgrade-active', 'Organização Ativa', 'ACTIVE', 3, '2026-01-10T12:00:00Z'),
  ('b0000000-0000-4000-8000-000000000002', 'upgrade-suspended', 'Organização Suspensa', 'SUSPENDED', 1, '2026-02-10T12:00:00Z');

insert into public.memberships (tenant_id, identity_id, role, status, created_at, revoked_at) values
  ('b0000000-0000-4000-8000-000000000001', 'a0000000-0000-4000-8000-000000000001', 'OWNER', 'ACTIVE', '2026-01-10T12:00:00Z', null),
  ('b0000000-0000-4000-8000-000000000001', 'a0000000-0000-4000-8000-000000000002', 'MEMBER', 'REVOKED', '2026-01-11T12:00:00Z', '2026-01-20T12:00:00Z'),
  ('b0000000-0000-4000-8000-000000000002', 'a0000000-0000-4000-8000-000000000002', 'OWNER', 'ACTIVE', '2026-02-10T12:00:00Z', null);

insert into public.subscriptions (tenant_id, id, plan_code, starts_at) values
  ('b0000000-0000-4000-8000-000000000001', 'c0000000-0000-4000-8000-000000000001', 'FREE', '2026-01-10T12:00:00Z'),
  ('b0000000-0000-4000-8000-000000000002', 'c0000000-0000-4000-8000-000000000002', 'FREE', '2026-02-10T12:00:00Z');

insert into public.usage (tenant_id, active_projects) values
  ('b0000000-0000-4000-8000-000000000001', 1),
  ('b0000000-0000-4000-8000-000000000002', 1);

insert into public.provisioning_requests (identity_id, operation, idempotency_key, payload_hash, organization_id) values
  ('a0000000-0000-4000-8000-000000000001', 'organization.create', 'upgrade-key-0000000001', repeat('a', 64), 'b0000000-0000-4000-8000-000000000001');

insert into public.projects (tenant_id, id, name, description, status, created_by, created_at, updated_at, archived_at, version) values
  ('b0000000-0000-4000-8000-000000000001', 'd0000000-0000-4000-8000-000000000001', 'Projeto Ativo', 'Descrição preservada', 'ACTIVE', 'a0000000-0000-4000-8000-000000000001', '2026-01-12T12:00:00Z', '2026-01-13T12:00:00Z', null, 2),
  ('b0000000-0000-4000-8000-000000000001', 'd0000000-0000-4000-8000-000000000002', 'Projeto Arquivado', null, 'ARCHIVED', 'a0000000-0000-4000-8000-000000000001', '2026-01-12T12:00:00Z', '2026-01-14T12:00:00Z', '2026-01-14T12:00:00Z', 1),
  ('b0000000-0000-4000-8000-000000000002', 'd0000000-0000-4000-8000-000000000003', 'Projeto da Suspensa', null, 'ACTIVE', 'a0000000-0000-4000-8000-000000000002', '2026-02-12T12:00:00Z', '2026-02-12T12:00:00Z', null, 0);

insert into public.project_members (tenant_id, project_id, identity_id) values
  ('b0000000-0000-4000-8000-000000000001', 'd0000000-0000-4000-8000-000000000001', 'a0000000-0000-4000-8000-000000000001'),
  ('b0000000-0000-4000-8000-000000000002', 'd0000000-0000-4000-8000-000000000003', 'a0000000-0000-4000-8000-000000000002');

insert into public.tasks (tenant_id, id, project_id, title, status, assignee_identity_id, due_date, created_by, created_at, updated_at, version) values
  ('b0000000-0000-4000-8000-000000000001', 'e0000000-0000-4000-8000-000000000001', 'd0000000-0000-4000-8000-000000000001', 'Tarefa em andamento', 'IN_PROGRESS', 'a0000000-0000-4000-8000-000000000001', '2027-03-31', 'a0000000-0000-4000-8000-000000000001', '2026-01-15T12:00:00Z', '2026-01-16T12:00:00Z', 4),
  ('b0000000-0000-4000-8000-000000000002', 'e0000000-0000-4000-8000-000000000002', 'd0000000-0000-4000-8000-000000000003', 'Tarefa da suspensa', 'TODO', null, null, 'a0000000-0000-4000-8000-000000000002', '2026-02-15T12:00:00Z', '2026-02-15T12:00:00Z', 0);

insert into public.invitations (tenant_id, id, email, role, token_hash, invited_by, created_at, expires_at) values
  ('b0000000-0000-4000-8000-000000000001', 'f0000000-0000-4000-8000-000000000001', 'convite.sintetico@example.test', 'VIEWER', sha256('upgrade'::bytea), 'a0000000-0000-4000-8000-000000000001', '2026-01-17T12:00:00Z', '2026-01-24T12:00:00Z');

insert into public.service_principal_links (tenant_id, issuer, subject) values
  ('b0000000-0000-4000-8000-000000000001', 'https://identity.upgrade.invalid/realms/nexus', 'upgrade-integration');

insert into public.audit_events (tenant_id, id, actor_identity_id, action, resource_type, resource_id, occurred_at) values
  ('b0000000-0000-4000-8000-000000000001', '10000000-0000-4000-8000-000000000001', 'a0000000-0000-4000-8000-000000000001', 'organization.provisioned', 'organization', 'b0000000-0000-4000-8000-000000000001', '2026-01-10T12:00:00Z'),
  ('b0000000-0000-4000-8000-000000000002', '10000000-0000-4000-8000-000000000002', 'a0000000-0000-4000-8000-000000000002', 'organization.provisioned', 'organization', 'b0000000-0000-4000-8000-000000000002', '2026-02-10T12:00:00Z');

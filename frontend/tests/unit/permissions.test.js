/**
 * What the interface offers to each role for the people of an organization.
 *
 * These rules are a copy, for the screen, of the permission matrix the backend enforces
 * (docs/product/ACCESS_CONTROL_MATRIX.md). The table below is that matrix written out in full, so
 * a change to one cell of permissions.js fails here by name. It grants nothing: the backend
 * judges every request again.
 */
import { describe, expect, it } from 'vitest';
import {
  canAdministerMember,
  canChangeTaskStatus,
  canContractPlan,
  canCreateProject,
  canListCollaborators,
  canListMembers,
  canManageInvitations,
  canManageProject,
  canManageTasks,
  canOpenSettings,
  canReadAudit,
  canRenameOrganization,
  canRevokeInvitation,
  grantableRoles,
  readsAllProjects,
} from '../../src/shared/utils/permissions.js';
import { ROLE_CODES } from '../../src/shared/utils/roles.js';

const NOT_A_ROLE = ['owner', 'SUPERUSER', '', null, undefined, 7, {}];

describe('canListMembers', () => {
  it.each([
    ['OWNER', true],
    ['ADMIN', true],
    ['MANAGER', true],
    ['MEMBER', false],
    ['VIEWER', false],
  ])('for %s is %s', (role, offered) => {
    expect(canListMembers(role)).toBe(offered);
  });

  it.each(NOT_A_ROLE)('offers nothing to %j, which is no role', (role) => {
    expect(canListMembers(role)).toBe(false);
  });
});

/**
 * The rules of the other screens, one row per rule: who creates a project, who changes one they can
 * read, who is answered the names of the people, every project or the audit trail, who opens the
 * settings and changes the name of the organization, and who is shown the way to contract a plan.
 */
describe.each([
  ['canCreateProject', canCreateProject, ['OWNER', 'ADMIN', 'MANAGER']],
  ['canManageProject', canManageProject, ['OWNER', 'ADMIN', 'MANAGER']],
  ['canManageTasks', canManageTasks, ['OWNER', 'ADMIN', 'MANAGER']],
  ['canListCollaborators', canListCollaborators, ['OWNER', 'ADMIN', 'MANAGER', 'MEMBER']],
  ['readsAllProjects', readsAllProjects, ['OWNER', 'ADMIN']],
  ['canReadAudit', canReadAudit, ['OWNER', 'ADMIN']],
  ['canOpenSettings', canOpenSettings, ['OWNER', 'ADMIN']],
  ['canRenameOrganization', canRenameOrganization, ['OWNER']],
  ['canContractPlan', canContractPlan, ['OWNER']],
])('%s', (_, rule, offeredTo) => {
  it.each(ROLE_CODES.map((role) => [role, offeredTo.includes(role)]))(
    'for %s is %s',
    (role, offered) => {
      expect(rule(role)).toBe(offered);
    },
  );

  it.each(NOT_A_ROLE)('offers nothing to %j, which is no role', (role) => {
    expect(rule(role)).toBe(false);
  });
});

/** The one rule that depends on the task and not only on the role: a membro, on their own. */
describe('canChangeTaskStatus', () => {
  it.each([
    ['OWNER', true, true],
    ['ADMIN', true, true],
    ['MANAGER', true, true],
    ['MEMBER', true, false],
    ['VIEWER', false, false],
  ])('for %s is %s on an assigned task and %s on another', (role, own, others) => {
    expect(canChangeTaskStatus(role, true)).toBe(own);
    expect(canChangeTaskStatus(role, false)).toBe(others);
  });

  it.each(NOT_A_ROLE)('offers nothing to %j, which is no role', (role) => {
    expect(canChangeTaskStatus(role, true)).toBe(false);
  });
});

describe('canManageInvitations', () => {
  it.each([
    ['OWNER', true],
    ['ADMIN', true],
    ['MANAGER', false],
    ['MEMBER', false],
    ['VIEWER', false],
  ])('for %s is %s', (role, offered) => {
    expect(canManageInvitations(role)).toBe(offered);
  });

  it.each(NOT_A_ROLE)('offers nothing to %j, which is no role', (role) => {
    expect(canManageInvitations(role)).toBe(false);
  });
});

describe('grantableRoles', () => {
  it('lets a proprietário grant every role, from the widest authority to the narrowest', () => {
    expect(grantableRoles('OWNER')).toEqual(['OWNER', 'ADMIN', 'MANAGER', 'MEMBER', 'VIEWER']);
  });

  it('lets an administrador grant every role but proprietário', () => {
    expect(grantableRoles('ADMIN')).toEqual(['ADMIN', 'MANAGER', 'MEMBER', 'VIEWER']);
  });

  it.each(['MANAGER', 'MEMBER', 'VIEWER', ...NOT_A_ROLE])('lets %j grant none', (role) => {
    expect(grantableRoles(role)).toEqual([]);
  });

  it('answers a list of its own, so a caller cannot change the roles of the product', () => {
    grantableRoles('OWNER').pop();

    expect(grantableRoles('OWNER')).toHaveLength(ROLE_CODES.length);
  });
});

/** Every pair of the matrix: who acts, on whom, and whether the change is offered. */
const ADMINISTRATION = ROLE_CODES.flatMap((actor) =>
  ROLE_CODES.map((target) => [
    actor,
    target,
    actor === 'OWNER' || (actor === 'ADMIN' && target !== 'OWNER'),
  ]),
);

describe('canAdministerMember', () => {
  it('covers the 25 pairs of the matrix, 9 of them offered', () => {
    expect(ADMINISTRATION).toHaveLength(25);
    expect(ADMINISTRATION.filter(([, , offered]) => offered)).toHaveLength(9);
  });

  it.each(ADMINISTRATION)('%s on a member who is %s: %s', (actor, target, offered) => {
    expect(canAdministerMember(actor, target)).toBe(offered);
  });

  it('never offers an administrador the change of a proprietário', () => {
    expect(canAdministerMember('ADMIN', 'OWNER')).toBe(false);
  });

  it.each(NOT_A_ROLE)('offers nothing to %j, which is no role', (actor) => {
    expect(canAdministerMember(actor, 'VIEWER')).toBe(false);
  });
});

describe('canRevokeInvitation', () => {
  it.each(ADMINISTRATION)('%s on an invitation for %s: %s', (actor, role, offered) => {
    expect(canRevokeInvitation(actor, role)).toBe(offered);
  });

  it('never offers an administrador the invitation of a proprietário', () => {
    expect(canRevokeInvitation('ADMIN', 'OWNER')).toBe(false);
    expect(canRevokeInvitation('OWNER', 'OWNER')).toBe(true);
  });
});

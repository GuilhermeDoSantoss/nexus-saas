/**
 * A organização em que acontecem os cenários de runtime de projetos e de tarefas: de propriedade do
 * Bruno, com a Carla como membro.
 *
 * Ela é criada pela primeira execução em um ambiente e reencontrada pelo prefixo do identificador
 * nas seguintes, e assim uma execução não gasta o limite de criações que a aplicação permite a uma
 * pessoa; além dela, o Bruno só cria a de cada execução da contratação de um plano
 * (../runtime/payments.spec.js), porque esta precisa continuar no FREE. Um projeto nunca é
 * excluído, então cada execução deixa os dela arquivados, onde não contam no plano: a organização
 * cresce alguns projetos arquivados por execução, o que é da natureza dela. Uma execução
 * interrompida é consertada pela seguinte, pelo contrato, antes do primeiro cenário.
 */
import { expect } from '@playwright/test';
import {
  archiveProject,
  changeMemberRole,
  createOrganizationWithinLimit,
  issueInvitation,
  listMembers,
  listOrganizations,
  listProjects,
} from './runtime-api.js';
import { CARLA, signIn } from './sign-in.js';

/** O prefixo do identificador da organização, em toda execução. */
const LABORATORY_SLUG = 'laboratorio-de-projetos-';

/** Por que um cenário é pulado quando não há organização em que rodá-lo. */
export const LIMIT_SPENT =
  'No organization of an earlier run exists, and the creation limit of this person is spent.';

/**
 * A organização destes cenários: a que uma execução anterior criou, ou uma nova.
 *
 * O limite de criações é um valor de produção que nenhum teste afrouxa: uma primeira execução que o
 * encontra gasto informa os cenários dela como pulados, nunca como aprovados.
 *
 * @param {import('@playwright/test').Page} page uma página conectada como o Bruno
 * @param {string} run o que distingue os dados desta execução dos dados de todas as outras
 * @returns {Promise<{ id: string, name: string } | null>} null quando não há nenhuma e a aplicação
 *   não deixa esta pessoa criar uma agora
 */
export async function laboratory(page, run) {
  const existing = (await listOrganizations(page)).find(
    ({ slug, role, status }) =>
      slug.startsWith(LABORATORY_SLUG) && role === 'OWNER' && status === 'ACTIVE',
  );
  return (
    existing ??
    createOrganizationWithinLimit(page, {
      name: 'Laboratório de Projetos',
      slug: `${LABORATORY_SLUG}${run}`,
    })
  );
}

/**
 * Os projetos ativos da organização, como a aplicação os lista.
 *
 * @param {import('@playwright/test').Page} page uma página conectada como o Bruno
 * @param {string} tenantId a organização
 * @returns {Promise<Array<{ id: string, name: string, status: string }>>}
 */
export async function activeProjects(page, tenantId) {
  return (await listProjects(page, tenantId)).filter(({ status }) => status === 'ACTIVE');
}

/**
 * Deixa a organização como uma execução deve encontrá-la: nenhum projeto ativo, e assim o plano
 * inteiro livre.
 *
 * @param {import('@playwright/test').Page} page uma página conectada como o Bruno
 * @param {string} tenantId a organização
 * @returns {Promise<void>}
 */
export async function leaveAsFound(page, tenantId) {
  for (const { id } of await activeProjects(page, tenantId)) {
    await archiveProject(page, tenantId, id);
  }
}

/**
 * Torna a Carla membro da organização com o papel de Membro, a menos que ela já seja.
 *
 * Ela aceita na página do convite com a própria conta, como faz qualquer pessoa convidada: a
 * aplicação só deixa aceitar quem recebeu o convite. Um cenário que dá a ela outro papel devolve
 * este; uma execução interrompida no meio é consertada aqui.
 *
 * @param {import('@playwright/test').Page} page uma página conectada como o Bruno
 * @param {import('@playwright/test').Browser} browser onde a sessão da própria Carla é aberta
 * @param {string} tenantId a organização
 * @returns {Promise<string>} o identificador da Carla na aplicação
 */
export async function withCarlaAsMember(page, browser, tenantId) {
  const carlaAmong = async () =>
    (await listMembers(page, tenantId)).find(({ displayName }) => displayName === CARLA.name);
  const member = await carlaAmong();
  if (member) {
    if (member.role !== 'MEMBER') {
      await changeMemberRole(page, tenantId, member.identityId, 'MEMBER');
    }
    return member.identityId;
  }
  const token = await issueInvitation(page, tenantId, { email: CARLA.email, role: 'MEMBER' });
  const carlas = await browser.newContext();
  try {
    const carla = await carlas.newPage();
    await signIn(carla, CARLA);
    await carla.goto(`/invitation#token=${token}`);
    await carla.getByRole('button', { name: 'Aceitar convite' }).click();
    await expect(carla).toHaveURL(`/overview?organization=${tenantId}`);
  } finally {
    await carlas.close();
  }
  const accepted = await carlaAmong();
  expect(accepted, 'who accepted the invitation is a member').toBeDefined();
  return accepted.identityId;
}

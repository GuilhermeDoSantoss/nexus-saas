/**
 * O que a pessoa vê quando a resposta de uma alteração se perde.
 *
 * Toda operação de escrita da interface passa aqui pelas duas metades do mesmo problema, que do
 * lado do navegador são idênticas: a conexão caiu **antes** de o servidor gravar, ou **depois**. A
 * tela não tem como saber qual das duas aconteceu pela resposta, porque não houve resposta. A regra
 * em teste:
 *
 * - nenhuma tela afirma que nada foi alterado, nem que a alteração foi feita, sem ter lido o
 *   estado;
 * - a alteração é enviada uma única vez: só a pessoa a pede de novo;
 * - o que foi digitado continua nos campos;
 * - nada do que a pessoa faça depois apaga a dúvida, a não ser um sucesso ou a leitura que a resolve;
 * - a tela não diz que foi outra pessoa quando pode ter sido o próprio pedido;
 * - pedir de novo não cria um segundo item, ou a tela avisa antes de que criaria.
 *
 * O mesmo par, do lado do servidor e com o PostgreSQL real, está em
 * `UnknownWriteOutcomeHttpIntegrationTest`. A criação de organização, que repete com a mesma chave
 * de idempotência, está em new-organization.spec.js.
 */
import {
  AURORA,
  LUME,
  VERTICE,
  answerSession,
  problem,
  signedIn,
  signedInWith,
  withCsrfCookie,
} from '../support/backend.js';
import { expectAccessible } from '../support/accessibility.js';
import { pressToClose, waitUntilOpen } from '../support/dialogs.js';
import { simulateOverview } from '../support/overview.js';
import { ANA, CARLA, members, simulatePeople } from '../support/people.js';
import { simulateSettings } from '../support/settings.js';
import { expect, test } from '../support/test.js';
import { PORTAL_ID, REPORT_ID, simulateWorkspace } from '../support/workspace.js';

const TITLE = 'Não foi possível confirmar o resultado da operação';
const PORTAL_ROUTE = `/projects/${PORTAL_ID}`;
const REPORT = 'Montar o relatório de entregas';
const REPORT_ROUTE = `${PORTAL_ROUTE}/tasks/${REPORT_ID}`;

const dialog = (page) => page.getByRole('dialog');
const alert = (page) => dialog(page).getByRole('alert');
const toast = (page, text) => page.locator('.toast').filter({ hasText: text });
const press = (page, name) => dialog(page).getByRole('button', { name, exact: true }).click();
const again = (page) => dialog(page).getByRole('button', { name: 'Verificar de novo' });

/** O que foi pedido ao servidor para alterar algo, como `MÉTODO recurso`. */
const changesOf = (simulated) =>
  simulated.changes().map(({ method, resource }) => `${method} ${resource}`);

/** Abre uma página da organização, com as leituras do início já terminadas. */
async function open(page, address, simulate) {
  await signedInWith(page, { organizations: [{ ...AURORA, role: 'OWNER' }, LUME, VERTICE] });
  const simulated = await simulate();
  await page.goto(address);
  await expect(page.locator('main .placeholder-glow')).toHaveCount(0);
  return simulated;
}

const openProjects = (page) =>
  open(page, `/projects?organization=${AURORA.id}`, () => simulateWorkspace(page, AURORA.id));
const openProject = (page, view = 'list') =>
  open(page, `/project?organization=${AURORA.id}&project=${PORTAL_ID}&view=${view}`, () =>
    simulateWorkspace(page, AURORA.id, { members: members('OWNER') }),
  );
const openMembers = (page) =>
  open(page, `/members?organization=${AURORA.id}`, () =>
    simulatePeople(page, AURORA.id, { members: members('OWNER') }),
  );
const openSettings = (page) =>
  open(page, `/settings?organization=${AURORA.id}`, () =>
    simulateSettings(page, { ...AURORA, role: 'OWNER' }),
  );

test.describe('a change whose answer never arrived', () => {
  test.beforeEach(async ({ context, baseURL }) => {
    await withCsrfCookie(context, baseURL);
  });

  test.describe('creation of a project', () => {
    /** Preenche e envia a criação do projeto Expansão. */
    async function create(page) {
      await page.getByRole('button', { name: 'Novo projeto' }).click();
      await dialog(page).getByLabel('Nome').fill('Expansão');
      await dialog(page).getByLabel('Descrição (opcional)').fill('Novas praças.');
      await press(page, 'Criar projeto');
    }
    const named = (workspace) => workspace.projects.filter(({ name }) => name === 'Expansão');

    test('finds the project that was saved, and warns that repeating makes another', async ({
      page,
    }) => {
      const workspace = await openProjects(page);
      workspace.loseNext('POST', '/projects', { applied: true });

      await create(page);

      await expect(alert(page)).toContainText('Já existe um projeto com este nome');
      await expect(alert(page)).toContainText('Criar de novo faz outro projeto com o mesmo nome.');
      await expect(dialog(page).getByLabel('Nome')).toHaveValue('Expansão');
      await expect(dialog(page).getByLabel('Descrição (opcional)')).toHaveValue('Novas praças.');
      await expectAccessible(page);

      await press(page, 'Cancelar');
      await expect(page.getByRole('link', { name: 'Expansão' })).toBeVisible();
      expect(changesOf(workspace)).toEqual(['POST /projects']);
      expect(named(workspace)).toHaveLength(1);
    });

    test('says that it is not in the list yet, and creates one only when asked again', async ({
      page,
    }) => {
      const workspace = await openProjects(page);
      workspace.loseNext('POST', '/projects', { applied: false });

      await create(page);

      await expect(alert(page)).toContainText(TITLE);
      await expect(alert(page)).toContainText('O projeto ainda não aparece na lista');
      expect(changesOf(workspace)).toEqual(['POST /projects']);

      await press(page, 'Criar projeto');
      await expect(toast(page, 'Projeto criado')).toBeVisible();
      expect(named(workspace)).toHaveLength(1);
    });

    test('offers to check again when the list could not be read either', async ({ page }) => {
      const workspace = await openProjects(page);
      workspace.loseNext('POST', '/projects', { applied: true });
      workspace.loseNext('GET', '/projects', { applied: false });

      await create(page);
      await expect(alert(page)).toContainText('o projeto pode ter sido criado ou não');

      await again(page).click();
      await expect(alert(page)).toContainText('Já existe um projeto com este nome');
      // A segunda consulta é só uma leitura.
      expect(changesOf(workspace)).toEqual(['POST /projects']);
    });

    test('keeps telling about the first when the second is refused by the limit it reached', async ({
      page,
    }) => {
      const workspace = await openProjects(page);
      workspace.loseNext('POST', '/projects', { applied: true });
      await create(page);
      await expect(alert(page)).toContainText('Já existe um projeto com este nome');

      // O projeto gravado sem resposta ocupou a última vaga do plano.
      workspace.refuseNext('POST', '/projects', problem(409, 'entitlements.quota_exceeded'));
      await press(page, 'Criar projeto');

      await expect(alert(page)).toContainText('O novo pedido não foi aceito. Motivo:');
      await expect(alert(page)).toContainText('Já existe um projeto com este nome');
      await expect(again(page)).toBeVisible();
      await expectAccessible(page);
      expect(named(workspace)).toHaveLength(1);
    });
  });

  test.describe('edition of a project', () => {
    async function rename(page) {
      await page.getByRole('button', { name: 'Editar', exact: true }).click();
      await dialog(page).getByLabel('Nome').fill('Portal B2B');
      await press(page, 'Salvar alterações');
    }

    test('ends as saved when the project already has what was typed', async ({ page }) => {
      const workspace = await openProject(page);
      workspace.loseNext('PATCH', PORTAL_ROUTE, { applied: true });

      await rename(page);

      await expect(toast(page, 'Projeto atualizado')).toBeVisible();
      await expect(dialog(page)).toHaveCount(0);
      await expect(page.getByRole('heading', { level: 1 })).toHaveText('Portal B2B');
      expect(changesOf(workspace)).toEqual([`PATCH ${PORTAL_ROUTE}`]);
    });

    test('says that it was not saved so far, and saves it once when asked again', async ({
      page,
    }) => {
      const workspace = await openProject(page);
      workspace.loseNext('PATCH', PORTAL_ROUTE, { applied: false });

      await rename(page);

      await expect(alert(page)).toContainText('A alteração não foi salva até agora');
      await expect(alert(page)).toContainText('Salvar de novo é seguro');
      await expect(dialog(page).getByLabel('Nome')).toHaveValue('Portal B2B');
      expect(changesOf(workspace)).toHaveLength(1);

      await press(page, 'Salvar alterações');
      await expect(page.getByRole('heading', { level: 1 })).toHaveText('Portal B2B');
      expect(changesOf(workspace)).toHaveLength(2);
    });

    test('treats the application saying that it does not know in the same way', async ({
      page,
    }) => {
      const workspace = await openProject(page);
      workspace.refuseNext('PATCH', PORTAL_ROUTE, problem(500, 'platform.outcome_unknown'));

      await rename(page);

      await expect(alert(page)).toContainText('A alteração não foi salva até agora');
      expect(changesOf(workspace)).toHaveLength(1);
    });
  });

  test.describe('edition of a project, after the doubt', () => {
    const name = (page) => dialog(page).getByLabel('Nome');
    const versionNotice = (page) => dialog(page).locator('.nx-version-notice');

    /** Envia um nome novo a um servidor que grava e não responde, e que também não deixa ler. */
    async function loseSavedRename(page) {
      const workspace = await openProject(page);
      workspace.loseNext('PATCH', PORTAL_ROUTE, { applied: true });
      workspace.loseNext('GET', PORTAL_ROUTE, { applied: false });
      await page.getByRole('button', { name: 'Editar', exact: true }).click();
      await name(page).fill('Portal B2B');
      await press(page, 'Salvar alterações');
      await expect(alert(page)).toContainText('pode ter sido salva ou não');
      return workspace;
    }

    test('undoing it is a change too: the old name is written over the one that was saved', async ({
      page,
    }) => {
      const workspace = await loseSavedRename(page);

      await name(page).fill('Portal do cliente');
      await press(page, 'Salvar alterações');

      await expect(alert(page)).toContainText('O que você enviou antes já está salvo');
      await expect(name(page)).toHaveValue('Portal do cliente');
      await expect(versionNotice(page)).toBeHidden();
      expect(changesOf(workspace)).toHaveLength(1);

      await press(page, 'Salvar alterações');
      await expect(toast(page, 'Projeto atualizado')).toBeVisible();
      await expect(page.getByRole('heading', { level: 1 })).toHaveText('Portal do cliente');
      expect(changesOf(workspace)).toHaveLength(2);
    });

    test('the refusal of the next save, caused by the first, is not blamed on anybody else', async ({
      page,
    }) => {
      const workspace = await loseSavedRename(page);

      await name(page).fill('Portal de parceiros');
      await press(page, 'Salvar alterações');

      await expect(alert(page)).toContainText('O que você enviou antes já está salvo');
      await expect(dialog(page)).not.toContainText('Outra pessoa');
      await expect(name(page)).toHaveValue('Portal de parceiros');

      await press(page, 'Salvar alterações');
      await expect(page.getByRole('heading', { level: 1 })).toHaveText('Portal de parceiros');
      expect(changesOf(workspace)).toHaveLength(3);
    });

    test('a field left empty is pointed at without taking the doubt off the screen', async ({
      page,
    }) => {
      const workspace = await loseSavedRename(page);

      await name(page).fill('');
      await press(page, 'Salvar alterações');

      await expect(name(page)).toHaveAttribute('aria-invalid', 'true');
      await expect(name(page)).toBeFocused();
      await expect(dialog(page).locator('.nx-alert')).toContainText('pode ter sido salva ou não');
      await expect(again(page)).toBeVisible();
      expect(changesOf(workspace)).toHaveLength(1);
    });
  });

  test.describe('archiving of a project', () => {
    async function archive(page) {
      await page.getByRole('button', { name: 'Arquivar', exact: true }).click();
      await pressToClose(dialog(page), 'Arquivar projeto');
    }

    test('says that it is archived when the project is', async ({ page }) => {
      const workspace = await openProject(page);
      workspace.loseNext('DELETE', PORTAL_ROUTE, { applied: true });

      await archive(page);

      await expect(toast(page, 'Projeto arquivado')).toBeVisible();
      await expect(page.locator('.nx-toast--danger')).toHaveCount(0);
      await expect(page.locator('.nx-project__facts')).toContainText('Arquivado');
      expect(changesOf(workspace)).toEqual([`DELETE ${PORTAL_ROUTE}`]);
    });

    test('keeps the button busy while it finds out, so nobody asks twice', async ({ page }) => {
      const workspace = await openProject(page);
      workspace.loseNext('DELETE', PORTAL_ROUTE, { applied: true });
      const reading = workspace.hold('GET', PORTAL_ROUTE);

      await archive(page);

      const button = page.locator('.nx-page-header__actions .btn-outline-danger');
      await expect(button).toHaveAttribute('aria-busy', 'true');
      await expect(button).toBeDisabled();
      reading.release();
      await expect(toast(page, 'Projeto arquivado')).toBeVisible();
      expect(changesOf(workspace)).toHaveLength(1);
    });

    test('says that it was not archived so far, and archives it when asked again', async ({
      page,
    }) => {
      const workspace = await openProject(page);
      workspace.loseNext('DELETE', PORTAL_ROUTE, { applied: false });

      await archive(page);

      await expect(toast(page, 'O projeto não foi arquivado até agora')).toContainText(
        'Arquivar de novo é seguro',
      );
      expect(changesOf(workspace)).toHaveLength(1);

      await archive(page);
      await expect(toast(page, 'Projeto arquivado')).toBeVisible();
      expect(changesOf(workspace)).toHaveLength(2);
    });

    test('claims nothing when the project cannot be read either', async ({ page }) => {
      const workspace = await openProject(page);
      workspace.loseNext('DELETE', PORTAL_ROUTE, { applied: true });
      workspace.loseNext('GET', PORTAL_ROUTE, { applied: false });

      await archive(page);

      await expect(toast(page, TITLE)).toContainText('pode ter sido salva ou não');
      await expect(toast(page, 'Projeto arquivado')).toHaveCount(0);
    });
  });

  test.describe('participants of a project', () => {
    const candidate = (page, name) => dialog(page).getByRole('listitem').filter({ hasText: name });

    test('marks who was added, and adds again without a second entry', async ({ page }) => {
      const workspace = await openProject(page);
      const route = `${PORTAL_ROUTE}/members/${ANA.identityId}`;
      const added = () =>
        workspace.participants[PORTAL_ID].filter(({ identityId }) => identityId === ANA.identityId);
      await page.getByRole('button', { name: 'Adicionar participantes' }).click();
      await waitUntilOpen(dialog(page));

      workspace.loseNext('PUT', route, { applied: false });
      await candidate(page, 'Ana Souza').getByRole('button').click();
      await expect(alert(page)).toContainText(TITLE);
      await expect(alert(page)).toContainText('Adicionar de novo é seguro');
      expect(added()).toHaveLength(0);

      workspace.loseNext('PUT', route, { applied: true });
      await candidate(page, 'Ana Souza').getByRole('button').click();
      await expect(candidate(page, 'Ana Souza')).toContainText('Já participa');
      expect(added()).toHaveLength(1);
      expect(changesOf(workspace)).toEqual([`PUT ${route}`, `PUT ${route}`]);
    });

    test('sends the person to the page, which is read again, after a removal', async ({ page }) => {
      const workspace = await openProject(page);
      workspace.loseNext('DELETE', `${PORTAL_ROUTE}/members/${CARLA.identityId}`, {
        applied: true,
      });
      const participants = page.getByRole('list', { name: 'Participantes do projeto' });

      await page.getByRole('button', { name: 'Remover Carla Mendes' }).click();
      await pressToClose(dialog(page), 'Remover do projeto');

      await expect(toast(page, TITLE)).toContainText('A página está sendo lida de novo');
      await expect(participants.getByRole('listitem').filter({ hasText: 'Carla' })).toHaveCount(0);
      expect(changesOf(workspace)).toHaveLength(1);
    });
  });

  test.describe('creation of a task', () => {
    const tasksRoute = `${PORTAL_ROUTE}/tasks`;
    async function create(page) {
      await page.getByRole('button', { name: 'Nova tarefa' }).click();
      await dialog(page).getByLabel('Título').fill('Publicar o manual');
      await press(page, 'Criar tarefa');
    }
    const titled = (workspace) =>
      workspace.tasks[PORTAL_ID].filter(({ title }) => title === 'Publicar o manual');

    test('finds the task that was saved, and warns that repeating makes another', async ({
      page,
    }) => {
      const workspace = await openProject(page);
      workspace.loseNext('POST', tasksRoute, { applied: true });

      await create(page);

      await expect(alert(page)).toContainText('Você já tem uma tarefa com este título');
      await expect(alert(page)).toContainText('Criar de novo faz outra tarefa com o mesmo título.');
      await expect(dialog(page).getByLabel('Título')).toHaveValue('Publicar o manual');
      await press(page, 'Cancelar');
      await expect(page.getByRole('button', { name: 'Publicar o manual' }).first()).toBeVisible();
      expect(changesOf(workspace)).toEqual([`POST ${tasksRoute}`]);
      expect(titled(workspace)).toHaveLength(1);
    });

    test('says that it is not in the project yet, and creates one only when asked again', async ({
      page,
    }) => {
      const workspace = await openProject(page);
      workspace.loseNext('POST', tasksRoute, { applied: false });

      await create(page);

      await expect(alert(page)).toContainText('A tarefa ainda não aparece no projeto');
      expect(titled(workspace)).toHaveLength(0);
      await press(page, 'Criar tarefa');
      await expect(dialog(page)).toHaveCount(0);
      expect(titled(workspace)).toHaveLength(1);
    });
  });

  test.describe('change of a task', () => {
    async function openTask(page) {
      await page.getByRole('button', { name: REPORT, exact: true }).click();
      await expect(dialog(page).getByRole('heading', { name: 'Descrição' })).toBeVisible();
      await waitUntilOpen(dialog(page));
    }

    test('ends as made when the task is in the state asked for', async ({ page }) => {
      const workspace = await openProject(page);
      workspace.loseNext('PATCH', REPORT_ROUTE, { applied: true });

      await openTask(page);
      await press(page, 'Concluir');

      await expect(toast(page, 'Tarefa concluída')).toBeVisible();
      await expect(dialog(page)).toHaveCount(0);
      expect(changesOf(workspace)).toEqual([`PATCH ${REPORT_ROUTE}`]);
    });

    test('says that asking again is safe when it is not, and makes the change once', async ({
      page,
    }) => {
      const workspace = await openProject(page);
      workspace.loseNext('PATCH', REPORT_ROUTE, { applied: false });

      await openTask(page);
      await press(page, 'Concluir');

      await expect(alert(page)).toContainText(TITLE);
      await expect(alert(page)).toContainText('Pedir de novo é seguro');
      expect(workspace.task(PORTAL_ID, REPORT_ID).status).toBe('IN_PROGRESS');
      await press(page, 'Concluir');
      await expect(toast(page, 'Tarefa concluída')).toBeVisible();
      expect(changesOf(workspace)).toHaveLength(2);
    });

    test('moves the card of the board when the change was made', async ({ page }) => {
      const workspace = await openProject(page, 'board');
      workspace.loseNext('PATCH', REPORT_ROUTE, { applied: true });

      await page.getByRole('button', { name: `Concluir ${REPORT}` }).click();

      await expect(toast(page, 'Tarefa concluída')).toBeVisible();
      await expect(
        page.getByRole('list', { name: 'Tarefas: Concluídas' }).getByRole('listitem'),
      ).toHaveCount(2);
      expect(changesOf(workspace)).toEqual([`PATCH ${REPORT_ROUTE}`]);
    });

    test('ends the edition as saved when the task already has what was typed', async ({ page }) => {
      const workspace = await openProject(page);
      workspace.loseNext('PATCH', REPORT_ROUTE, { applied: true });

      await openTask(page);
      await press(page, 'Editar tarefa');
      await expect(dialog(page)).toContainText('O papel de leitor não recebe.');
      await dialog(page).getByLabel('Título').fill('Montar o relatório final');
      await press(page, 'Salvar alterações');

      await expect(toast(page, 'Tarefa atualizada')).toBeVisible();
      expect(changesOf(workspace)).toEqual([`PATCH ${REPORT_ROUTE}`]);
    });
  });

  test.describe('members and invitations', () => {
    async function invite(page, email = 'Lia.Moraes@example.com') {
      await page.getByRole('button', { name: 'Convidar pessoa' }).first().click();
      await dialog(page).getByLabel('E-mail da pessoa').fill(email);
      await press(page, 'Criar convite');
    }
    const invited = (people) =>
      people.invitations.filter(({ email }) => email === 'lia.moraes@example.com');

    test('says that the invitation exists without its link, which cannot be shown again', async ({
      page,
    }) => {
      const people = await openMembers(page);
      people.loseNext('POST', '/invitations', { applied: true });

      await invite(page);

      await expect(alert(page)).toContainText(
        'Há um convite pendente para este e-mail, sem o link',
      );
      await expect(alert(page)).toContainText('revogue o convite na lista e crie outro');
      await expect(dialog(page).getByLabel('Link do convite')).toHaveCount(0);
      expect(changesOf(people)).toEqual(['POST /invitations']);
      expect(invited(people)).toHaveLength(1);
    });

    test('says that creating again is safe when the invitation is not in the list', async ({
      page,
    }) => {
      const people = await openMembers(page);
      people.loseNext('POST', '/invitations', { applied: false });

      await invite(page);

      await expect(alert(page)).toContainText('O convite não aparece entre os mais recentes');
      await press(page, 'Criar convite');
      await expect(dialog(page).getByLabel('Link do convite')).toBeVisible();
      expect(invited(people)).toHaveLength(1);
    });

    test('does not mistake an invitation revoked before for the one just sent', async ({
      page,
    }) => {
      const people = await openMembers(page);
      people.loseNext('POST', '/invitations', { applied: false });

      await invite(page, 'joao.pires@example.com');

      await expect(alert(page)).toContainText('O convite não aparece entre os mais recentes');
      expect(changesOf(people)).toEqual(['POST /invitations']);
    });

    test('shows the revoked invitation in the list that is read again', async ({ page }) => {
      const people = await openMembers(page);
      people.loseNext('DELETE', /^\/invitations\//, { applied: true });
      const entry = page.getByRole('listitem').filter({ hasText: 'gabriela.nunes@example.com' });

      await entry.getByRole('button', { name: /^Revogar/ }).click();
      await pressToClose(dialog(page), 'Revogar convite');

      await expect(toast(page, TITLE)).toBeVisible();
      await expect(entry).toContainText('Revogado');
      expect(changesOf(people)).toHaveLength(1);
    });

    test('ends the change of role as made when the member has the role', async ({ page }) => {
      const people = await openMembers(page);
      people.loseNext('PATCH', /^\/members\//, { applied: true });

      await page.getByRole('button', { name: 'Alterar papel de Carla Mendes' }).click();
      await dialog(page).getByRole('radio', { name: 'Membro' }).check();
      await press(page, 'Salvar papel');

      await expect(toast(page, 'Papel alterado')).toContainText('Carla Mendes');
      expect(changesOf(people)).toHaveLength(1);
    });

    test('says that the role was not changed so far, and keeps the choice', async ({ page }) => {
      const people = await openMembers(page);
      people.loseNext('PATCH', /^\/members\//, { applied: false });

      await page.getByRole('button', { name: 'Alterar papel de Carla Mendes' }).click();
      await dialog(page).getByRole('radio', { name: 'Membro' }).check();
      await press(page, 'Salvar papel');

      await expect(alert(page)).toContainText('O papel não foi alterado até agora');
      await expect(dialog(page).getByRole('radio', { name: 'Membro' })).toBeChecked();
      expect(changesOf(people)).toHaveLength(1);
    });

    test('sends the role of before when the person goes back to it, because it may be gone', async ({
      page,
    }) => {
      const people = await openMembers(page);
      people.loseNext('PATCH', /^\/members\//, { applied: true });
      people.loseNext('GET', '/members', { applied: false });
      await page.getByRole('button', { name: 'Alterar papel de Carla Mendes' }).click();
      const role = (label) => dialog(page).getByRole('radio', { name: label });
      const before = await dialog(page).getByRole('radio', { checked: true }).inputValue();
      await role('Membro').check();
      await press(page, 'Salvar papel');
      await expect(alert(page)).toContainText('pode ter sido');

      await dialog(page).locator(`input[value="${before}"]`).check();
      await press(page, 'Salvar papel');

      await expect(toast(page, 'Papel alterado')).toBeVisible();
      expect(people.changes().map(({ body }) => body.role)).toEqual(['MEMBER', before]);
    });

    test('names the role in force when it is not the one chosen now', async ({ page }) => {
      const people = await openMembers(page);
      people.loseNext('PATCH', /^\/members\//, { applied: true });
      people.loseNext('GET', '/members', { applied: false });
      await page.getByRole('button', { name: 'Alterar papel de Carla Mendes' }).click();
      await dialog(page).getByRole('radio', { name: 'Membro' }).check();
      await press(page, 'Salvar papel');
      await expect(alert(page)).toContainText('pode ter sido');

      await dialog(page).getByRole('radio', { name: 'Leitor' }).check();
      await again(page).click();

      await expect(alert(page)).toContainText('O papel em vigor agora é Membro');
      await expect(dialog(page).getByRole('radio', { name: 'Leitor' })).toBeChecked();
      expect(changesOf(people)).toHaveLength(1);
    });

    test('takes the person out of the list after a removal that was saved', async ({ page }) => {
      const people = await openMembers(page);
      people.loseNext('DELETE', /^\/members\//, { applied: true });

      await page.getByRole('button', { name: 'Remover Elisa Prado' }).click();
      await pressToClose(dialog(page), 'Remover da organização');

      await expect(toast(page, TITLE)).toContainText('pode ter sido feita ou não');
      await expect(
        page.getByRole('list', { name: 'Membros ativos' }).getByText('Elisa Prado'),
      ).toHaveCount(0);
      expect(changesOf(people)).toHaveLength(1);
    });
  });

  test('follows the own role, read from the organizations of the person', async ({ page }) => {
    const state = { role: 'OWNER' };
    await answerSession(page, signedIn());
    await page.route('**/app/api/v1/organizations', (route) =>
      route.fulfill({ json: { items: [{ ...AURORA, role: state.role }] } }),
    );
    const people = await simulatePeople(page, AURORA.id, { members: members('OWNER') });
    await simulateOverview(page, { ...AURORA, role: 'MEMBER' });
    await page.goto(`/members?organization=${AURORA.id}`);
    people.loseNext('PATCH', /^\/members\//, { applied: true });
    // Como a API: quem deixou de administrar não lê mais a lista de membros.
    await page.route('**/members?**', (route) =>
      state.role === 'OWNER'
        ? route.fallback()
        : route.fulfill(problem(403, 'authorization.permission_denied')),
    );

    await page
      .getByRole('list', { name: 'Membros ativos' })
      .getByRole('button', { name: 'Alterar papel' })
      .first()
      .click();
    await expect(dialog(page)).toHaveAccessibleName('Alterar o seu papel');
    await dialog(page).getByRole('radio', { name: 'Membro' }).check();
    state.role = 'MEMBER';
    await press(page, 'Salvar papel');

    // A prova vem da lista das próprias organizações, a única que a pessoa ainda pode ler.
    await expect(page).toHaveURL(`/overview?organization=${AURORA.id}`);
    expect(people.changes()).toHaveLength(1);
  });

  test.describe('name of the organization', () => {
    async function rename(page) {
      await page.getByRole('button', { name: 'Alterar nome' }).click();
      await dialog(page).getByLabel('Nome', { exact: true }).fill('Aurora Digital');
      await press(page, 'Salvar alterações');
    }

    test('ends as saved when the organization already has the name', async ({ page }) => {
      const settings = await openSettings(page);
      settings.loseNext('PATCH', { applied: true });

      await rename(page);

      await expect(toast(page, 'Nome alterado')).toContainText('Aurora Digital');
      expect(settings.changes()).toHaveLength(1);
    });

    test('says that it was not saved so far, and keeps what was typed', async ({ page }) => {
      const settings = await openSettings(page);
      settings.loseNext('PATCH', { applied: false });

      await rename(page);

      await expect(alert(page)).toContainText('A alteração não foi salva até agora');
      await expect(dialog(page).getByLabel('Nome', { exact: true })).toHaveValue('Aurora Digital');
      expect(settings.changes()).toHaveLength(1);
    });
  });

  test.describe('acceptance of an invitation', () => {
    const ADDRESS = `/invitation#token=${'Ab-_'.repeat(11).slice(0, 43)}`;
    const accept = (page) => page.getByRole('button', { name: 'Aceitar convite' });

    /**
     * Prepara a página do convite com um servidor que perde a primeira resposta.
     *
     * @param {import('@playwright/test').Page} page
     * @param {{ applied: boolean, listed?: boolean }} options se a aceitação foi gravada, e se a
     *   lista das organizações pode ser lida logo depois dela
     */
    async function openInvitation(page, { applied, listed = true }) {
      const state = { joined: false, attempts: 0, listed: true };
      await answerSession(page, signedIn());
      await page.route('**/app/api/v1/organizations', (route) =>
        route.fulfill(
          state.listed
            ? { json: { items: state.joined ? [AURORA, LUME] : [AURORA] } }
            : problem(503, 'platform.dependency_unavailable'),
        ),
      );
      await page.route('**/app/api/v1/invitations/accept', (route) => {
        state.attempts += 1;
        if (state.attempts === 1) {
          state.joined = applied;
          state.listed = listed;
          return route.abort('connectionreset');
        }
        state.listed = true;
        if (state.joined) {
          return route.fulfill(problem(409, 'invitation.not_pending'));
        }
        state.joined = true;
        return route.fulfill({ json: { organizationId: LUME.id, role: LUME.role } });
      });
      await simulateOverview(page, LUME);
      await page.goto(ADDRESS);
      return state;
    }

    test('names the organization that is in the list now, and opens it without a claim', async ({
      page,
    }) => {
      const state = await openInvitation(page, { applied: true });

      await accept(page).click();

      await expect(page.getByRole('alert')).toContainText(`Você já participa de ${LUME.name}`);
      await expect(page.getByRole('alert')).toContainText('Se é a do convite');
      await expect(page.getByRole('alert')).toContainText('aceitar de novo é seguro');
      await expect(accept(page)).toBeVisible();
      await expectAccessible(page);
      expect(state.attempts).toBe(1);

      // A página de destino não anuncia "convite aceito": a lista não prova que foi este convite.
      await page.getByRole('link', { name: `Abrir ${LUME.name}` }).click();
      await expect(page).toHaveURL(`/overview?organization=${LUME.id}`);
      await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
      await expect(toast(page, 'Convite aceito')).toHaveCount(0);
    });

    test('says that accepting again is safe, and accepts once', async ({ page }) => {
      const state = await openInvitation(page, { applied: false });

      await accept(page).click();

      await expect(page.getByRole('alert')).toContainText(TITLE);
      await expect(page.getByRole('alert')).toContainText('Aceitar de novo é seguro');
      await expect(page.getByRole('link', { name: 'Ver suas organizações' })).toBeVisible();
      expect(state.attempts).toBe(1);
      await accept(page).click();
      await expect(page).toHaveURL(`/overview?organization=${LUME.id}`);
    });

    test('understands the refusal of the second attempt as the first one having worked', async ({
      page,
    }) => {
      const state = await openInvitation(page, { applied: true, listed: false });

      await accept(page).click();
      await expect(page.getByRole('alert')).toContainText(TITLE);
      await accept(page).click();

      await expect(page.getByRole('alert')).toContainText(`Você já participa de ${LUME.name}`);
      await expect(page.getByRole('alert')).not.toContainText('não está mais disponível');
      // O texto só fala em aceitar de novo enquanto há um botão para isso.
      await expect(page.getByRole('alert')).not.toContainText('aceitar de novo');
      await expect(accept(page)).toHaveCount(0);
      await expect(page.getByRole('link', { name: `Abrir ${LUME.name}` })).toBeVisible();
      expect(state.attempts).toBe(2);
    });
  });

  test('does not claim that the session goes on when the sign-out got no answer', async ({
    page,
  }) => {
    await signedInWith(page);
    await page.route('**/app/logout', (route) => route.abort('connectionreset'));
    await page.goto('/organizations');

    await page.getByRole('button', { name: /^Menu da conta/ }).click();
    await page.getByRole('button', { name: 'Sair' }).click();

    await expect(page.getByRole('alert')).toContainText(
      'Sua sessão pode continuar ativa neste navegador.',
    );
  });
});

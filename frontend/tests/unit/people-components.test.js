/**
 * As peças compartilhadas de que a tela de membros é feita: um diálogo com conteúdo da tela, campos
 * de formulário, uma lista lida uma página por vez, a navegação entre as páginas de uma organização
 * e os estados de uma que não pode ser mostrada.
 */
import { QrCode } from 'lucide';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError } from '../../src/shared/api/problem.js';
import { openDialog } from '../../src/shared/components/dialog.js';
import {
  choiceField,
  selectField,
  textAreaField,
  textField,
} from '../../src/shared/components/fields.js';
import { renderOrganizationNav } from '../../src/shared/components/organization-nav.js';
import {
  SUSPENDED_CODE,
  isOrganizationNotFound,
  organizationNotFound,
  organizationSuspended,
} from '../../src/shared/components/organization-states.js';
import { pagedList } from '../../src/shared/components/paged-list.js';
import { el } from '../../src/shared/utils/dom.js';

const AURORA = {
  id: '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10',
  name: 'Estúdio Aurora',
  slug: 'estudio-aurora',
  status: 'ACTIVE',
  role: 'OWNER',
};

afterEach(() => {
  vi.useRealTimers();
  document.body.replaceChildren();
});

describe('openDialog', () => {
  const modal = () => /** @type {HTMLElement} */ (document.querySelector('.modal'));
  const closeButton = () => /** @type {HTMLElement} */ (modal().querySelector('.btn-close'));
  const escape = () =>
    modal().dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));

  /** Uma página com um controle que abre o diálogo, em foco como um clique o deixaria. */
  function opener() {
    const button = el('button', { text: 'Abrir', attrs: { type: 'button' } });
    document.body.append(el('main', { attrs: { tabindex: '-1' } }, [button]));
    button.focus();
    return button;
  }

  beforeEach(() => {
    vi.useFakeTimers();
  });

  it('is a modal dialog named by its title', () => {
    openDialog({ title: 'Convidar pessoa', content: [el('p', { text: 'Conteúdo' })] });
    vi.runAllTimers();

    expect(modal().getAttribute('role')).toBe('dialog');
    expect(modal().getAttribute('aria-modal')).toBe('true');
    const title = document.getElementById(modal().getAttribute('aria-labelledby'));
    expect(title.tagName).toBe('H2');
    expect(title.textContent).toBe('Convidar pessoa');
    expect(modal().querySelector('.modal-body').textContent).toBe('Conteúdo');
  });

  it('writes the title as text, never as markup', () => {
    openDialog({ title: 'Alterar o papel de <img src=x onerror=alert(1)>', content: [] });
    vi.runAllTimers();

    expect(modal().querySelector('img')).toBeNull();
    expect(modal().querySelector('.modal-title').textContent).toBe(
      'Alterar o papel de <img src=x onerror=alert(1)>',
    );
  });

  it('gives each dialog a title of its own', () => {
    const first = openDialog({ title: 'Um', content: [] });
    const second = openDialog({ title: 'Dois', content: [] });

    expect(first.element.getAttribute('aria-labelledby')).not.toBe(
      second.element.getAttribute('aria-labelledby'),
    );
  });

  it('starts with the focus on the first field or button of the content', () => {
    const field = el('input', { attrs: { type: 'text' } });
    openDialog({
      title: 'Convidar pessoa',
      content: [el('p', { text: 'Texto' }), field, el('button', { text: 'Criar' })],
    });
    vi.runAllTimers();

    expect(document.activeElement).toBe(field);
  });

  it('starts with the focus where the caller says', () => {
    const safe = el('button', { text: 'Cancelar', attrs: { type: 'button' } });
    openDialog({
      title: 'Remover',
      content: [el('button', { text: 'Remover' }), safe],
      initialFocus: safe,
    });
    vi.runAllTimers();

    expect(document.activeElement).toBe(safe);
  });

  it('leaves out what the caller passed as absent', () => {
    openDialog({
      title: 'Título',
      content: [null, false, undefined, el('p', { text: 'Só isto' })],
    });
    vi.runAllTimers();

    expect(modal().querySelector('.modal-body').childNodes).toHaveLength(1);
  });

  it.each([
    ['Escape', () => escape()],
    ['the close button', () => closeButton().click()],
    [
      'a click outside',
      () => modal().dispatchEvent(new MouseEvent('mousedown', { bubbles: true })),
    ],
  ])('closes with %s while it is dismissible', async (_, dismiss) => {
    const button = opener();
    const dialog = openDialog({ title: 'Convidar pessoa', content: [el('input')] });
    vi.runAllTimers();

    dismiss();
    if (document.querySelector('.modal')) {
      // Um clique fora é um aperto e uma soltura na área de fundo do modal.
      modal().dispatchEvent(new MouseEvent('click', { bubbles: true }));
    }
    vi.runAllTimers();

    await expect(dialog.closed).resolves.toBeUndefined();
    expect(document.querySelector('.modal')).toBeNull();
    expect(document.querySelector('.modal-backdrop')).toBeNull();
    expect(document.activeElement).toBe(button);
  });

  it('cannot be closed by accident when it is not dismissible', () => {
    openDialog({
      title: 'Convite criado',
      content: [el('button', { text: 'Já copiei o link', attrs: { type: 'button' } })],
      dismissible: false,
    });
    vi.runAllTimers();

    expect(closeButton().hidden).toBe(true);
    escape();
    modal().dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
    modal().dispatchEvent(new MouseEvent('click', { bubbles: true }));
    vi.runAllTimers();

    expect(document.querySelector('.modal')).not.toBeNull();
    expect(modal().classList.contains('show')).toBe(true);
  });

  it('is closed by its own content when it is not dismissible', async () => {
    const button = opener();
    const done = el('button', { text: 'Já copiei o link', attrs: { type: 'button' } });
    const dialog = openDialog({ title: 'Convite criado', content: [done], dismissible: false });
    done.addEventListener('click', () => dialog.close());
    vi.runAllTimers();

    done.click();
    vi.runAllTimers();

    await expect(dialog.closed).resolves.toBeUndefined();
    expect(document.querySelector('.modal')).toBeNull();
    expect(document.activeElement).toBe(button);
  });

  it('replaces what it shows, decides again whether it is dismissible and moves the focus', () => {
    const dialog = openDialog({ title: 'Convidar pessoa', content: [el('input')] });
    vi.runAllTimers();
    const copy = el('button', { text: 'Copiar link', attrs: { type: 'button' } });

    dialog.replace({
      title: 'Convite criado',
      content: [el('input', { attrs: { readonly: true } }), copy],
      dismissible: false,
      initialFocus: copy,
    });

    expect(modal().querySelector('.modal-title').textContent).toBe('Convite criado');
    expect(modal().querySelectorAll('input')).toHaveLength(1);
    expect(document.activeElement).toBe(copy);
    expect(closeButton().hidden).toBe(true);
    escape();
    vi.runAllTimers();
    expect(document.querySelector('.modal')).not.toBeNull();

    // E de volta: uma visão posterior pode ser dispensada de novo, a menos que diga o contrário.
    dialog.replace({ title: 'Outra', content: [el('input')] });
    expect(closeButton().hidden).toBe(false);
    escape();
    vi.runAllTimers();
    expect(document.querySelector('.modal')).toBeNull();
  });

  /**
   * O diálogo só toma o foco quando está na tela. Até lá, uma tecla apertada de novo ativaria outra
   * vez o que ainda o tivesse: o controle que abriu o diálogo.
   */
  it('takes the focus away from the control that opened it before it is even on screen', () => {
    const button = opener();

    openDialog({ title: 'Convidar pessoa', content: [el('input')] });

    expect(document.activeElement).not.toBe(button);
    // E o devolve depois de fechado (conferido com todas as formas de fechar, acima).
  });

  it('can be held for a while and released, without changing what it shows', () => {
    const field = el('input');
    const dialog = openDialog({ title: 'Convidar pessoa', content: [field] });
    vi.runAllTimers();

    dialog.setDismissible(false);

    expect(closeButton().hidden).toBe(true);
    escape();
    modal().dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
    modal().dispatchEvent(new MouseEvent('click', { bubbles: true }));
    vi.runAllTimers();
    expect(modal().classList.contains('show')).toBe(true);
    expect(modal().contains(field)).toBe(true);

    dialog.setDismissible(true);

    expect(closeButton().hidden).toBe(false);
    escape();
    vi.runAllTimers();
    expect(document.querySelector('.modal')).toBeNull();
  });

  it('keeps the focus inside when the close button that held it is hidden', () => {
    opener();
    const dialog = openDialog({ title: 'Convidar pessoa', content: [el('input')] });
    vi.runAllTimers();
    closeButton().focus();

    dialog.setDismissible(false);

    expect(document.activeElement).toBe(modal());
  });

  it('is still closed by its own content while it is held', async () => {
    const dialog = openDialog({ title: 'Convidar pessoa', content: [el('input')] });
    vi.runAllTimers();
    dialog.setDismissible(false);

    dialog.close();
    vi.runAllTimers();

    await expect(dialog.closed).resolves.toBeUndefined();
    expect(document.querySelector('.modal')).toBeNull();
  });

  it('leaves nothing of what it showed in the document once closed', async () => {
    const dialog = openDialog({
      title: 'Convite criado',
      content: [el('input', { attrs: { value: 'https://nexus.test/invitation#token=x' } })],
    });
    vi.runAllTimers();

    dialog.close();
    vi.runAllTimers();
    await dialog.closed;

    expect(document.body.innerHTML).not.toContain('invitation#token');
  });

  it('puts the focus on the main content when the control that opened it is gone', async () => {
    const button = opener();
    const dialog = openDialog({ title: 'Alterar papel', content: [el('input')] });
    vi.runAllTimers();

    // A lista atrás do diálogo foi redesenhada e o botão não existe mais.
    button.remove();
    dialog.close();
    vi.runAllTimers();
    await dialog.closed;

    expect(document.activeElement).toBe(document.querySelector('main'));
  });

  it('puts the focus on the main content when the control that opened it takes none', async () => {
    const button = opener();
    const dialog = openDialog({ title: 'Editar projeto', content: [el('input')] });
    vi.runAllTimers();

    // O que o botão oferecia acabou enquanto o diálogo estava aberto: ele ainda está na página, e
    // um controle desabilitado (ou escondido) não aceita o foco.
    button.disabled = true;
    dialog.close();
    vi.runAllTimers();
    await dialog.closed;

    expect(document.activeElement).toBe(document.querySelector('main'));
  });

  it('accepts being closed more than once', async () => {
    const dialog = openDialog({ title: 'Título', content: [] });
    vi.runAllTimers();

    dialog.close();
    dialog.close();
    vi.runAllTimers();

    await expect(dialog.closed).resolves.toBeUndefined();
  });
});

describe('selectField', () => {
  const choices = [
    { value: '', label: 'Todas as situações' },
    { value: 'DONE', label: '<b>Concluída</b>' },
  ];

  it('is a labelled list whose first choice is taken, with the labels written as text', () => {
    const { group, input } = selectField({
      idPrefix: 'tasks',
      name: 'status',
      label: 'Situação',
      choices,
    });

    expect(input.tagName).toBe('SELECT');
    expect(input.id).toBe('tasks-status');
    expect(input.name).toBe('status');
    expect(group.querySelector('label').htmlFor).toBe('tasks-status');
    expect([...input.options].map(({ text }) => text)).toEqual([
      'Todas as situações',
      '<b>Concluída</b>',
    ]);
    expect(input.value).toBe('');
    expect(input.hasAttribute('aria-describedby')).toBe(false);
  });

  it('starts on the choice it is given and is described by its help', () => {
    const { group, input } = selectField({
      idPrefix: 'tasks',
      name: 'status',
      label: 'Situação',
      help: 'Uma de cada vez.',
      choices,
      selected: 'DONE',
    });

    expect(input.value).toBe('DONE');
    expect(group.querySelector(`#${input.getAttribute('aria-describedby')}`).textContent).toBe(
      'Uma de cada vez.',
    );
  });
});

describe('textAreaField', () => {
  it('is a labelled, optional field of several lines described by its help text', () => {
    const { group, input } = textAreaField({
      idPrefix: 'new-project',
      name: 'description',
      label: 'Descrição (opcional)',
      help: 'O que este projeto entrega.',
      attrs: { maxlength: 2000 },
    });

    expect(input.tagName).toBe('TEXTAREA');
    expect(input.id).toBe('new-project-description');
    expect(input.name).toBe('description');
    expect(input.required).toBe(false);
    expect(input.rows).toBe(4);
    expect(input.getAttribute('maxlength')).toBe('2000');
    expect(group.querySelector('label').htmlFor).toBe('new-project-description');
    expect(group.querySelector('label').textContent).toBe('Descrição (opcional)');
    const help = group.querySelector(`#${input.getAttribute('aria-describedby')}`);
    expect(help.textContent).toBe('O que este projeto entrega.');
  });

  it('takes the number of lines it is given and no description when given no help', () => {
    const { group, input } = textAreaField({
      idPrefix: 'task',
      name: 'notes',
      label: 'Notas',
      rows: 8,
    });

    expect(input.rows).toBe(8);
    expect(input.hasAttribute('aria-describedby')).toBe(false);
    expect(group.querySelector('.form-text')).toBeNull();
  });
});

describe('textField', () => {
  it('is a labelled, required field described by its help text', () => {
    const { group, input } = textField({
      idPrefix: 'invitation',
      name: 'email',
      label: 'E-mail da pessoa',
      help: 'Ela precisa entrar com este e-mail.',
      type: 'email',
      attrs: { maxlength: 254 },
    });

    expect(input.id).toBe('invitation-email');
    expect(input.name).toBe('email');
    expect(input.type).toBe('email');
    expect(input.required).toBe(true);
    expect(input.getAttribute('maxlength')).toBe('254');
    expect(group.querySelector('label').htmlFor).toBe('invitation-email');
    expect(group.querySelector('label').textContent).toBe('E-mail da pessoa');
    const help = group.querySelector(`#${input.getAttribute('aria-describedby')}`);
    expect(help.textContent).toBe('Ela precisa entrar com este e-mail.');
  });

  it('is a text field with no description when given no help', () => {
    const { group, input } = textField({ idPrefix: 'organization', name: 'name', label: 'Nome' });

    expect(input.type).toBe('text');
    expect(input.hasAttribute('aria-describedby')).toBe(false);
    expect(group.querySelector('.form-text')).toBeNull();
  });
});

describe('choiceField', () => {
  const choices = [
    { value: 'ADMIN', label: 'Administrador', description: 'Cuida de convites.' },
    { value: 'MEMBER', label: 'Membro', description: 'Atualiza as tarefas.' },
    { value: 'VIEWER', label: 'Leitor' },
  ];
  const field = (selected) =>
    choiceField({ idPrefix: 'invitation', name: 'role', legend: 'Papel', choices, selected });

  it('is a group named by its legend, with one exclusive choice per option', () => {
    const { group, inputs } = field('MEMBER');

    expect(group.tagName).toBe('FIELDSET');
    expect(group.querySelector('legend').textContent).toBe('Papel');
    expect(inputs.map((input) => [input.type, input.name, input.value, input.checked])).toEqual([
      ['radio', 'role', 'ADMIN', false],
      ['radio', 'role', 'MEMBER', true],
      ['radio', 'role', 'VIEWER', false],
    ]);
  });

  it('labels each choice and describes it by what choosing it means', () => {
    const { group, inputs } = field('MEMBER');

    expect(group.querySelector(`label[for="${inputs[0].id}"]`).textContent).toBe('Administrador');
    expect(group.querySelector(`#${inputs[0].getAttribute('aria-describedby')}`).textContent).toBe(
      'Cuida de convites.',
    );
    // Uma escolha sem explicação não aponta nenhuma.
    expect(inputs[2].hasAttribute('aria-describedby')).toBe(false);
    expect(new Set(inputs.map((input) => input.id)).size).toBe(3);
  });

  it('draws a choice with an icon as a card, and keeps the icon out of its name', () => {
    const { group, inputs } = choiceField({
      idPrefix: 'checkout',
      name: 'method',
      legend: 'Forma de pagamento',
      choices: [
        { value: 'PIX', label: 'Pix', description: 'Confirmação rápida.', iconNode: QrCode },
        { value: 'CREDIT_CARD', label: 'Cartão de crédito' },
      ],
    });
    const [card, plain] = group.querySelectorAll('.nx-choice');

    expect(card.classList.contains('nx-choice--card')).toBe(true);
    expect(card.querySelector('svg').getAttribute('aria-hidden')).toBe('true');
    expect(card.querySelector(`label[for="${inputs[0].id}"]`).textContent).toBe('Pix');
    expect(plain.classList.contains('nx-choice--card')).toBe(false);
    expect(plain.querySelector('svg')).toBeNull();
  });

  it('starts with nothing chosen when no choice is named', () => {
    expect(field(null).inputs.some((input) => input.checked)).toBe(false);
    expect(field(undefined).inputs.some((input) => input.checked)).toBe(false);
  });
});

describe('renderOrganizationNav', () => {
  const container = () => {
    const nav = el('nav', { attrs: { hidden: true } });
    document.body.append(nav);
    return nav;
  };
  const links = (nav) =>
    [...nav.querySelectorAll('a')].map((link) => [
      link.textContent,
      link.getAttribute('href'),
      link.getAttribute('aria-current'),
    ]);

  it.each(['OWNER', 'ADMIN'])('offers every page to %s, who administers', (role) => {
    const nav = container();

    renderOrganizationNav(nav, { organization: { ...AURORA, role }, current: 'members' });

    expect(nav.hidden).toBe(false);
    expect(links(nav)).toEqual([
      ['Visão geral', `/overview?organization=${AURORA.id}`, null],
      ['Projetos', `/projects?organization=${AURORA.id}`, null],
      ['Membros', `/members?organization=${AURORA.id}`, 'page'],
      ['Plano', `/plan?organization=${AURORA.id}`, null],
      ['Auditoria', `/audit?organization=${AURORA.id}`, null],
      ['Configurações', `/settings?organization=${AURORA.id}`, null],
    ]);
  });

  it('offers the members to MANAGER, and neither the audit trail nor the settings', () => {
    const nav = container();

    renderOrganizationNav(nav, {
      organization: { ...AURORA, role: 'MANAGER' },
      current: 'members',
    });

    expect(links(nav)).toEqual([
      ['Visão geral', `/overview?organization=${AURORA.id}`, null],
      ['Projetos', `/projects?organization=${AURORA.id}`, null],
      ['Membros', `/members?organization=${AURORA.id}`, 'page'],
      ['Plano', `/plan?organization=${AURORA.id}`, null],
    ]);
  });

  it.each(['overview', 'projects', 'members', 'plan', 'audit', 'settings'])(
    'marks the page the person is on, and only that one: %s',
    (current) => {
      const nav = container();

      renderOrganizationNav(nav, { organization: AURORA, current });

      const marked = links(nav).filter(([, , mark]) => mark !== null);
      expect(marked).toEqual([
        [expect.any(String), `/${current}?organization=${AURORA.id}`, 'page'],
      ]);
    },
  );

  it.each(['MEMBER', 'VIEWER'])(
    'offers the projects and the plan to %s, and not the members page their role cannot read',
    (role) => {
      const nav = container();

      renderOrganizationNav(nav, { organization: { ...AURORA, role }, current: 'overview' });

      expect(nav.hidden).toBe(false);
      expect(links(nav)).toEqual([
        ['Visão geral', `/overview?organization=${AURORA.id}`, 'page'],
        ['Projetos', `/projects?organization=${AURORA.id}`, null],
        ['Plano', `/plan?organization=${AURORA.id}`, null],
      ]);
    },
  );

  it('stays hidden for a suspended organization, whose pages would all be refusals', () => {
    const nav = container();

    renderOrganizationNav(nav, {
      organization: { ...AURORA, status: 'SUSPENDED' },
      current: 'overview',
    });

    expect(nav.hidden).toBe(true);
    expect(nav.querySelector('a')).toBeNull();
  });

  it('stays hidden when the organization of the address is not one of the person', () => {
    const nav = container();

    renderOrganizationNav(nav, { organization: undefined, current: 'members' });

    expect(nav.hidden).toBe(true);
  });

  it('removes what it had drawn when it becomes hidden', () => {
    const nav = container();
    renderOrganizationNav(nav, { organization: AURORA, current: 'overview' });

    renderOrganizationNav(nav, {
      organization: { ...AURORA, status: 'SUSPENDED' },
      current: 'overview',
    });

    expect(nav.hidden).toBe(true);
    expect(nav.querySelector('a')).toBeNull();
  });
});

describe('organization states', () => {
  it.each([
    [
      'the refusal of the organization',
      new ApiError({ status: 404, code: 'tenant.not_found' }),
      true,
    ],
    // Um item que falta dentro da organização não é uma organização que falta.
    [
      'a member that is gone',
      new ApiError({ status: 404, code: 'organization.member_not_found' }),
      false,
    ],
    [
      'an invitation that is gone',
      new ApiError({ status: 404, code: 'invitation.not_found' }),
      false,
    ],
    ['a 404 that names no code', new ApiError({ status: 404 }), false],
    [
      'an identifier refused',
      new ApiError({ status: 400, code: 'tenant.invalid_identifier' }),
      true,
    ],
    ['a suspension', new ApiError({ status: 403, code: SUSPENDED_CODE }), false],
    [
      'a refusal of permission',
      new ApiError({ status: 403, code: 'authorization.permission_denied' }),
      false,
    ],
    [
      'a failure of the service',
      new ApiError({ status: 503, code: 'platform.dependency_unavailable' }),
      false,
    ],
    ['something that is no refusal', new TypeError('x'), false],
    ['nothing', null, false],
  ])('reads %s', (_, error, notFound) => {
    expect(isOrganizationNotFound(error)).toBe(notFound);
  });

  it('names the suspended organization and says who can lift the suspension', () => {
    document.body.append(...organizationSuspended(AURORA));

    expect(document.querySelector('[role="alert"] h1').textContent).toBe(
      'Estúdio Aurora está suspensa',
    );
    expect(document.body.textContent).toContain('Só a equipe que opera o Nexus suspende e reativa');
    expect(document.querySelector('a').getAttribute('href')).toBe('/organizations');
  });

  it('speaks of the suspension without a name when the organization is not listed', () => {
    document.body.append(...organizationSuspended(undefined));

    expect(document.querySelector('h1').textContent).toBe('Esta organização está suspensa');
  });

  it('says the same for an organization that does not exist and for one of somebody else', () => {
    document.body.append(...organizationNotFound());

    expect(document.querySelector('h1').textContent).toBe('Não encontramos esta organização');
    expect(document.body.textContent).toContain('ou você não participa dela');
    expect(document.querySelector('a').getAttribute('href')).toBe('/organizations');
  });
});

describe('pagedList', () => {
  /** Uma recusa do serviço como a camada HTTP a informa. */
  const unavailable = () =>
    new ApiError({ status: 503, code: 'platform.dependency_unavailable', write: false });

  /** Uma lista de nomes, três por página, sobre uma fonte que o teste controla. */
  function namesList(loadPage, options = {}) {
    const list = pagedList({
      ...options,
      label: 'Membros ativos',
      loadingLabel: 'Carregando os membros',
      limit: 3,
      loadPage,
      renderItem: (name) =>
        el('li', {}, [
          el('span', { text: name }),
          el('button', { text: `Remover ${name}`, attrs: { type: 'button' } }),
        ]),
      renderEmpty: () => el('p', { text: 'Ninguém aqui' }),
    });
    document.body.append(list.element);
    return list;
  }

  /** Uma fonte com páginas por cursor, como a API as responde. */
  const pages =
    (all) =>
    ({ cursor, limit }) => {
      const start = cursor === null ? 0 : Number(cursor);
      const end = start + limit;
      return Promise.resolve({
        items: all.slice(start, end),
        nextCursor: end < all.length ? String(end) : null,
      });
    };

  const items = () => [...document.querySelectorAll('ul > li > span')].map((li) => li.textContent);
  const button = (label) =>
    /** @type {HTMLButtonElement} */ (
      [...document.querySelectorAll('button')].find((node) => node.textContent.trim() === label)
    );
  const pagination = () => /** @type {HTMLElement} */ (document.querySelector('nav'));
  const region = () =>
    /** @type {HTMLElement} */ (document.querySelector('.nx-paged-list__region'));
  const toasts = () => [...document.querySelectorAll('.toast')].map((toast) => toast.textContent);

  it('announces the loading, then shows the items in a list named for assistive technology', async () => {
    let arrive;
    const list = namesList(
      () =>
        new Promise((resolve) => {
          arrive = resolve;
        }),
    );

    const opening = list.open();

    expect(region().getAttribute('aria-busy')).toBe('true');
    expect(document.querySelector('[role="status"]').textContent).toBe('Carregando os membros');

    arrive({ items: ['Ana', 'Bruno'], nextCursor: null });
    await opening;

    expect(region().hasAttribute('aria-busy')).toBe(false);
    expect(document.querySelector('ul').getAttribute('aria-label')).toBe('Membros ativos');
    expect(items()).toEqual(['Ana', 'Bruno']);
    expect(document.querySelector('[role="status"].placeholder-glow')).toBeNull();
    // Uma página só: nenhuma paginação a operar.
    expect(pagination().hidden).toBe(true);
  });

  it('asks for the page with the limit and the signal of the pager', async () => {
    const loadPage = vi.fn(pages(['Ana']));
    const list = namesList(loadPage);

    await list.open();

    expect(loadPage).toHaveBeenCalledTimes(1);
    expect(loadPage.mock.calls[0][0]).toMatchObject({ cursor: null, limit: 3 });
    expect(loadPage.mock.calls[0][0].signal).toBeInstanceOf(AbortSignal);
  });

  it('shows what the screen says about a list with nothing in it', async () => {
    const list = namesList(pages([]));

    await list.open();

    expect(document.querySelector('ul')).toBeNull();
    expect(region().textContent).toBe('Ninguém aqui');
    expect(pagination().hidden).toBe(true);
  });

  it('moves between pages and names its pagination after the list', async () => {
    const list = namesList(pages(['Ana', 'Bruno', 'Carla', 'Davi']));
    await list.open();

    expect(pagination().hidden).toBe(false);
    expect(pagination().getAttribute('aria-label')).toBe('Páginas: Membros ativos');
    expect(button('Anterior').disabled).toBe(true);

    button('Próxima').click();
    await vi.waitFor(() => expect(items()).toEqual(['Davi']));
    expect(button('Próxima').disabled).toBe(true);

    button('Anterior').click();
    await vi.waitFor(() => expect(items()).toEqual(['Ana', 'Bruno', 'Carla']));
  });

  it('keeps the page on screen and says so when a move fails', async () => {
    const source = vi
      .fn()
      .mockImplementationOnce(pages(['Ana', 'Bruno', 'Carla', 'Davi']))
      .mockRejectedValueOnce(unavailable());
    const list = namesList(source);
    await list.open();

    button('Próxima').click();
    await vi.waitFor(() => expect(toasts()).toHaveLength(1));

    expect(items()).toEqual(['Ana', 'Bruno', 'Carla']);
    expect(region().hasAttribute('aria-busy')).toBe(false);
    // O movimento pode ser pedido de novo.
    expect(button('Próxima').disabled).toBe(false);
  });

  it('replaces the list by the error state when the first page fails, and retries from the start', async () => {
    const source = vi
      .fn()
      .mockRejectedValueOnce(unavailable())
      .mockImplementation(pages(['Ana']));
    const list = namesList(source);

    await list.open();

    expect(document.querySelector('ul')).toBeNull();
    expect(region().hasAttribute('aria-busy')).toBe(false);
    expect(region().querySelector('h3')).not.toBeNull();

    button('Tentar novamente').click();
    await vi.waitFor(() => expect(items()).toEqual(['Ana']));
    expect(source.mock.calls[1][0]).toMatchObject({ cursor: null });
  });

  it('reads the page on screen again after a change, not the first one', async () => {
    const people = ['Ana', 'Bruno', 'Carla', 'Davi', 'Elisa'];
    const source = vi.fn((page) => pages(people)(page));
    const list = namesList(source);
    await list.open();
    button('Próxima').click();
    await vi.waitFor(() => expect(items()).toEqual(['Davi', 'Elisa']));

    people.pop();
    await list.refresh();

    expect(items()).toEqual(['Davi']);
    expect(source.mock.calls.at(-1)[0]).toMatchObject({ cursor: '3' });
  });

  it('shows the error state when a refresh fails: the items are known to be out of date', async () => {
    const source = vi
      .fn()
      .mockImplementationOnce(pages(['Ana']))
      .mockRejectedValueOnce(unavailable());
    const list = namesList(source);
    await list.open();

    await list.refresh();

    expect(items()).toEqual([]);
    expect(button('Tentar novamente')).toBeDefined();
  });

  it('keeps the focus in the list when a redraw removes the button that held it', async () => {
    const people = ['Ana', 'Bruno'];
    const list = namesList((page) => pages(people)(page));
    await list.open();
    button('Remover Bruno').focus();

    people.pop();
    await list.refresh();

    expect(items()).toEqual(['Ana']);
    expect(document.activeElement).toBe(document.querySelector('ul'));
  });

  it('keeps the focus in the region when the list becomes empty or fails', async () => {
    const people = ['Ana'];
    const source = vi.fn((page) => pages(people)(page));
    const list = namesList(source);
    await list.open();
    button('Remover Ana').focus();

    people.pop();
    await list.refresh();

    expect(region().textContent).toBe('Ninguém aqui');
    expect(document.activeElement).toBe(region());

    source.mockRejectedValueOnce(unavailable());
    await list.refresh();
    expect(document.activeElement).toBe(region());

    // Tentar de novo troca o botão apertado pelo esqueleto: o foco fica aqui.
    button('Tentar novamente').focus();
    button('Tentar novamente').click();
    expect(document.activeElement).toBe(region());
  });

  it('does not take the focus when it was somewhere else', async () => {
    const people = ['Ana', 'Bruno'];
    const outside = el('button', { text: 'Convidar pessoa', attrs: { type: 'button' } });
    document.body.append(outside);
    const list = namesList((page) => pages(people)(page));
    await list.open();
    outside.focus();

    people.pop();
    await list.refresh();

    expect(document.activeElement).toBe(outside);
  });

  it('draws nothing of a request that was cancelled', async () => {
    let arrive;
    const list = namesList(
      () =>
        new Promise((resolve) => {
          arrive = resolve;
        }),
    );
    const opening = list.open();

    list.cancel();
    arrive({ items: ['Ana'], nextCursor: null });
    await opening;

    expect(items()).toEqual([]);
    expect(toasts()).toEqual([]);
    expect(region().querySelector('h3')).toBeNull();
  });

  /**
   * As páginas desenham dentro de uma região que anuncia o que chega nela. Uma lista redesenhada
   * depois de toda mudança, filtro e troca de página seria lida em voz alta inteira a cada vez: ela
   * fica de fora, e o que importa é anunciado pelas peças dentro dela.
   */
  it('keeps its redraws out of the live region it is drawn in', async () => {
    const live = el('div', { attrs: { 'aria-live': 'polite' } });
    document.body.append(live);
    const list = namesList(pages(['Ana']));
    live.append(list.element);

    await list.open();

    expect(document.querySelector('ul').closest('[aria-live]')).toBe(list.element);
    expect(list.element.getAttribute('aria-live')).toBe('off');
  });

  describe('a failure the screen takes over', () => {
    /** A organização de que a lista lê não aceita mais nenhuma operação. */
    const suspended = () => new ApiError({ status: 403, code: SUSPENDED_CODE, write: false });

    it('draws nothing when the first page fails', async () => {
      const onFailure = vi.fn(() => true);
      const failure = suspended();
      const list = namesList(vi.fn().mockRejectedValue(failure), { onFailure });

      await list.open();

      expect(onFailure).toHaveBeenCalledTimes(1);
      expect(onFailure).toHaveBeenCalledWith(failure);
      expect(region().querySelector('h3')).toBeNull();
      expect(button('Tentar novamente')).toBeUndefined();
      expect(region().hasAttribute('aria-busy')).toBe(false);
    });

    it('draws nothing when a refresh fails', async () => {
      const onFailure = vi.fn(() => true);
      const source = vi
        .fn()
        .mockImplementationOnce(pages(['Ana']))
        .mockRejectedValueOnce(suspended());
      const list = namesList(source, { onFailure });
      await list.open();

      await list.refresh();

      expect(onFailure).toHaveBeenCalledTimes(1);
      expect(button('Tentar novamente')).toBeUndefined();
    });

    it('says nothing when a move fails', async () => {
      const onFailure = vi.fn(() => true);
      const failure = suspended();
      const source = vi
        .fn()
        .mockImplementationOnce(pages(['Ana', 'Bruno', 'Carla', 'Davi']))
        .mockRejectedValueOnce(failure);
      const list = namesList(source, { onFailure });
      await list.open();

      button('Próxima').click();
      await vi.waitFor(() => expect(onFailure).toHaveBeenCalledWith(failure));

      expect(toasts()).toEqual([]);
      expect(region().hasAttribute('aria-busy')).toBe(false);
    });

    it('reports the failure itself when the screen does not take it', async () => {
      const onFailure = vi.fn(() => false);
      const source = vi
        .fn()
        .mockImplementationOnce(pages(['Ana', 'Bruno', 'Carla', 'Davi']))
        .mockRejectedValueOnce(unavailable())
        .mockRejectedValueOnce(unavailable());
      const list = namesList(source, { onFailure });
      await list.open();

      button('Próxima').click();
      await vi.waitFor(() => expect(toasts()).toHaveLength(1));
      await list.refresh();

      expect(onFailure).toHaveBeenCalledTimes(2);
      expect(button('Tentar novamente')).toBeDefined();
    });

    it('is not asked about a request that was cancelled', async () => {
      const onFailure = vi.fn(() => true);
      let fail;
      const list = namesList(
        () =>
          new Promise((_, reject) => {
            fail = reject;
          }),
        { onFailure },
      );
      const opening = list.open();

      list.cancel();
      fail(suspended());
      await opening;

      expect(onFailure).not.toHaveBeenCalled();
    });
  });

  /**
   * Uma primeira página ou uma atualização que não encontra a sessão ainda desenha o estado de
   * erro: é tentando de novo que a pessoa segue depois de entrar outra vez. Ele não se anuncia uma
   * segunda vez.
   */
  it('draws the error state, silently, when a refresh finds the session gone', async () => {
    const lost = new ApiError({ status: 401, code: 'auth.session_expired', write: false });
    lost.sessionLossAnnounced = true;
    const source = vi
      .fn()
      .mockImplementationOnce(pages(['Ana']))
      .mockRejectedValueOnce(lost);
    const list = namesList(source);
    await list.open();

    await list.refresh();

    expect(button('Tentar novamente')).toBeDefined();
    expect(region().querySelector('[role="alert"]')).toBeNull();
    expect(toasts()).toEqual([]);
  });

  it('adds nothing when the failure is a session loss the page already announced', async () => {
    const lost = new ApiError({ status: 401, code: 'auth.session_expired', write: false });
    lost.sessionLossAnnounced = true;
    const source = vi
      .fn()
      .mockImplementationOnce(pages(['Ana', 'Bruno', 'Carla', 'Davi']))
      .mockRejectedValueOnce(lost);
    const list = namesList(source);
    await list.open();

    button('Próxima').click();
    await vi.waitFor(() => expect(region().hasAttribute('aria-busy')).toBe(false));

    expect(toasts()).toEqual([]);
    expect(items()).toEqual(['Ana', 'Bruno', 'Carla']);
  });
});

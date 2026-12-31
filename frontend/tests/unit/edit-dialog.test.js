/**
 * A edição de algo que outras pessoas também editam (edit-dialog.js): o que a pessoa lê, e o que é
 * enviado, quando a resposta de um salvamento não chega.
 *
 * O tratamento do `412` é exercitado nas telas que usam o diálogo (tests/e2e/pages). Aqui fica o
 * que decide entre "foi salvo", "ainda não foi salvo" e "não se sabe", com a leitura da versão em
 * vigor como única fonte: nenhum caminho envia a alteração outra vez, e nenhum passo que a pessoa dê
 * depois faz a tela esquecer o salvamento em dúvida ou confundir o que foi enviado com o que está
 * nos campos.
 */
import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApiError, networkError } from '../../src/shared/api/problem.js';
import { openEditDialog } from '../../src/shared/components/edit-dialog.js';
import { textField } from '../../src/shared/components/fields.js';

afterEach(() => {
  document.body.replaceChildren();
});

const TITLE = 'Não foi possível confirmar o resultado da operação';
const OPENED = { value: { name: 'Portal', description: 'Antiga' }, etag: '"1"' };

const modal = () => /** @type {HTMLElement} */ (document.querySelector('.modal'));
const form = () => /** @type {HTMLFormElement} */ (modal().querySelector('form'));
const alertText = () => modal()?.querySelector('form [role="alert"]')?.textContent ?? null;
const notice = () => /** @type {HTMLElement} */ (modal().querySelector('.nx-version-notice'));
const settled = () => new Promise((resolve) => setTimeout(resolve, 0));
const gone = () => vi.waitFor(() => expect(document.querySelector('.modal')).toBeNull());

/** Abre a edição de um projeto com nome e descrição e muda o nome. */
async function edit({ save, readCurrent, page = {} }) {
  const calls = {
    save: vi.fn(save),
    readCurrent: vi.fn(readCurrent),
    onSaved: vi.fn(),
    onCurrent: vi.fn(),
    refresh: vi.fn(),
  };
  const field = (name, label) => {
    const built = textField({ idPrefix: 'edit', name, label, help: '' });
    return {
      ...built,
      name,
      currentLabel: `${label} atual`,
      read: () => built.input.value,
      show: (value) => (built.input.value = value),
      describe: (value) => value,
    };
  };
  const name = field('name', 'Nome');
  const description = field('description', 'Descrição');
  openEditDialog({
    page: { refresh: calls.refresh, leavesPage: () => false, ...page },
    title: 'Editar projeto',
    subject: 'este projeto',
    fields: [name, description],
    opened: OPENED,
    editableOf: ({ name: current, description: text }) => ({ name: current, description: text }),
    validate: () => ({}),
    unchanged: 'Nada foi alterado.',
    form: {},
    readCurrent: calls.readCurrent,
    save: calls.save,
    onCurrent: calls.onCurrent,
    onSaved: calls.onSaved,
  });
  await new Promise((resolve) =>
    modal().addEventListener('shown.bs.modal', resolve, { once: true }),
  );
  name.input.value = 'Portal do cliente';
  form().requestSubmit();
  await settled();
  return { ...calls, name: name.input, description: description.input };
}

const lost = () => Promise.reject(networkError({ write: true }));

/** A versão vigente com o nome enviado, gravada depois da que a pessoa abriu. */
const SAVED = { value: { name: 'Portal do cliente', description: 'Antiga' }, etag: '"2"' };

const again = () =>
  /** @type {HTMLButtonElement} */ (
    [...modal().querySelectorAll('button')].find((node) => node.textContent === 'Verificar de novo')
  );

/** Escreve em um campo, como a pessoa. */
function type(input, value) {
  input.value = value;
  input.dispatchEvent(new Event('input', { bubbles: true }));
}

describe('openEditDialog, when the answer of a save never arrived', () => {
  it('takes the change as saved when the version in force has it', async () => {
    const current = { value: { name: 'Portal do cliente', description: 'Antiga' }, etag: '"2"' };
    const { save, onSaved } = await edit({
      save: lost,
      readCurrent: () => Promise.resolve(current),
    });

    expect(onSaved).toHaveBeenCalledExactlyOnceWith(current);
    expect(save).toHaveBeenCalledTimes(1);
    await gone();
  });

  it('takes it as saved also when somebody else changed another field afterwards', async () => {
    const current = { value: { name: 'Portal do cliente', description: 'Nova' }, etag: '"3"' };
    const { onSaved } = await edit({ save: lost, readCurrent: () => Promise.resolve(current) });

    expect(onSaved).toHaveBeenCalledExactlyOnceWith(current);
    await gone();
  });

  it('says that it was not saved so far when the version is the one that was opened', async () => {
    const { save, onSaved, name } = await edit({
      save: lost,
      readCurrent: () => Promise.resolve(OPENED),
    });

    expect(alertText()).toContain('A alteração não foi salva até agora');
    expect(alertText()).toContain('Salvar de novo é seguro');
    // A leitura não substitui o que a pessoa escreveu, nem fala de outra pessoa.
    expect(name.value).toBe('Portal do cliente');
    expect(notice().hidden).toBe(true);
    expect(onSaved).not.toHaveBeenCalled();
    expect(save).toHaveBeenCalledTimes(1);
  });

  it('shows the version in force when it is another one, and keeps what was typed', async () => {
    const current = { value: { name: 'Portal B2B', description: 'Antiga' }, etag: '"5"' };
    const { save, onSaved, onCurrent, name } = await edit({
      save: vi
        .fn()
        .mockImplementationOnce(lost)
        .mockResolvedValueOnce({ value: { name: 'Portal do cliente' }, etag: '"6"' }),
      readCurrent: () => Promise.resolve(current),
    });

    expect(alertText()).toContain(TITLE);
    expect(alertText()).toContain('Veja abaixo');
    expect(notice().hidden).toBe(false);
    expect(notice().textContent).toContain('Portal B2B');
    expect(name.value).toBe('Portal do cliente');
    expect(onCurrent).toHaveBeenCalledWith(current);
    expect(onSaved).not.toHaveBeenCalled();

    // Só a pessoa envia de novo, e então sobre a versão que acabou de ver.
    form().requestSubmit();
    await settled();
    expect(save.mock.calls.map(([, etag]) => etag)).toEqual(['"1"', '"5"']);
  });

  it('says that saving again is safe when the version in force cannot be read', async () => {
    const { save, name } = await edit({ save: lost, readCurrent: () => lost() });

    expect(alertText()).toContain(TITLE);
    expect(alertText()).toContain('pode ter sido salva ou não');
    expect(alertText()).toContain('salvar de novo é seguro');
    expect(name.value).toBe('Portal do cliente');
    expect(save).toHaveBeenCalledTimes(1);
  });

  it('takes the change as saved when the next save finds out that it already was', async () => {
    const current = { value: { name: 'Portal do cliente', description: 'Antiga' }, etag: '"2"' };
    const superseded = new ApiError({ status: 412, code: 'project.version_mismatch', write: true });
    const { onSaved } = await edit({
      save: vi.fn().mockImplementationOnce(lost).mockRejectedValueOnce(superseded),
      readCurrent: vi.fn().mockImplementationOnce(lost).mockResolvedValueOnce(current),
    });
    expect(onSaved).not.toHaveBeenCalled();

    form().requestSubmit();
    await settled();

    // O 412 vem do próprio salvamento anterior: dizer "não foi salvo" seria falso.
    expect(onSaved).toHaveBeenCalledExactlyOnceWith(current);
    await gone();
  });

  it('still knows which version was saved over when the person checks twice', async () => {
    const other = { value: { name: 'Portal B2B', description: 'Antiga' }, etag: '"5"' };
    const { save, onSaved, name } = await edit({
      save: lost,
      readCurrent: () => Promise.resolve(other),
    });
    expect(alertText()).toContain('Veja abaixo');

    // A mesma versão, lida pela segunda vez: continua a ser outra que não a de antes do pedido.
    again().click();
    await settled();

    expect(alertText()).toContain(TITLE);
    expect(alertText()).toContain('Veja abaixo');
    expect(alertText()).not.toContain('não foi salva até agora');
    expect(notice().textContent).toContain('Portal B2B');
    expect(name.value).toBe('Portal do cliente');
    expect(onSaved).not.toHaveBeenCalled();
    expect(save).toHaveBeenCalledTimes(1);
  });

  it('says that what was sent is saved when the person went on writing', async () => {
    const readCurrent = vi.fn().mockImplementationOnce(lost).mockResolvedValue(SAVED);
    const { save, onSaved, onCurrent, name } = await edit({
      save: vi
        .fn()
        .mockImplementationOnce(lost)
        .mockResolvedValueOnce({ value: { name: 'Portal novo' }, etag: '"3"' }),
      readCurrent,
    });

    type(name, 'Portal novo');
    again().click();
    await settled();

    expect(alertText()).toContain('O que você enviou antes já está salvo');
    expect(name.value).toBe('Portal novo');
    // Nada nesta versão veio de outra pessoa: o aviso de versão não aparece.
    expect(notice().hidden).toBe(true);
    expect(onCurrent).toHaveBeenCalledWith(SAVED);
    expect(onSaved).not.toHaveBeenCalled();

    form().requestSubmit();
    await settled();
    expect(save.mock.calls[1]).toEqual([{ name: 'Portal novo' }, '"2"']);
    expect(onSaved).toHaveBeenCalledTimes(1);
    await gone();
  });

  it('checks instead of answering that nothing changed when the person undoes the change', async () => {
    const readCurrent = vi
      .fn()
      .mockResolvedValueOnce(OPENED)
      .mockResolvedValueOnce(OPENED)
      .mockResolvedValueOnce(SAVED);
    const { save, onSaved, name } = await edit({
      save: vi
        .fn()
        .mockImplementationOnce(lost)
        .mockResolvedValueOnce({ value: OPENED.value, etag: '"3"' }),
      readCurrent,
    });

    type(name, 'Portal');
    form().requestSubmit();
    await settled();
    expect(alertText()).toContain('O pedido anterior ainda pode estar terminando');
    expect(alertText()).not.toContain('Nada foi alterado');
    expect(save).toHaveBeenCalledTimes(1);

    // Agora o pedido perdido aparece gravado: desfazer passa a ser uma mudança de verdade.
    again().click();
    await settled();
    expect(alertText()).toContain('O que você enviou antes já está salvo');
    expect(name.value).toBe('Portal');
    form().requestSubmit();
    await settled();
    expect(save.mock.calls[1]).toEqual([{ name: 'Portal' }, '"2"']);
    expect(onSaved).toHaveBeenCalledTimes(1);
    await gone();
  });

  it('does not lose the doubt when the person takes the version in force', async () => {
    const other = { value: { name: 'Portal B2B', description: 'Antiga' }, etag: '"5"' };
    const { save, onSaved, name } = await edit({
      save: lost,
      readCurrent: () => Promise.resolve(other),
    });

    [...notice().querySelectorAll('button')].at(0).click();
    expect(name.value).toBe('Portal B2B');
    again().click();
    await settled();

    // O pedido perdido nomeava uma versão que não é mais a vigente: não muda mais nada.
    expect(alertText()).toContain('Não há nada a salvar');
    expect(save).toHaveBeenCalledTimes(1);
    expect(onSaved).not.toHaveBeenCalled();
  });

  it('names nobody as the author of a change that can be the one just sent', async () => {
    const current = { value: { name: 'Portal B2B', description: 'Nova' }, etag: '"5"' };
    await edit({ save: lost, readCurrent: () => Promise.resolve(current) });

    expect(notice().textContent).toContain('A versão atual tem outro valor no que você editou.');
    expect(modal().textContent).not.toContain('Outra pessoa');
  });

  it('reads the version in force once when the next save is refused by it', async () => {
    const other = { value: { name: 'Portal B2B', description: 'Antiga' }, etag: '"5"' };
    const superseded = new ApiError({ status: 412, code: 'project.version_mismatch', write: true });
    const { readCurrent } = await edit({
      save: vi.fn().mockImplementationOnce(lost).mockRejectedValueOnce(superseded),
      readCurrent: vi.fn().mockImplementationOnce(lost).mockResolvedValueOnce(other),
    });

    form().requestSubmit();
    await settled();

    expect(readCurrent).toHaveBeenCalledTimes(2);
    expect(alertText()).toContain(TITLE);
    expect(notice().textContent).toContain('Portal B2B');
  });

  it('keeps the dialog open on a version that already has the text, without a doubt before', async () => {
    const current = { value: { name: 'Portal do cliente', description: 'Antiga' }, etag: '"2"' };
    const superseded = new ApiError({ status: 412, code: 'project.version_mismatch', write: true });
    const { onSaved } = await edit({
      save: () => Promise.reject(superseded),
      readCurrent: () => Promise.resolve(current),
    });

    expect(onSaved).not.toHaveBeenCalled();
    expect(notice().textContent).toContain('já tem exatamente o que você escreveu');
  });

  it('reads nothing after a refusal that is not about the version', async () => {
    const { readCurrent } = await edit({
      save: () =>
        Promise.reject(new ApiError({ status: 409, code: 'project.archived', write: true })),
      readCurrent: vi.fn(),
    });

    expect(readCurrent).not.toHaveBeenCalled();
    expect(alertText()).toContain('A ação não pôde ser concluída');
  });
});

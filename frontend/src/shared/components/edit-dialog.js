/**
 * O diálogo em que uma pessoa edita algo que outras podem estar editando ao mesmo tempo: um
 * projeto, uma tarefa, o nome da organização.
 *
 * A API traz uma versão de cada um. A edição diz qual versão a pessoa viu, e é recusada com `412`
 * quando essa não é mais a vigente. O que acontece então é igual em toda tela, e está aqui:
 *
 * - A página não envia nada de novo. A pessoa lê o que mudou e decide.
 * - O que ela digitou continua nos campos. Um campo em que não mexeu recebe o valor atual, e um
 *   campo que os dois mudaram mostra o valor atual ao lado do que ela escreveu (version-merge.js).
 * - Ela pode desistir do seu texto e ficar com a versão atual, em um passo.
 * - O que mudou fora dos campos do formulário também é dito: quem corrige o título de uma tarefa
 *   precisa saber que ela foi cancelada nesse meio tempo.
 * - Só o que a pessoa mudou é enviado: um campo deixado como estava nunca sobrescreve o que outra
 *   pessoa fez nele.
 *
 * A versão é também o que resolve um salvamento cuja resposta se perdeu. A versão vigente é lida e
 * comparada com **o que foi enviado**, não com o que está nos campos agora: a pessoa pode ter
 * continuado a escrever, ou desistido. Se ainda é a versão sobre a qual ela salvou, nada foi
 * gravado até ali; se é outra e tem o que foi enviado, o salvamento está feito; se é outra e não
 * tem, a pessoa vê a diferença. Enquanto dura a dúvida, nada na tela diz que a mudança é de outra
 * pessoa, porque pode ser a dela. Salvar de novo é sempre seguro, porque o pedido nomeia a versão.
 *
 * Um formulário sem mudança não é enviado, e diz isso. Com um salvamento em dúvida, em que voltar
 * ao texto de antes é desfazer o que talvez tenha sido gravado, ele verifica o que houve em vez de
 * responder que nada mudou. O resto de uma alteração feita em diálogo (um envio por vez, o diálogo
 * preso enquanto a requisição corre, as recusas) está em change-dialog.js.
 *
 * Quem chama diz como o seu recurso é lido, salvo e escrito nos campos. O que está na página, atrás
 * do diálogo, ele mantém em dia com `onCurrent`.
 */
import { OUTCOME_UNKNOWN_TITLE } from '../api/error-messages.js';
import { ApiError } from '../api/problem.js';
import { isOutcomeUnknown } from '../api/unknown-outcome.js';
import { el, render } from '../utils/dom.js';
import { changedFields, mergeWithCurrent } from '../utils/version-merge.js';
import { openChangeDialog } from './change-dialog.js';
import { detailItem } from './detail-list.js';

/** O salvamento ficou sem resposta e a versão vigente também não pôde ser lida. */
const SAVE_UNCONFIRMED = {
  title: OUTCOME_UNKNOWN_TITLE,
  message:
    'Não recebemos a confirmação do servidor: a alteração pode ter sido salva ou não. O que você escreveu continua nos campos, e salvar de novo é seguro: o Nexus confere a versão antes de gravar.',
};

/**
 * A versão vigente ainda é aquela sobre a qual a pessoa salvou. "Até agora" porque o pedido pode
 * estar a caminho: a leitura prova o que há neste instante, não que ele nunca será aplicado.
 */
const NOT_SAVED_SO_FAR = {
  title: 'A alteração não foi salva até agora',
  message:
    'Não recebemos a confirmação do servidor, e a versão atual ainda é a mesma de antes do seu pedido. O que você escreveu continua nos campos. Salvar de novo é seguro: o Nexus confere a versão antes de gravar.',
};

/**
 * O mesmo, e a pessoa voltou os campos ao que eram. Não há o que salvar, mas fechar agora deixaria
 * passar o pedido que ainda pode estar a caminho.
 */
const UNDONE_SO_FAR = {
  title: 'A alteração não foi salva até agora',
  message:
    'Os campos já mostram a versão atual, e não há nada a salvar. O pedido anterior ainda pode estar terminando: aguarde um instante e verifique de novo antes de fechar esta janela.',
};

/**
 * O salvamento em dúvida foi feito, e o que está nos campos agora é outra coisa, escrita depois
 * dele.
 */
const SAVED_BEFORE_THIS = {
  title: 'O que você enviou antes já está salvo',
  message:
    'A versão atual tem a alteração que você tinha enviado. O que está nos campos agora é diferente dela e ainda não foi salvo: salve de novo para gravar.',
};

/**
 * A versão vigente é outra e não tem tudo o que foi enviado; o aviso abaixo mostra o que ela tem.
 * Não se diz de quem é a mudança: isso a leitura não mostra.
 */
const VERSION_CHANGED = {
  title: OUTCOME_UNKNOWN_TITLE,
  message:
    'Não recebemos a confirmação do servidor, e a versão atual mudou. Veja abaixo o que ela tem antes de salvar de novo.',
};

/**
 * A versão vigente é outra, não tem o que foi enviado, e os campos já são iguais a ela. O pedido
 * perdido não muda mais nada: ele nomeia uma versão que não é mais a vigente.
 */
const NOTHING_LEFT_TO_SAVE = {
  title: 'Não há nada a salvar',
  message: 'Os campos já mostram a versão atual. Feche esta janela.',
};

/**
 * Um campo do formulário, e como o valor dele é lido, escrito e dito.
 *
 * @typedef {object} EditField
 * @property {string} name o nome que a API usa para o campo
 * @property {string} currentLabel como o campo é chamado na lista de valores atuais ("Nome atual")
 * @property {HTMLElement} group o rótulo, o controle e a ajuda (fields.js)
 * @property {HTMLElement} input o controle, para o foco
 * @property {() => unknown} read o valor do controle, normalizado como a API o guarda
 * @property {(value: any) => void} show põe um valor no controle
 * @property {(value: any) => string} describe o valor escrito para uma pessoa, também quando vazio
 */

/**
 * Algo que tem versão: o recurso como a API o respondeu e a etiqueta dessa versão.
 *
 * @template R
 * @typedef {{ value: R, etag: string }} Versioned
 */

/**
 * Abre a edição de um recurso.
 *
 * @template R
 * @param {object} options
 * @param {Pick<import('./organization-page-host.js').OrganizationPageHost, 'refresh' |
 *   'leavesPage'>} options.page o que o diálogo pede à página em que foi aberto
 * @param {string} options.title do que o diálogo trata
 * @param {string} options.subject o recurso em uma frase ("este projeto", "esta tarefa")
 * @param {EditField[]} options.fields os campos, na ordem em que aparecem
 * @param {Versioned<R>} options.opened a versão de que a pessoa parte
 * @param {boolean} [options.pageIsStale] se a página mostra algo mais antigo que essa versão
 *   (change-dialog.js); false por padrão
 * @param {(resource: R) => Record<string, unknown>} options.editableOf os valores dos campos em um
 *   recurso, normalizados exatamente como o `read` de cada campo faz: comparado cru, um campo em
 *   que ninguém mexeu poderia parecer editado, e salvar sobrescreveria com ele o texto de outra
 *   pessoa
 * @param {(values: Record<string, unknown>) => Record<string, string>} options.validate
 *   conferências feitas antes do envio: nome do campo para mensagem
 * @param {string} options.unchanged o que dizer quando nada foi mudado
 * @param {Pick<Parameters<typeof import('./form.js').bindForm>[1], 'fieldsByCode' | 'fieldMessages'
 *   | 'messages'>} options.form os textos das recusas (form.js)
 * @param {(options?: { signal?: AbortSignal }) => Promise<Versioned<R>>} options.readCurrent lê a
 *   versão vigente; recebe um sinal quando a leitura tem prazo próprio (unknown-outcome.js)
 * @param {(changes: Record<string, unknown>, etag: string) => Promise<Versioned<R>>} options.save
 *   envia as mudanças, feitas sobre a versão dessa etiqueta
 * @param {(resource: R) => string | null} [options.closedNote] por que a versão atual não aceita
 *   mais mudança, ou null quando aceita
 * @param {(before: R, now: R) => string | null} [options.otherChanges] o que outra pessoa mudou
 *   fora dos campos do formulário, ou null
 * @param {(current: Versioned<R>) => void} [options.onCurrent] chamado com a versão vigente quando
 *   ela não é mais a que a pessoa abriu, para a página atrás do diálogo
 * @param {(error: ApiError) => void} [options.onRefused] chamado com toda outra falha da API ao
 *   salvar, inclusive a que não diz se o salvamento foi feito
 * @param {(saved: Versioned<R>) => void} options.onSaved chamado com o recurso como ficou gravado;
 *   o diálogo fecha sozinho
 * @returns {import('./dialog.js').OpenDialog} o diálogo, para quem tem algo a acrescentar ao
 *   formulário depois de aberto
 */
export function openEditDialog({
  page,
  title,
  subject,
  fields,
  opened,
  pageIsStale = false,
  editableOf,
  validate,
  unchanged,
  form,
  readCurrent,
  save,
  closedNote = () => null,
  otherChanges = () => null,
  onCurrent,
  onRefused,
  onSaved,
}) {
  const names = fields.map(({ name }) => name);
  /** A versão sobre a qual este formulário trabalha; trocada quando a leitura mostra outra. */
  let { value: resource, etag } = opened;
  let base = editableOf(resource);
  /**
   * O último salvamento sem resposta: o que foi enviado e sobre qual versão. É com ele que a versão
   * vigente é comparada, por mais que os campos mudem depois; null quando nenhum ficou em dúvida.
   */
  let sent = /** @type {{ changes: Record<string, unknown>, etag: string } | null} */ (null);

  /** O que está no formulário agora, como a API guardaria. */
  const typed = () => Object.fromEntries(fields.map((field) => [field.name, field.read()]));
  /** O que há no formulário para salvar sobre a versão com que ele trabalha. */
  const unsaved = () => changedFields({ fields: names, base, typed: typed() });
  const isEmpty = (changes) => Object.keys(changes).length === 0;
  const fill = (values) => fields.forEach((field) => field.show(values[field.name]));
  fill(base);

  // Onde a versão atual aparece quando não é a que a pessoa abriu; vazio até lá.
  const notice = el('div', { className: 'nx-version-notice', attrs: { hidden: true } });
  const say = (text) => el('p', { text });

  /** Põe a versão atual nos campos, por escolha da pessoa, e diz o que se perdeu. */
  function useCurrentVersion() {
    fill(base);
    render(
      notice,
      say('Os campos agora mostram a versão atual. O que você tinha escrito foi descartado.'),
    );
    fields[0].input.focus();
  }

  /** O valor atual de cada campo que os dois mudaram, e como desistir do que foi digitado. */
  function conflictList(merge) {
    const useCurrent = /** @type {HTMLButtonElement} */ (
      el('button', {
        className: 'btn btn-sm btn-secondary',
        text: 'Usar a versão atual',
        attrs: { type: 'button' },
      })
    );
    useCurrent.addEventListener('click', useCurrentVersion);
    return [
      say(
        `${sent === null ? 'Outra pessoa alterou o mesmo que você.' : 'A versão atual tem outro valor no que você editou.'} O que você escreveu continua nos campos, e a versão atual é esta:`,
      ),
      el(
        'dl',
        { className: 'nx-detail-list' },
        merge.conflicts.map(({ field: name, theirs }) => {
          const field = /** @type {EditField} */ (fields.find((known) => known.name === name));
          return detailItem(field.currentLabel, field.describe(theirs), {
            className: 'nx-version-notice__value',
          });
        }),
      ),
      merge.adopted.length > 0 &&
        say('Os campos em que você não tinha mexido agora mostram a versão atual.'),
      say('Salvar de novo substitui a versão atual pelo que você escreveu.'),
      useCurrent,
    ];
  }

  /**
   * O que dizer à pessoa sobre a versão vigente, conforme o que aconteceu com os campos.
   *
   * @param {ReturnType<typeof mergeWithCurrent<Record<string, unknown>>>} merge o que aconteceu com
   *   cada campo; `base` já guarda os valores atuais
   * @returns {Array<Node | false>}
   */
  function describeMerge(merge) {
    const closed = closedNote(resource);
    if (closed !== null) {
      return [say(`${closed} O que você escreveu continua nos campos, para copiar se precisar.`)];
    }
    if (merge.conflicts.length > 0) {
      return conflictList(merge);
    }
    if (isEmpty(unsaved())) {
      // A versão vigente já tem o que foi digitado: salvar de novo não enviaria nada. Ninguém é
      // nomeado, porque pode ser a mudança desta mesma pessoa, feita em outra aba.
      return [
        say(
          'A versão atual já tem exatamente o que você escreveu. Não há nada a salvar: feche esta janela.',
        ),
      ];
    }
    const change = sent === null ? `Outra pessoa alterou ${subject}` : 'A versão atual é outra';
    if (merge.adopted.length > 0) {
      return [
        say(
          `${change}. Os campos em que você não tinha mexido agora mostram a versão atual: confira e salve de novo.`,
        ),
      ];
    }
    return [say(`${change}, sem mudar o que você editou. Confira e salve de novo.`)];
  }

  /**
   * Traz o formulário, e a página atrás dele, para a versão que acabou de ser lida.
   *
   * Não lê nada: quem chama já leu, depois de um `412` ou de um salvamento sem resposta. Se a
   * leitura falhar, nada muda aqui, e o próximo salvamento encontra o mesmo `412`.
   *
   * @param {Versioned<R>} read a versão vigente
   * @param {Record<string, unknown>} [own] o que essa versão tem por ter sido salvo daqui: não é
   *   mudança de mais ninguém, e o que a pessoa escreveu depois não está em conflito com isso
   */
  function adoptVersion(read, own = {}) {
    const current = editableOf(read.value);
    const merge = mergeWithCurrent({
      fields: names,
      base: { ...base, ...own },
      typed: typed(),
      current,
    });
    const other = otherChanges(resource, read.value);
    base = current;
    ({ value: resource, etag } = read);
    // A página atrás do diálogo vai para a mesma versão: nada na tela fica mais antigo do que
    // aquilo com que o diálogo está para comparar.
    onCurrent?.(read);
    fill(merge.values);
    // Uma versão que só tem a mais o que foi salvo daqui não pede aviso nenhum.
    const nothingToTell =
      !isEmpty(own) &&
      merge.adopted.length === 0 &&
      merge.conflicts.length === 0 &&
      other === null &&
      closedNote(resource) === null;
    render(notice, ...(nothingToTell ? [] : describeMerge(merge)), other !== null && say(other));
    notice.hidden = nothingToTell;
  }

  /**
   * O que a versão vigente prova sobre o salvamento em dúvida.
   *
   * @param {Versioned<R>} read a versão vigente
   * @returns {{ answer: Versioned<R> } | { finding: import('../api/error-messages.js').ErrorText }}
   */
  function judge(read) {
    const { changes, etag: savedOver } = /** @type {NonNullable<typeof sent>} */ (sent);
    const current = editableOf(read.value);
    const superseded = read.etag !== savedOver;
    // Só é verdade em outra versão: o que foi enviado era diferente do que esta tinha.
    const applied = Object.entries(changes).every(([name, value]) => current[name] === value);
    if (read.etag !== etag) {
      adoptVersion(read, applied ? changes : {});
    }
    const nothingLeft = isEmpty(unsaved());
    if (applied) {
      return nothingLeft ? { answer: read } : { finding: SAVED_BEFORE_THIS };
    }
    if (superseded) {
      return { finding: nothingLeft ? NOTHING_LEFT_TO_SAVE : VERSION_CHANGED };
    }
    return { finding: nothingLeft ? UNDONE_SO_FAR : NOT_SAVED_SO_FAR };
  }

  const { dialog: opening } = openChangeDialog({
    page,
    title,
    fields: [notice, ...fields.map(({ group }) => group)],
    submitLabel: 'Salvar alterações',
    pageIsStale,
    initialFocus: fields[0].input,
    form: {
      ...form,
      validate(_values, { inDoubt }) {
        const problems = validate(typed());
        // Sem nome de campo de propósito: fala do formulário inteiro.
        return !inDoubt && isEmpty(problems) && isEmpty(unsaved()) ? { unchanged } : problems;
      },
    },
    async send(_values, { doubt }) {
      // Só o que a pessoa mudou: um campo deixado como estava não sobrescreve a mudança de ninguém.
      const changes = unsaved();
      if (doubt !== null && isEmpty(changes)) {
        // Nada a enviar, e um salvamento em dúvida: o que falta é saber dele.
        throw doubt;
      }
      const savedOver = etag;
      try {
        return await save(changes, savedOver);
      } catch (error) {
        if (isOutcomeUnknown(error)) {
          sent = { changes, etag: savedOver };
        }
        if (error instanceof ApiError && error.status === 412) {
          // Com um salvamento em dúvida, a leitura que o julga (`findOutcome`) vem em seguida, e
          // também é a que mostra a versão nova.
          if (sent === null) {
            adoptVersion(await readCurrent());
          }
        } else if (error instanceof ApiError) {
          onRefused?.(error);
        }
        throw error;
      }
    },
    findOutcome: async (_values, { signal }) => judge(await readCurrent({ signal })),
    unknownOutcome: SAVE_UNCONFIRMED,
    onDone(saved, { dialog }) {
      onSaved(saved);
      dialog.close();
    },
  });
  return opening;
}

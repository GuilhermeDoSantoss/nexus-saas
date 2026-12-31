/**
 * As duas maneiras de uma tela pedir uma alteração à API, uma vez para todas as telas: o botão de
 * um item de uma lista ({@link attempt}) e um formulário em um diálogo ({@link openChangeDialog}).
 *
 * Nenhuma das duas decide o que uma falha significa para a página. As listas de uma página mudam
 * umas às outras, e uma recusa pode ser notícia sobre a página inteira (a organização foi suspensa,
 * o projeto deixou de ser da pessoa). Por isso as duas entregam o resultado à página que as contém
 * (organization-page-host.js).
 */
import { describeError } from '../api/error-messages.js';
import { isAnnouncedSessionLoss } from '../api/problem.js';
import { isOutcomeUnknown, readRealState } from '../api/unknown-outcome.js';
import { isCancellation } from '../utils/cancellation.js';
import { el } from '../utils/dom.js';
import { runWhileBusy } from './busy-button.js';
import { openDialog } from './dialog.js';
import { bindForm } from './form.js';

/** @typedef {import('./organization-page-host.js').OrganizationPageHost} OrganizationPageHost */
/** @typedef {import('../api/error-messages.js').ErrorText} ErrorText */
/** @typedef {import('../api/problem.js').ApiError} ApiError */

/**
 * Executa a requisição que o botão de uma lista inicia e só informa a falha depois de liberar o
 * botão.
 *
 * A ordem importa para o teclado. Um botão ocupado fica desabilitado e perde o foco; ele o recebe
 * de volta ao ser liberado (busy-button.js). Informar uma falha lê as listas de novo, o que remove
 * o botão: feito com o botão ainda ocupado, o foco não estaria em lugar nenhum quando a lista fosse
 * redesenhada, e nada poderia devolvê-lo. Feito depois da liberação, a lista encontra o foco dentro
 * dela e o mantém ali (paged-list.js).
 *
 * @param {HTMLButtonElement} button o controle que foi acionado
 * @param {() => Promise<unknown>} request a alteração a enviar
 * @param {(error: unknown) => void} onFailure chamado com o que a requisição lançou
 * @returns {Promise<boolean>} true quando a requisição deu certo
 */
export async function attempt(button, request, onFailure) {
  /** @type {{ error: unknown } | null} */
  let failure = null;
  let succeeded = false;
  await runWhileBusy(button, async () => {
    try {
      await request();
      succeeded = true;
    } catch (error) {
      failure = { error };
    }
  });
  if (failure !== null) {
    onFailure(/** @type {{ error: unknown }} */ (failure).error);
  }
  return succeeded;
}

/** O que a requisição de um formulário resolve quando a página assumiu a recusa. */
const PAGE_LEFT = Symbol('the page has nothing left to show');

/**
 * Abre o diálogo de uma alteração feita por formulário: um papel novo, um convite novo, um projeto
 * novo.
 *
 * As regras são as mesmas para todos:
 *
 * - Com a requisição em andamento, o diálogo não pode ser deixado: Escape, um clique fora e o botão
 *   de fechar não fazem nada, e "Cancelar" fica desabilitado. A alteração não pode ser desfeita no
 *   caminho, e a resposta dela aparece neste diálogo e em mais nenhum lugar. Fechado nesse meio
 *   tempo, o diálogo levaria a resposta junto: a pessoa não saberia se a alteração foi feita, e
 *   algo mostrado só aqui (o link de um convite) nunca seria visto. A espera é limitada pelo prazo
 *   de toda requisição (http-client.js).
 * - Uma recusa libera o diálogo. O que foi digitado é mantido, o motivo aparece acima dos campos
 *   (form.js), e a pessoa corrige ou cancela.
 * - Uma alteração sem veredito não é enviada de novo. O diálogo lê o estado real (`findOutcome`):
 *   se ele mostra a alteração feita, o diálogo termina como em um sucesso; se não mostra, diz o que
 *   encontrou e oferece "Verificar de novo", que só lê. Repetir a alteração é decisão da pessoa,
 *   com a informação na frente.
 * - A dúvida dura até que se prove o resultado, por mais que a pessoa faça depois. Se ela envia de
 *   novo e é recusada, a recusa fala do segundo envio e nada diz do primeiro, que pode ser até o
 *   motivo dela (o limite do plano atingido pelo projeto que acabou de ser criado). Por isso o
 *   estado é lido outra vez, e a mensagem da dúvida continua na tela, com a recusa junto (form.js).
 * - A página é lida de novo quando o diálogo fecha depois de uma requisição que pode ter mudado
 *   algo, ou cuja recusa é notícia sobre o que está na tela: deu certo, outra pessoa chegou antes,
 *   o papel de quem age mudou, ou terminou sem veredito. Este diálogo nunca faz a página ser lida
 *   embaixo dele: o redesenho removeria o botão que o abriu, e o foco não teria para onde voltar.
 *   Uma sessão que terminou não mudou nada, e nada pode ser lido sem uma: essa recusa não marca
 *   nada como desatualizado.
 * - Uma recusa que encerra o que a página pode mostrar fecha o diálogo e não escreve nada nele: a
 *   página já desenhou esse estado, e a mesma notícia duas vezes, uma delas em um diálogo que está
 *   saindo, é ruído.
 * - Depois de um sucesso, o diálogo continua preso até `onDone` decidir o que vem: fecha o diálogo,
 *   mostra outra coisa nele ou sai da página.
 *
 * @template T
 * @param {object} options
 * @param {Pick<OrganizationPageHost, 'refresh' | 'leavesPage'>} options.page o que o diálogo pede à
 *   página em que foi aberto
 * @param {string} options.title do que o diálogo trata; inserido como texto
 * @param {Array<Node | null | false>} options.fields o que o formulário mostra acima dos dois
 *   botões
 * @param {string} options.submitLabel as palavras do botão que envia a alteração
 * @param {boolean} [options.pageIsStale] se já se sabe que a página mostra algo antigo: ela é então
 *   lida de novo quando o diálogo fecha, aconteça o que acontecer nele; false por padrão
 * @param {HTMLElement | null} [options.initialFocus] o controle que recebe o foco
 * @param {(values: FormData, options: { doubt: ApiError | null }) => Promise<T>} options.send envia
 *   a alteração. `doubt` é a falha do envio anterior que ainda está em dúvida, ou null: quem não
 *   tem nada novo a enviar a lança de novo, e o diálogo só verifica o que houve com aquele envio
 * @param {(values: FormData, options: { signal: AbortSignal }) => Promise<{ answer: T } | {
 *   finding: ErrorText | null }>} [options.findOutcome] lê o estado real depois de uma alteração
 *   sem veredito, sem alterar nada. Recebe os campos **como foram enviados**, que a pessoa pode ter
 *   editado desde então. Resolve com `answer`, o que `send` teria resolvido, quando o estado prova
 *   a alteração; senão com `finding`, o que dizer sobre o que foi lido, ou null para manter
 *   `unknownOutcome`. Sem ela, o diálogo só diz que não sabe
 * @param {ErrorText} [options.unknownOutcome] o que dizer quando o estado real não foi lido, ou a
 *   leitura não prova nada: o que pode ter acontecido e se repetir é seguro nesta operação
 * @param {(answer: T, controls: { dialog: import('./dialog.js').OpenDialog, submit:
 *   HTMLButtonElement }) => void} options.onDone chamado com o que `send` resolveu, ou com o que
 *   `findOutcome` encontrou, e com o diálogo e o seu botão de envio
 * @param {Pick<Parameters<typeof bindForm>[1], 'fieldsByCode' | 'fieldMessages' | 'messages'> & {
 *   validate?: (values: FormData, options: { inDoubt: boolean }) => Record<string, string> }}
 *   [options.form] as conferências e os textos do formulário (form.js). `inDoubt` diz se há um
 *   envio em dúvida: "nada mudou" não pode então impedir o envio, porque desfazer o que talvez
 *   tenha sido gravado é uma mudança
 * @returns {{ dialog: import('./dialog.js').OpenDialog, form: HTMLFormElement, submit:
 *   HTMLButtonElement }} o diálogo, o seu formulário e o seu botão de envio, para quem os altera
 *   com o diálogo aberto
 */
export function openChangeDialog({
  page,
  title,
  fields,
  submitLabel,
  pageIsStale = false,
  initialFocus = null,
  send,
  findOutcome,
  unknownOutcome,
  onDone,
  form: formOptions = {},
}) {
  const submit = /** @type {HTMLButtonElement} */ (
    el('button', { className: 'btn btn-primary', text: submitLabel, attrs: { type: 'submit' } })
  );
  const cancel = /** @type {HTMLButtonElement} */ (
    el('button', { className: 'btn btn-secondary', text: 'Cancelar', attrs: { type: 'button' } })
  );
  const form = /** @type {HTMLFormElement} */ (
    el('form', { className: 'nx-stack', attrs: { novalidate: true } }, [
      ...fields,
      el('div', { className: 'nx-form-actions' }, [submit, cancel]),
    ])
  );
  const dialog = openDialog({ title, content: [form], initialFocus });
  cancel.addEventListener('click', () => dialog.close());

  let stale = pageIsStale;
  dialog.closed.then(() => {
    if (stale) {
      page.refresh();
    }
  });

  /** Prende o diálogo enquanto uma requisição está em andamento, e o solta. */
  const hold = (held) => {
    dialog.setDismissible(!held);
    cancel.disabled = held;
  };

  /**
   * O último envio sem resposta: os campos enviados e a falha recebida. Nada do que vem depois o
   * apaga, só o fim do diálogo: um sucesso, uma prova na leitura, ou a pessoa que o fecha.
   */
  let inDoubt = /** @type {{ values: FormData, error: ApiError } | null} */ (null);
  /**
   * O que a última leitura do estado real mostrou; null quando não mostrou nada, ou não foi feita.
   */
  let finding = /** @type {ErrorText | null} */ (null);

  /**
   * O que dizer sobre o envio em dúvida, do mais preciso para o mais geral: o que a leitura
   * mostrou, o que a operação sabe sobre repetir, o texto comum. Null quando não há dúvida, e o
   * formulário usa os textos de sempre.
   */
  function describeDoubt() {
    if (inDoubt === null) {
      return null;
    }
    const text = finding ?? unknownOutcome ?? describeError(inDoubt.error);
    return {
      title: text.title,
      message: text.message,
      supportCode: inDoubt.error.correlationId,
      ...(findOutcome && { action: { label: 'Verificar de novo', run: readAgain } }),
    };
  }

  /**
   * Lê o estado real do envio em dúvida.
   *
   * A leitura falhar não muda o que se sabe: a dúvida continua, e a pessoa pode verificar de novo.
   * Só sai daqui o que encerra o diálogo: a página que não pode mais mostrar isto, ou que desistiu.
   *
   * @returns {Promise<{ answer: T } | null>} a resposta que a alteração teria, ou null se não
   *   provada
   */
  async function readOutcome() {
    const { values } = /** @type {{ values: FormData }} */ (inDoubt);
    finding = null;
    try {
      const outcome = await readRealState((signal) => findOutcome(values, { signal }));
      if ('answer' in outcome) {
        return outcome;
      }
      ({ finding } = outcome);
    } catch (error) {
      if (isCancellation(error) || page.leavesPage(error)) {
        throw error;
      }
    }
    return null;
  }

  /** Se uma falha encerra o assunto aqui: a página, ou quem desistiu, já respondeu por ela. */
  const endsHere = (error) =>
    isCancellation(error) || isAnnouncedSessionLoss(error) || page.leavesPage(error);

  /**
   * Envia a alteração uma única vez. Quando este envio, ou um anterior, está em dúvida, procura o
   * resultado no estado real antes de repassar a falha.
   */
  async function deliver(values) {
    try {
      return await send(values, { doubt: inDoubt?.error ?? null });
    } catch (error) {
      if (isOutcomeUnknown(error)) {
        inDoubt = { values, error };
      }
      if (inDoubt === null || !findOutcome || endsHere(error)) {
        throw error;
      }
      const confirmed = await readOutcome();
      if (confirmed === null) {
        throw error;
      }
      return confirmed.answer;
    }
  }

  /**
   * Verifica de novo, a pedido da pessoa: a mesma leitura, sem enviar nada. O envio fica
   * desabilitado enquanto ela corre, para a alteração não ser repetida no meio da verificação.
   */
  async function readAgain(button) {
    hold(true);
    submit.disabled = true;
    let confirmed;
    try {
      confirmed = await runWhileBusy(button, readOutcome);
    } catch (error) {
      hold(false);
      submit.disabled = false;
      if (!isCancellation(error)) {
        dialog.close();
      }
      return;
    }
    submit.disabled = false;
    if (confirmed) {
      clearErrors();
      finish(confirmed.answer);
      return;
    }
    hold(false);
    showError(/** @type {ErrorText} */ (describeDoubt()));
  }

  /** Termina como em um sucesso, tenha a prova vindo da resposta ou da leitura. */
  function finish(answer) {
    stale = true;
    onDone(answer, { dialog, submit });
  }

  const { clearErrors, showError } = bindForm(form, {
    ...formOptions,
    validate: (values) => formOptions.validate?.(values, { inDoubt: inDoubt !== null }) ?? {},
    standingDoubt: describeDoubt,
    async submit(values) {
      hold(true);
      try {
        return { answer: await deliver(values) };
      } catch (error) {
        const cancelled = isCancellation(error);
        if (!cancelled && page.leavesPage(error)) {
          dialog.close();
          return PAGE_LEFT;
        }
        hold(false);
        if (!cancelled && !isAnnouncedSessionLoss(error)) {
          stale = true;
        }
        throw error;
      }
    },
    onSuccess(outcome) {
      if (outcome === PAGE_LEFT) {
        return;
      }
      finish(/** @type {{ answer: T }} */ (outcome).answer);
    },
  });
  return { dialog, form, submit };
}

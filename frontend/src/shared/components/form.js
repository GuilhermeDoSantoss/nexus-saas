/**
 * Comportamento de um formulário que envia uma alteração à API.
 *
 * A tela declara os seus campos em HTML e diz o que enviar significa; o que todo formulário precisa
 * acertar está aqui, uma vez:
 *
 * - Um envio por vez. Um segundo Enter ou um segundo clique com a requisição em andamento é
 *   ignorado, e o botão mostra que está trabalhando. É isto que impede um clique duplo de criar
 *   dois projetos; onde a API oferece chave de idempotência, a tela envia uma também.
 * - O botão é liberado quando a requisição termina, qualquer que seja o resultado: uma falha nunca
 *   deixa o formulário travado.
 * - Uma recusa que nomeia campos marca esses campos: `aria-invalid`, uma mensagem ligada ao campo
 *   por `aria-describedby` e foco no primeiro deles, para o erro ser lido onde precisa ser
 *   corrigido. Uma recusa sobre o formulário inteiro aparece acima dos campos e é anunciada
 *   (`role="alert"`). O mesmo vale para a recusa que nomeia algo de que este formulário não tem
 *   campo: a validação da tela mostra ali a sua mensagem, e uma recusa da API mostra a descrição
 *   geral, porque os textos por campo ("preencha este campo") nada dizem longe do campo. De um
 *   jeito ou de outro a pessoa fica sabendo; mensagem que ninguém vê equivale a nenhuma.
 * - O que a pessoa digitou nunca é apagado por uma falha. Só a tela decide, no sucesso, se limpa o
 *   formulário.
 * - Um envio que ficou sem resposta continua em dúvida até que se prove o que houve com ele. O que
 *   vem depois não apaga essa mensagem: um campo a corrigir, um cancelamento ou a recusa de um
 *   segundo envio nada dizem sobre o primeiro. A recusa entra como uma linha a mais na mensagem da
 *   dúvida, e nunca no lugar dela; sozinha, ela diria "nada foi criado" a quem talvez já tenha o
 *   que criou.
 * - As mensagens são da interface (error-messages.js). O texto que a API escreveu e o valor que ela
 *   recusou nunca são mostrados.
 * - Uma sessão que terminou não é informada aqui quando a página inteira reage a ela
 *   (session-recovery.js): o formulário guarda o conteúdo para a pessoa enviar de novo. Em uma
 *   página que não acompanha a sessão, é o formulário que avisa, porque ninguém mais avisaria.
 *
 * Marcação esperada: um `<form novalidate>` cujos campos têm `name` igual ao nome que a API usa, e
 * um botão de envio. A mensagem de um campo é criada depois dele, dentro do pai do campo, e a do
 * formulário, no topo; o HTML não precisa de lugar reservado.
 *
 * A validação daqui é uma cortesia, nunca um controle: o backend valida de novo e é a única
 * autoridade.
 */
import { CircleAlert } from 'lucide';
import { describeError, describeFieldErrors } from '../api/error-messages.js';
import { ApiError, isAnnouncedSessionLoss } from '../api/problem.js';
import { isCancellation } from '../utils/cancellation.js';
import { el } from '../utils/dom.js';
import { setButtonBusy } from './busy-button.js';
import { icon } from './icon.js';

let sequence = 0;

/**
 * Uma mensagem sobre o formulário inteiro.
 *
 * @typedef {object} FormMessage
 * @property {string} title o que aconteceu, em poucas palavras
 * @property {string} message o que isso significa e o que a pessoa pode fazer
 * @property {string | null} [note] o que mais aconteceu, em uma linha própria: a recusa de um novo
 *   envio enquanto o anterior continua em dúvida
 * @property {string | null} [supportCode] identificador para informar ao suporte
 * @property {{ label: string, run: (button: HTMLButtonElement) => void }} [action] um passo a mais
 *   que a mensagem oferece, como um botão dentro dela
 */

/**
 * Liga um formulário.
 *
 * @param {HTMLFormElement} form o formulário, com `novalidate`
 * @param {object} options
 * @param {(values: FormData) => Promise<unknown>} options.submit envia a alteração; recebe os
 *   campos como estão no momento do envio
 * @param {(result: unknown) => void} [options.onSuccess] chamado com o que `submit` resolveu
 * @param {(values: FormData) => Record<string, string>} [options.validate] conferências feitas
 *   antes do envio, para uma resposta imediata: nome do campo para mensagem, vazio quando está tudo
 *   certo. Um nome que não é campo deste formulário tem a mensagem mostrada acima dos campos
 * @param {Record<string, { field: string, message: string }>} [options.fieldsByCode] para os
 *   códigos de erro que falam de um campo: qual campo, e o que dizer à pessoa
 * @param {Record<string, string>} [options.fieldMessages] o texto da tela para um campo recusado
 *   pela validação da API, no lugar do texto genérico da regra
 * @param {Record<string, { title: string, message: string }>} [options.messages] os textos da tela
 *   para erros sobre o formulário inteiro, por código
 * @param {() => (FormMessage | null)} [options.standingDoubt] o que dizer sobre o envio que ainda
 *   está em dúvida, ou null quando não há nenhum. É uma função, chamada só na hora de mostrar,
 *   porque o texto depende do que a leitura do estado encontrou depois da falha (change-dialog.js).
 *   Sem ela, um envio sem veredito recebe o texto comum e não é lembrado
 * @returns {{ clearErrors: () => void, showError: (description: FormMessage) => void }}
 *   `clearErrors` remove toda mensagem, para a tela que reaproveita o formulário (um diálogo aberto
 *   de novo); `showError` mostra uma mensagem sobre o formulário inteiro fora de um envio
 */
export function bindForm(
  form,
  {
    submit,
    onSuccess,
    validate,
    fieldsByCode,
    fieldMessages,
    messages,
    standingDoubt = () => null,
  },
) {
  sequence += 1;
  const formId = sequence;
  let submitting = false;
  /** @type {HTMLElement | null} */
  let formError = null;

  /** O controle de um campo, ou null quando o formulário não tem um com esse nome. */
  function control(name) {
    const found = form.elements.namedItem(name);
    // Um grupo de botões de opção responde como lista: o primeiro botão representa o grupo.
    const first = found instanceof RadioNodeList ? found[0] : found;
    return first instanceof HTMLElement ? first : null;
  }

  /** Identificador do elemento que guarda a mensagem de um campo. */
  const feedbackIdOf = (field) => `nx-form-${formId}-${field.getAttribute('name')}-error`;

  /** Marca um campo como inválido e liga a mensagem a ele. */
  function showFieldError(field, message) {
    const feedbackId = feedbackIdOf(field);
    let feedback = document.getElementById(feedbackId);
    if (!feedback) {
      feedback = el('div', { className: 'invalid-feedback', attrs: { id: feedbackId } });
      // O leitor de tela lê a mensagem quando o foco chega ao campo, como descrição dele. Um campo
      // que já tem o foco (o Enter foi pressionado nele) não é lido de novo: ali a mensagem precisa
      // anunciar a si mesma.
      if (document.activeElement === field) {
        feedback.setAttribute('role', 'alert');
      }
      field.parentElement?.append(feedback);
    }
    // Escrita como texto: a mensagem é da interface, e continua texto mesmo que isso mude.
    feedback.textContent = message;
    field.classList.add('is-invalid');
    field.setAttribute('aria-invalid', 'true');
    const described = (field.getAttribute('aria-describedby') ?? '').split(/\s+/).filter(Boolean);
    if (!described.includes(feedbackId)) {
      field.setAttribute('aria-describedby', [...described, feedbackId].join(' '));
    }
  }

  /** Remove a mensagem de um campo e mantém o texto de ajuda que já o descrevia. */
  function clearFieldError(field) {
    if (!field.classList.contains('is-invalid')) {
      return;
    }
    const feedbackId = feedbackIdOf(field);
    document.getElementById(feedbackId)?.remove();
    field.classList.remove('is-invalid');
    field.removeAttribute('aria-invalid');
    const described = (field.getAttribute('aria-describedby') ?? '')
      .split(/\s+/)
      .filter((id) => id && id !== feedbackId);
    if (described.length > 0) {
      field.setAttribute('aria-describedby', described.join(' '));
    } else {
      field.removeAttribute('aria-describedby');
    }
  }

  function clearFieldErrors() {
    for (const field of form.querySelectorAll('.is-invalid')) {
      clearFieldError(/** @type {HTMLElement} */ (field));
    }
  }

  function clearFormError() {
    formError?.remove();
    formError = null;
  }

  function clearErrors() {
    clearFieldErrors();
    clearFormError();
  }

  /**
   * O botão de uma mensagem que oferece um passo a mais, como verificar o estado de novo. Não envia
   * o formulário (`type="button"`), e quem executa recebe o botão para mostrá-lo ocupado.
   */
  function actionButton({ label, run }) {
    const button = /** @type {HTMLButtonElement} */ (
      el('button', {
        className: 'btn btn-sm btn-secondary',
        text: label,
        attrs: { type: 'button' },
      })
    );
    button.addEventListener('click', () => run(button));
    return button;
  }

  /**
   * Mostra uma mensagem sobre o formulário inteiro, acima dos campos.
   *
   * @param {FormMessage} description
   * @param {object} [options]
   * @param {boolean} [options.focus] se o foco vai até a mensagem. Não vai quando ela só volta para
   *   a tela e a pessoa está em outro lugar, como em um campo a corrigir; true por padrão
   */
  function showError(description, { focus = true } = {}) {
    clearFormError();
    formError = el(
      'div',
      { className: 'alert alert-danger nx-alert', attrs: { role: 'alert', tabindex: '-1' } },
      [
        icon(CircleAlert, { className: 'nx-alert__icon' }),
        el('div', { className: 'nx-alert__content' }, [
          // Tem a aparência do título do alerta sem ser um título: um erro dentro de um formulário
          // não é uma seção da página.
          el('p', { className: 'alert-heading', text: description.title }),
          el('p', { text: description.message }),
          description.note && el('p', { text: description.note }),
          description.supportCode &&
            el('p', { className: 'small' }, [
              'Código de suporte: ',
              el('span', { className: 'nx-code', text: description.supportCode }),
            ]),
          description.action && actionButton(description.action),
        ]),
      ],
    );
    form.prepend(formError);
    if (focus) {
      formError.focus();
    }
  }

  /**
   * Marca os campos dados e leva o foco ao primeiro.
   *
   * @param {Map<string, string> | Array<[string, string]>} entries nome do campo para mensagem
   * @returns {string[]} as mensagens dos nomes que não são campos deste formulário: quem chama
   *   precisa dizer algo acima dos campos, porque mensagem que ninguém vê equivale a nenhuma
   */
  function showFieldErrors(entries) {
    let first = null;
    const unplaced = [];
    for (const [name, message] of entries) {
      const field = control(name);
      if (!field) {
        unplaced.push(message);
        continue;
      }
      showFieldError(field, message);
      first ??= field;
    }
    first?.focus();
    return unplaced;
  }

  /** Mostra um envio que falhou onde a pessoa pode agir sobre ele. */
  function report(error) {
    const doubt = standingDoubt();
    // Cancelado, ou uma sessão que terminou e que a página já está anunciando: não é este
    // formulário que informa. A dúvida de um envio anterior, sim, continua a ser dele.
    if (isCancellation(error) || isAnnouncedSessionLoss(error)) {
      if (doubt !== null) {
        showError(doubt, { focus: false });
      }
      return;
    }
    const fields = describeFieldErrors(error, { fieldsByCode, fieldMessages });
    if (doubt !== null) {
      showError(withDoubt(error, doubt), { focus: fields.size === 0 });
      showFieldErrors(fields);
      return;
    }
    if (fields.size === 0 || showFieldErrors(fields).length > 0) {
      showError(describeError(error, { messages }));
    }
  }

  /**
   * A mensagem de uma falha enquanto há um envio em dúvida: quem fala é a dúvida.
   *
   * Da recusa de um envio posterior entra só o título. O texto dela foi escrito para um único
   * envio, e "nada foi criado" ou "nada foi alterado" seria lido como resposta sobre o anterior. O
   * código de suporte continua a ser o do envio em dúvida, que é o que alguém precisa procurar.
   *
   * @param {unknown} error a falha do envio que acabou de terminar
   * @param {FormMessage} doubt o que se sabe do envio em dúvida, que pode ser este mesmo
   * @returns {FormMessage}
   */
  function withDoubt(error, doubt) {
    const refused = error instanceof ApiError && !error.outcomeUnknown;
    return {
      ...doubt,
      note: refused
        ? `O novo pedido não foi aceito. Motivo: ${describeError(error, { messages }).title}.`
        : null,
    };
  }

  // Um campo em correção deixa de aparecer como errado; o backend o julga de novo no envio.
  form.addEventListener('input', (event) => {
    const name = event.target instanceof Element ? event.target.getAttribute('name') : null;
    const field = name ? control(name) : null;
    if (field) {
      clearFieldError(field);
    }
  });

  form.addEventListener('submit', async (event) => {
    event.preventDefault();
    if (submitting) {
      return;
    }
    clearFieldErrors();
    const values = new FormData(form);
    const doubt = standingDoubt();
    const problems = Object.entries(validate?.(values) ?? {});
    if (problems.length > 0) {
      // Nada foi enviado agora: a mensagem de um envio em dúvida, que está na tela, continua
      // valendo.
      if (doubt === null) {
        clearFormError();
      }
      const unplaced = showFieldErrors(problems);
      if (unplaced.length > 0) {
        const note = unplaced.join(' ');
        showError(
          doubt === null
            ? { title: 'Revise os dados informados', message: note }
            : { ...doubt, note },
        );
      }
      return;
    }
    // Sai também a mensagem de um envio em dúvida, com o seu "verificar de novo": durante o envio
    // não se verifica nada. Se ele não terminar em sucesso, ela volta (`report`).
    clearFormError();

    // O botão que foi usado, ou o padrão do formulário depois de um Enter em um campo. `elements`
    // lista também um botão posto fora do formulário e ligado a ele por `form=`, como os diálogos
    // fazem.
    const button =
      event.submitter instanceof HTMLButtonElement
        ? event.submitter
        : /** @type {HTMLButtonElement | undefined} */ (
            Array.from(form.elements).find(
              (control) => control instanceof HTMLButtonElement && control.type === 'submit',
            )
          );
    submitting = true;
    if (button) {
      setButtonBusy(button, true);
    }
    let result;
    try {
      result = await submit(values);
    } catch (error) {
      report(error);
      return;
    } finally {
      submitting = false;
      if (button) {
        setButtonBusy(button, false);
      }
    }
    onSuccess?.(result);
  });

  return { clearErrors, showError };
}

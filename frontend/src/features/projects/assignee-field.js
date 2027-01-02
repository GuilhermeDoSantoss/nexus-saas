/**
 * A escolha de quem faz uma tarefa, nos formulários que criam e editam uma.
 *
 * Saber quem pode ser escolhido exige duas leituras (project-people.js), e um formulário não pode
 * esperar por elas: ele abre na hora, com ninguém e com quem faz a tarefa hoje, e os outros chegam.
 * Quando não podem ser lidos, o formulário ainda funciona, mantém o responsável como está e diz por
 * que não há escolha a fazer; o resto da tarefa pode ser salvo.
 *
 * Quem faz a tarefa hoje continua entre as opções mesmo quando não poderia mais ser escolhido (o
 * responsável por uma tarefa terminada que virou leitor). Se saísse, o campo mostraria outro valor,
 * e salvar o título mudaria o responsável em silêncio.
 */
import { selectField, selectOption } from '../../shared/components/fields.js';
import { isResourceId } from '../../shared/utils/identifiers.js';

const READY_HELP =
  'Participantes deste projeto que podem receber tarefas. O papel de leitor não recebe.';
const LOADING_HELP = 'Carregando quem pode receber a tarefa.';
const UNAVAILABLE_HELP =
  'Não foi possível carregar quem pode receber a tarefa. O resto pode ser salvo: escolha o responsável depois.';

/**
 * Cria o campo.
 *
 * @param {object} options
 * @param {string} options.idPrefix o prefixo dos identificadores, único na página
 * @param {(identityId: string) => string} options.nameOf o nome por que uma pessoa é mostrada
 * @param {string} options.ownId o identificador da pessoa conectada, marcada como tal
 * @returns {{
 *   group: HTMLElement,
 *   input: HTMLSelectElement,
 *   read: () => string | null,
 *   show: (identityId: string | null) => void,
 *   describe: (identityId: string | null) => string,
 *   fill: (reading: Promise<Array<{ identityId: string }>>) => Promise<void>,
 * }} `read` e `show` trabalham com o identificador da pessoa, null para ninguém; `fill` oferece as
 *   pessoas que uma leitura traz, mantendo a escolhida, e falha com o que a leitura lançou depois
 *   de dizer no campo que não há escolha a fazer
 */
export function assigneeField({ idPrefix, nameOf, ownId }) {
  const { group, input } = selectField({
    idPrefix,
    name: 'assigneeId',
    label: 'Responsável',
    help: LOADING_HELP,
    choices: [],
  });
  const help = /** @type {HTMLElement} */ (group.querySelector('.form-text'));
  /** Todos os que já foram oferecidos, incluindo quem faz a tarefa hoje. */
  const offered = /** @type {Set<string>} */ (new Set());

  const describe = (identityId) =>
    identityId === null
      ? 'Sem responsável'
      : `${nameOf(identityId)}${identityId === ownId ? ' (você)' : ''}`;

  /** Escreve as opções, com uma delas escolhida. */
  function draw(chosen) {
    const people = Array.from(offered, (id) => ({ value: id, label: describe(id) })).sort((a, b) =>
      a.label.localeCompare(b.label, 'pt-BR'),
    );
    input.replaceChildren(
      ...[{ value: '', label: describe(null) }, ...people].map((choice) => selectOption(choice)),
    );
    input.value = chosen ?? '';
  }
  draw(null);

  const read = () => input.value || null;
  return {
    group,
    input,
    read,
    show(identityId) {
      if (identityId !== null) {
        offered.add(identityId);
      }
      draw(identityId);
    },
    describe,
    async fill(reading) {
      try {
        for (const { identityId } of await reading) {
          if (isResourceId(identityId)) {
            offered.add(identityId);
          }
        }
        draw(read());
        help.textContent = READY_HELP;
      } catch (error) {
        help.textContent = UNAVAILABLE_HELP;
        throw error;
      }
    },
  };
}

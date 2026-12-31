/**
 * O que se diz a quem criou um projeto ou uma tarefa e não recebeu a resposta.
 *
 * Estas duas criações não têm como ser repetidas com segurança: a API não recebe nelas uma chave de
 * idempotência (openapi/nexus-api.yaml), e nomes repetidos são aceitos. Enviar de novo depois de
 * uma resposta perdida cria um segundo projeto, ou uma segunda tarefa. Por isso a tela procura o
 * que pode ter sido criado antes de a pessoa decidir.
 *
 * A procura encontra um item com o mesmo nome; não prova que foi este pedido que o criou. O texto
 * conta o que foi encontrado, com a data e a hora, e quem decide é a pessoa. Um item antigo de
 * mesmo nome também não prova o contrário: o pedido pode estar terminando, e o texto diz isso, para
 * a pessoa não criar um segundo achando que o primeiro se perdeu.
 */
import { LARGEST_PAGE } from '../../shared/api/cursor-pager.js';
import { OUTCOME_UNKNOWN_TITLE } from '../../shared/api/error-messages.js';
import { itemsOf } from '../../shared/api/read-pages.js';
import { formatDateTime } from '../../shared/utils/dates.js';
import { normalizeName } from '../../shared/utils/names.js';

/** @typedef {import('../../shared/api/error-messages.js').ErrorText} ErrorText */

/** Quando nem a lista pôde ser lida. */
export const PROJECT_UNCONFIRMED = {
  title: OUTCOME_UNKNOWN_TITLE,
  message:
    'Não recebemos a confirmação do servidor: o projeto pode ter sido criado ou não. Verifique de novo antes de criar outra vez, para não ficar com dois projetos iguais.',
};

/** Quando nem a lista pôde ser lida. */
export const TASK_UNCONFIRMED = {
  title: OUTCOME_UNKNOWN_TITLE,
  message:
    'Não recebemos a confirmação do servidor: a tarefa pode ter sido criada ou não. Verifique de novo antes de criar outra vez, para não ficar com duas tarefas iguais.',
};

/** " em 30/12/2026 às 19:40", ou nada quando a resposta não trouxe uma data legível. */
const createdOn = (instant) => {
  const when = formatDateTime(instant);
  return when ? ` em ${when}` : '';
};

/**
 * Procura, entre os projetos mais recentes que a pessoa lê, um com o nome enviado.
 *
 * Só a primeira página é lida, com o maior tamanho que a API aceita: a lista vem do mais recente
 * para o mais antigo, e o que se procura foi criado há segundos.
 *
 * @param {(page: { cursor: null, limit: number }) => Promise<unknown>} readNewest lê a página
 * @param {string} name o nome enviado, já normalizado
 * @returns {Promise<{ finding: ErrorText }>}
 */
export async function findProjectNamed(readNewest, name) {
  const found = itemsOf(await readNewest({ cursor: null, limit: LARGEST_PAGE })).find(
    (project) => normalizeName(project?.name) === name,
  );
  return {
    finding: found
      ? {
          title: 'Já existe um projeto com este nome',
          message: `“${name}” foi criado${createdOn(found.createdAt)}. Se é o projeto que você acabou de pedir, ele foi salvo: feche esta janela. Se é um projeto mais antigo, o seu pedido ainda pode estar terminando: aguarde um instante e verifique de novo. Criar de novo faz outro projeto com o mesmo nome.`,
        }
      : {
          title: OUTCOME_UNKNOWN_TITLE,
          message:
            'O projeto ainda não aparece na lista, mas o pedido pode estar terminando. Aguarde um instante e verifique de novo antes de criar outra vez, para não ficar com dois projetos iguais.',
        },
  };
}

/**
 * Procura, entre as tarefas mais recentes do projeto, uma da própria pessoa com o título enviado.
 *
 * Diferente do projeto, a tarefa diz quem a criou: uma tarefa de outra pessoa com o mesmo título
 * não é a que se procura, e citá-la só confundiria.
 *
 * @param {(page: { cursor: null, limit: number }) => Promise<unknown>} readNewest lê a página
 * @param {{ title: string, ownId: string }} sought o título enviado, já normalizado, e o
 *   identificador da pessoa
 * @returns {Promise<{ finding: ErrorText }>}
 */
export async function findOwnTaskTitled(readNewest, { title, ownId }) {
  const found = itemsOf(await readNewest({ cursor: null, limit: LARGEST_PAGE })).find(
    (task) => task?.createdBy === ownId && normalizeName(task?.title) === title,
  );
  return {
    finding: found
      ? {
          title: 'Você já tem uma tarefa com este título',
          message: `“${title}” foi criada por você neste projeto${createdOn(found.createdAt)}. Se é a tarefa que você acabou de pedir, ela foi salva: feche esta janela. Se é uma tarefa mais antiga, o seu pedido ainda pode estar terminando: aguarde um instante e verifique de novo. Criar de novo faz outra tarefa com o mesmo título.`,
        }
      : {
          title: OUTCOME_UNKNOWN_TITLE,
          message:
            'A tarefa ainda não aparece no projeto, mas o pedido pode estar terminando. Aguarde um instante e verifique de novo antes de criar outra vez, para não ficar com duas tarefas iguais.',
        },
  };
}

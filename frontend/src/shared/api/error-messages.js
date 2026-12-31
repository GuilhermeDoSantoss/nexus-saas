/**
 * O que uma requisição que falhou significa para a pessoa, na língua dela.
 *
 * A API descreve cada falha para quem integra: um status, um `code` estável e um `detail` em inglês
 * (docs/api/ERROR_CATALOG.md). Nada disso é mostrado. Este módulo escolhe o texto só a partir de
 * `code` e `status`: os textos são da interface, escritos uma vez, e uma mensagem do servidor nunca
 * leva informação interna para a tela.
 *
 * As mensagens daqui são as que toda tela compartilha: transporte, sessão, permissão, limite de
 * requisições e indisponibilidade. A tela que sabe mais acrescenta os seus textos por código
 * (`messages`): "este projeto está arquivado" diz mais do que "não foi possível concluir a ação".
 *
 * Ordem da decisão; vale a primeira que servir:
 *
 *   1. uma alteração que terminou sem veredito: a pessoa precisa conferir antes de repetir, a menos
 *      que a tela a tenha enviado com uma chave de idempotência; nesse caso repetir é o jeito de
 *      descobrir;
 *   2. o texto da própria tela para o código;
 *   3. o texto comum para o código;
 *   4. o texto comum para o status;
 *   5. o texto do que ninguém esperava.
 */
import {
  ApiError,
  NETWORK_ERROR_CODE,
  TIMEOUT_ERROR_CODE,
  UNEXPECTED_RESPONSE_CODE,
} from './problem.js';

/**
 * @typedef {object} ErrorDescription
 * @property {string} title o que aconteceu, em poucas palavras
 * @property {string} message o que isso significa e o que a pessoa pode fazer
 * @property {string | null} supportCode identificador de correlação para informar ao suporte,
 *   quando a falha é das que o suporte investigaria
 * @property {boolean} retryable se faz sentido oferecer a mesma tentativa de novo
 */

/** @typedef {{ title: string, message: string }} ErrorText */

/**
 * Título de todo resultado desconhecido. Exportado porque cada operação explica a dúvida com as
 * suas palavras, e a pessoa deve reconhecer a mesma situação em qualquer tela.
 */
export const OUTCOME_UNKNOWN_TITLE = 'Não foi possível confirmar o resultado da operação';

/**
 * Uma alteração que terminou sem veredito (veja `ApiError.outcomeUnknown`). Não afirma que algo foi
 * gravado nem que nada foi: as duas coisas podem ter acontecido.
 */
const OUTCOME_UNKNOWN = {
  title: OUTCOME_UNKNOWN_TITLE,
  message:
    'Não recebemos a confirmação do servidor: a alteração pode ter sido salva ou não. Consulte a situação atual antes de tentar novamente.',
};

/** O que ninguém esperava. */
const UNEXPECTED = {
  title: 'Algo deu errado do nosso lado',
  message:
    'Tente novamente em instantes. Se o problema continuar, avise quem administra o serviço.',
};

/**
 * O mesmo, quando a falha tem código de suporte. Separado porque não são o mesmo pedido: pedir um
 * código que não está na tela deixaria a pessoa procurando por ele.
 */
const UNEXPECTED_WITH_SUPPORT_CODE =
  'Tente novamente em instantes. Se o problema continuar, informe o código de suporte a quem administra o serviço.';

/**
 * A mesma situação em uma criação enviada com chave de idempotência (idempotency.js). A API executa
 * esse pedido uma vez, não importa quantas vezes ele chegue; repetir é seguro e é também como a
 * pessoa descobre o resultado: a resposta da segunda tentativa é a da primeira. A condição está no
 * texto porque é ela que mantém a chave igual: conteúdo editado é outro pedido.
 */
const OUTCOME_UNKNOWN_SAFE_TO_REPEAT = {
  title: OUTCOME_UNKNOWN_TITLE,
  message:
    'Envie de novo, sem alterar os dados e sem sair desta página. O pedido leva uma chave que impede a duplicidade: se ele já foi atendido, nada é criado outra vez.',
};

/** @type {Record<string, ErrorText>} */
const BY_CODE = {
  [NETWORK_ERROR_CODE]: {
    title: 'Sem conexão com o servidor',
    message: 'Verifique sua conexão com a internet e tente novamente.',
  },
  [TIMEOUT_ERROR_CODE]: {
    title: 'O servidor demorou para responder',
    message: 'Tente novamente em instantes.',
  },
  [UNEXPECTED_RESPONSE_CODE]: UNEXPECTED,
  'request.validation_failed': {
    title: 'Revise os dados informados',
    message: 'Alguns campos precisam de correção antes de continuar.',
  },
  'auth.csrf_rejected': {
    title: 'Não foi possível validar o pedido',
    message: 'Atualize a página e tente novamente.',
  },
  // O papel de quem age mudou enquanto a requisição corria: nada foi aplicado. Qualquer alteração
  // de uma organização, dos seus membros ou dos seus convites pode receber esta resposta.
  'organization.membership_changed_concurrently': {
    title: 'Seu papel mudou durante a ação',
    message:
      'Nada foi alterado. Atualize a página para ver o que o seu papel permite agora e tente de novo.',
  },
  'tenant.suspended': {
    title: 'Organização suspensa',
    message:
      'Esta organização está suspensa e não aceita operações no momento. Quem a administra pode pedir a reativação à equipe que opera o Nexus.',
  },
};

/** @type {Record<number, ErrorText>} */
const BY_STATUS = {
  400: {
    title: 'Não foi possível processar o pedido',
    message: 'Confira os dados informados e tente novamente.',
  },
  401: {
    title: 'Sua sessão terminou',
    message: 'Entre novamente para continuar.',
  },
  403: {
    title: 'Você não tem permissão para isso',
    message:
      'Seu papel na organização não permite esta ação. Se precisar dela, fale com quem administra a organização.',
  },
  404: {
    title: 'Não encontramos este item',
    message: 'Ele pode ter sido removido, ou você não tem acesso a ele.',
  },
  // Um conflito tem muitas causas (uma duplicata, um limite atingido, um estado que não permite
  // mais a ação). O texto comum não afirma nenhuma; a tela diz a causa pelo código.
  409: {
    title: 'A ação não pôde ser concluída',
    message:
      'A situação atual deste item não permite a ação. Atualize a página para ver o estado mais recente.',
  },
  412: {
    title: 'Alguém alterou este item antes de você',
    message: 'Suas alterações não foram salvas. Veja a versão atual e aplique as mudanças de novo.',
  },
  413: {
    title: 'Conteúdo grande demais',
    message: 'O texto enviado passa do tamanho permitido. Reduza o conteúdo e tente novamente.',
  },
  422: {
    title: 'A ação não é permitida neste momento',
    message: 'Uma regra do produto impede esta alteração. Revise os dados e tente novamente.',
  },
  428: {
    title: 'Atualize a página',
    message:
      'Para salvar, precisamos da versão mais recente deste item. Atualize a página e tente novamente.',
  },
  429: {
    title: 'Muitas tentativas em pouco tempo',
    message: 'Aguarde alguns instantes e tente novamente.',
  },
  503: {
    title: 'Serviço temporariamente indisponível',
    message: 'Estamos com uma instabilidade. Tente novamente em instantes.',
  },
};

/**
 * Falhas depois das quais tentar a mesma coisa pode funcionar sem sair da página: as que terminam
 * sozinhas (falta de conexão, servidor ocupado, limite de requisições) e a sessão que terminou, que
 * a pessoa restaura entrando de novo em outra aba.
 */
const RETRYABLE_STATUS = new Set([0, 401, 429, 500, 502, 503, 504]);

/**
 * Lê uma entrada de uma tabela por uma chave que veio de uma resposta.
 *
 * Só contam as entradas da própria tabela. Uma leitura comum de propriedade responderia também
 * pelos nomes que todo objeto herda (`constructor`, `toString`), e um código ou um campo com um
 * nome desses poria uma função onde se espera um texto.
 *
 * @template T
 * @param {Record<string | number, T>} table a tabela de consulta
 * @param {unknown} key a chave, como foi recebida
 * @returns {T | undefined} a entrada, ou undefined quando a tabela não tem uma própria
 */
function entry(table, key) {
  return (typeof key === 'string' || typeof key === 'number') && Object.hasOwn(table, key)
    ? table[key]
    : undefined;
}

/**
 * Descreve uma falha para a pessoa.
 *
 * @param {unknown} error o que uma chamada da API lançou
 * @param {object} [options]
 * @param {Record<string, ErrorText>} [options.messages] os textos da própria tela, por `code`
 * @param {boolean} [options.safeToRepeat] true só quando a requisição que falhou levou uma chave de
 *   idempotência que a tela envia de novo com o mesmo conteúdo; uma alteração sem veredito é então
 *   descrita como segura de repetir
 * @param {ErrorText | null} [options.unknownOutcome] o texto da tela para uma alteração sem
 *   veredito, quando ela sabe o que a leitura do estado mostrou ou se repetir é seguro; prevalece
 *   sobre os textos daqui
 * @returns {ErrorDescription}
 */
export function describeError(
  error,
  { messages = {}, safeToRepeat = false, unknownOutcome = null } = {},
) {
  if (!(error instanceof ApiError)) {
    // Não é resposta da API: é um defeito da própria interface. Nada dele é mostrado.
    return { ...UNEXPECTED, supportCode: null, retryable: true };
  }
  if (error.outcomeUnknown) {
    return {
      ...(unknownOutcome ?? (safeToRepeat ? OUTCOME_UNKNOWN_SAFE_TO_REPEAT : OUTCOME_UNKNOWN)),
      supportCode: error.correlationId,
      retryable: safeToRepeat,
    };
  }
  const own = entry(messages, error.code);
  const text = own ?? entry(BY_CODE, error.code) ?? entry(BY_STATUS, error.status) ?? UNEXPECTED;
  // Só para o que o suporte consultaria: uma falha do serviço, ou uma resposta que ninguém
  // esperava. Uma recusa que a pessoa entende e sabe resolver não precisa de código.
  const supportCode = error.status >= 500 || text === UNEXPECTED ? error.correlationId : null;

  let { message } = text;
  if (error.status === 429 && !own) {
    // A espera é anunciada com o número do servidor, a menos que a tela tenha escrito o seu texto.
    message = rateLimitMessage(error);
  } else if (text === UNEXPECTED && supportCode) {
    message = UNEXPECTED_WITH_SUPPORT_CODE;
  }
  return {
    title: text.title,
    message,
    supportCode,
    retryable: RETRYABLE_STATUS.has(error.status) || text === UNEXPECTED,
  };
}

/**
 * A espera a anunciar depois de um limite de requisições, com o número que o servidor deu, quando
 * deu.
 *
 * @param {ApiError} error um `429`
 * @returns {string}
 */
function rateLimitMessage(error) {
  const seconds = error.retryAfterSeconds;
  if (seconds === null) {
    return BY_STATUS[429].message;
  }
  if (seconds < 60) {
    return `Aguarde ${seconds} ${seconds === 1 ? 'segundo' : 'segundos'} e tente novamente.`;
  }
  const minutes = Math.ceil(seconds / 60);
  return `Aguarde ${minutes} ${minutes === 1 ? 'minuto' : 'minutos'} e tente novamente.`;
}

/**
 * Regras de validação de campo que a API informa em `details[].code` (docs/api/ERROR_CATALOG.md,
 * seção 5), na língua da pessoa. `details[].message` é escrito para quem integra e não é mostrado.
 *
 * @type {Record<string, string>}
 */
const FIELD_RULES = {
  NotNull: 'Preencha este campo.',
  Size: 'O tamanho do texto está fora do permitido.',
  typeMismatch: 'O formato informado não é válido.',
};

const INVALID_FIELD = 'O valor informado não é válido.';

/**
 * Os erros de campo de uma requisição recusada, por nome de campo.
 *
 * Duas formas da API viram a mesma resposta aqui. Um corpo que falha na validação é um `400` com
 * `details`, uma entrada por campo rejeitado. Um valor que o domínio recusa é um `400` com código
 * próprio e sem campo (`project.invalid_name`); a tela diz a que campo esse código se refere.
 *
 * @param {unknown} error o que uma chamada da API lançou
 * @param {object} [options]
 * @param {Record<string, { field: string, message: string }>} [options.fieldsByCode] para os
 *   códigos que falam de um campo do formulário: qual campo, e o que dizer à pessoa
 * @param {Record<string, string>} [options.fieldMessages] o texto da própria tela para um campo, no
 *   lugar do texto genérico da regra
 * @returns {Map<string, string>} nome do campo para mensagem; vazio quando o erro não nomeia campo
 */
export function describeFieldErrors(error, { fieldsByCode = {}, fieldMessages = {} } = {}) {
  const fields = new Map();
  if (!(error instanceof ApiError)) {
    return fields;
  }
  const single = entry(fieldsByCode, error.code);
  if (single) {
    fields.set(single.field, single.message);
  }
  for (const detail of error.details) {
    const { field, code: rule } = /** @type {{ field?: unknown, code?: unknown }} */ (detail ?? {});
    if (typeof field !== 'string' || fields.has(field)) {
      continue;
    }
    fields.set(field, entry(fieldMessages, field) ?? entry(FIELD_RULES, rule) ?? INVALID_FIELD);
  }
  return fields;
}

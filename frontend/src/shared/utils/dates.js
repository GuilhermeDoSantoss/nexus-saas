/**
 * As datas da API, escritas para uma pessoa: instantes, e dias do calendário.
 *
 * A API envia todo instante em ISO 8601, em UTC (`2027-01-12T14:03:00Z`). Uma tela mostra o dia, no
 * idioma do produto e no fuso do navegador, que é onde a pessoa está: "12 de jan. de 2027". O
 * instante legível por máquina continua ao lado do texto, no atributo `datetime` de um elemento
 * `<time>`, e nada se perde por mostrar só o dia.
 *
 * O dia basta para o que já aconteceu. Para um limite pelo qual a pessoa se orienta (um convite é
 * aceito até um instante, e não até o fim de um dia), a hora também é escrita: "12 de jan. de 2027,
 * 11:03". Sem ela, a tela prometeria horas que o backend não dá.
 *
 * Um prazo de tarefa não é um instante. A API o envia como um dia do calendário (`2027-01-12`), sem
 * hora e sem fuso, e é o mesmo dia para todos. Lido como instante, seria a meia-noite em UTC, que
 * no Brasil ainda é a noite do dia anterior: a tela mostraria, e contaria como atraso, o dia
 * errado. As funções de um dia nunca passam por um instante.
 *
 * Um uso vai no sentido contrário: a pessoa pergunta pelo que aconteceu entre dois dias, e a API
 * recebe instantes. Nesse caso, um dia vira os instantes em que começa e termina onde a pessoa
 * está.
 *
 * O formatador é o do navegador (`Intl`), e não uma tabela de nomes de meses guardada aqui: ele
 * segue as convenções do idioma e não custa nenhuma dependência.
 */
import { el } from './dom.js';

const DAY = new Intl.DateTimeFormat('pt-BR', { dateStyle: 'medium' });
const DAY_AND_TIME = new Intl.DateTimeFormat('pt-BR', { dateStyle: 'medium', timeStyle: 'short' });

/** O instante que um texto da API nomeia, ou null quando não nomeia nenhum. */
function instantOf(value) {
  if (typeof value !== 'string') {
    return null;
  }
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? null : date;
}

/**
 * O dia de um instante, no idioma e no fuso da pessoa.
 *
 * @param {unknown} instant um instante ISO 8601, como a API o envia
 * @returns {string | null} o dia ("12 de jan. de 2027"), ou null quando o valor não é um instante:
 *   a tela então omite a data em vez de mostrar "Invalid Date"
 */
export function formatDate(instant) {
  const date = instantOf(instant);
  return date === null ? null : DAY.format(date);
}

/**
 * O dia e a hora de um instante, no idioma e no fuso da pessoa.
 *
 * @param {unknown} instant um instante ISO 8601, como a API o envia
 * @returns {string | null} o dia e a hora ("12 de jan. de 2027, 11:03"), ou null quando o valor não
 *   é um instante
 */
export function formatDateTime(instant) {
  const date = instantOf(instant);
  return date === null ? null : DAY_AND_TIME.format(date);
}

/**
 * Um elemento `<time>` para um instante: o dia como texto, o próprio instante em `datetime`.
 *
 * @param {unknown} instant um instante ISO 8601, como a API o envia
 * @param {object} [options]
 * @param {boolean} [options.withTime] true escreve a hora depois do dia, para um limite pelo qual a
 *   pessoa se orienta
 * @returns {HTMLElement | null} o elemento, ou null quando o valor não é um instante
 */
export function dateElement(instant, { withTime = false } = {}) {
  const text = withTime ? formatDateTime(instant) : formatDate(instant);
  return text === null
    ? null
    : el('time', { text, attrs: { datetime: /** @type {string} */ (instant) } });
}

/** Um dia do calendário como a API o escreve: quatro dígitos do ano, mês e dia. */
const CALENDAR_DAY = /^(\d{4})-(\d{2})-(\d{2})$/;

/**
 * O primeiro momento de um dia do calendário onde a pessoa está.
 *
 * Montado pelas partes, no fuso do navegador, e não pela leitura do texto, que daria a meia-noite
 * em UTC. Onde os relógios pulam a meia-noite (o início do horário de verão em alguns lugares), é a
 * primeira hora que o dia tem.
 *
 * @param {unknown} day o dia como a API o escreve, `AAAA-MM-DD`
 * @returns {Date | null} null quando o valor não nomeia um dia do calendário
 */
function startOf(day) {
  const parts = typeof day === 'string' ? CALENDAR_DAY.exec(day) : null;
  if (parts === null) {
    return null;
  }
  const [year, month, date] = parts.slice(1).map(Number);
  const local = new Date(year, month - 1, date);
  // Um dia que não existe (30 de fevereiro) viraria outro sem aviso.
  const exists =
    local.getFullYear() === year && local.getMonth() === month - 1 && local.getDate() === date;
  return exists ? local : null;
}

/**
 * Um dia do calendário como texto ("12 de jan. de 2027").
 *
 * @param {unknown} day o dia como a API o envia, `AAAA-MM-DD`
 * @returns {string | null} o dia, igual em todo fuso, ou null quando o valor não nomeia um dia do
 *   calendário
 */
export function formatCalendarDay(day) {
  const start = startOf(day);
  return start === null ? null : DAY.format(start);
}

/**
 * Os instantes entre os quais um dia passa onde a pessoa está: o primeiro momento dele, e o
 * primeiro do seguinte, que já não faz parte dele.
 *
 * O fim é o começo do dia seguinte, e não "24 horas depois": um dia em que os relógios mudam tem 23
 * ou 25.
 *
 * @param {unknown} day o dia, `AAAA-MM-DD`
 * @returns {{ start: string, end: string } | null} dois instantes ISO 8601 em UTC, como a API os
 *   recebe, ou null quando o valor não nomeia um dia do calendário
 */
export function calendarDayBounds(day) {
  const start = startOf(day);
  if (start === null) {
    return null;
  }
  const end = new Date(start.getFullYear(), start.getMonth(), start.getDate() + 1);
  return { start: start.toISOString(), end: end.toISOString() };
}

/**
 * Um elemento `<time>` para um dia do calendário.
 *
 * @param {unknown} day o dia como a API o envia, `AAAA-MM-DD`
 * @returns {HTMLElement | null} o elemento, ou null quando o valor não nomeia um dia
 */
export function calendarDayElement(day) {
  const text = formatCalendarDay(day);
  return text === null
    ? null
    : el('time', { text, attrs: { datetime: /** @type {string} */ (day) } });
}

/**
 * Hoje, onde a pessoa está, escrito como a API escreve um dia. Dois dias escritos assim se comparam
 * como texto na ordem do calendário.
 *
 * @param {Date} [now] o momento cujo dia se quer; por padrão, o atual
 * @returns {string} `AAAA-MM-DD`
 */
export function today(now = new Date()) {
  const pad = (number, length) => String(number).padStart(length, '0');
  return `${pad(now.getFullYear(), 4)}-${pad(now.getMonth() + 1, 2)}-${pad(now.getDate(), 2)}`;
}

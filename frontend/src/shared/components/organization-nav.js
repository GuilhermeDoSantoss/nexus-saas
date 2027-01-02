/**
 * A navegação entre as páginas de uma organização.
 *
 * Fica logo abaixo do cabeçalho de toda página que mostra uma organização, ou ao lado do conteúdo em
 * uma tela larga (layout.css), e responde "o que mais há aqui, e onde eu estou". Cada item é um link
 * de verdade para outra página (a interface é um documento por tela), e o da página na tela é marcado
 * com `aria-current="page"`, que é o que um leitor de tela anuncia e o que o estilo desenha.
 *
 * Os itens que a pessoa vê seguem o papel dela (permissions.js), e assim ninguém recebe o convite
 * para uma página que só pode recusá-lo. Isso é uma cortesia: o papel vem da lista de organizações
 * lida quando a página abriu, o backend julga toda requisição de novo, e uma página alcançada
 * digitando o endereço mostra a recusa como qualquer outra.
 *
 * Uma organização que não está ativa não tem navegação: nenhuma das páginas dela mostraria nada.
 */
import { CreditCard, FolderKanban, History, LayoutDashboard, Settings, UsersRound } from 'lucide';
import {
  auditAddress,
  membersAddress,
  overviewAddress,
  planAddress,
  projectsAddress,
  settingsAddress,
} from '../utils/app-routes.js';
import { el, render } from '../utils/dom.js';
import { canListMembers, canOpenSettings, canReadAudit } from '../utils/permissions.js';
import { icon } from './icon.js';

/**
 * As páginas de uma organização, na ordem em que aparecem.
 *
 * @type {Array<{
 *   key: string,
 *   label: string,
 *   iconNode: import('lucide').IconNode,
 *   address: (tenantId: string) => string,
 *   offered: (role: unknown) => boolean,
 * }>}
 */
const SECTIONS = [
  {
    key: 'overview',
    label: 'Visão geral',
    iconNode: LayoutDashboard,
    address: overviewAddress,
    offered: () => true,
  },
  // Todo papel lê projetos; quais deles cada um recebe é decisão do backend.
  {
    key: 'projects',
    label: 'Projetos',
    iconNode: FolderKanban,
    address: projectsAddress,
    offered: () => true,
  },
  {
    key: 'members',
    label: 'Membros',
    iconNode: UsersRound,
    address: membersAddress,
    offered: canListMembers,
  },
  // Todo papel lê o plano e o uso dele (`PLAN_READ_USAGE`); o que é restrito é contratar.
  { key: 'plan', label: 'Plano', iconNode: CreditCard, address: planAddress, offered: () => true },
  {
    key: 'audit',
    label: 'Auditoria',
    iconNode: History,
    address: auditAddress,
    offered: canReadAudit,
  },
  {
    key: 'settings',
    label: 'Configurações',
    iconNode: Settings,
    address: settingsAddress,
    offered: canOpenSettings,
  },
];

/** @typedef {'overview' | 'projects' | 'members' | 'plan' | 'audit' | 'settings'} OrganizationSection */

/**
 * Desenha a navegação de uma organização no lugar dela, ou esconde esse lugar quando não há aonde
 * ir.
 *
 * @param {HTMLElement} container o elemento `<nav>` da página, escondido no documento
 * @param {object} options
 * @param {import('../api/organizations-api.js').MyOrganization | null | undefined}
 *   options.organization a organização na tela, como o backend a listou para esta pessoa; ausente
 *   quando o endereço não nomeia nenhuma das dela
 * @param {OrganizationSection} options.current a página que está na tela
 * @returns {void}
 */
export function renderOrganizationNav(container, { organization, current }) {
  // Uma organização suspensa não aceita nenhuma operação: todas as páginas dela seriam uma recusa.
  if (!organization || organization.status !== 'ACTIVE') {
    render(container);
    container.hidden = true;
    // Diz ao estilo que o lugar não será ocupado. Sem isto, `hidden` também é como ele começa, e a
    // página não saberia se espera a navegação ou se não terá nenhuma.
    container.dataset.nxEmpty = '';
    return;
  }
  const sections = SECTIONS.filter((section) => section.offered(organization.role));
  render(
    container,
    el('div', { className: 'nx-container' }, [
      el(
        'ul',
        { className: 'nx-section-nav__list' },
        sections.map((section) =>
          el('li', {}, [
            el(
              'a',
              {
                className: 'nx-section-nav__link',
                attrs: {
                  href: section.address(organization.id),
                  'aria-current': section.key === current ? 'page' : null,
                },
              },
              [icon(section.iconNode), section.label],
            ),
          ]),
        ),
      ),
    ]),
  );
  container.hidden = false;
  delete container.dataset.nxEmpty;
  showCurrent(container);
  // De novo quando a fonte chega: a linha foi posicionada com as letras da fonte de reserva, e na
  // Inter os nomes têm outras larguras, que podem empurrar a página atual para fora da vista.
  // Pedido depois do primeiro posicionamento, porque é a medição dele que faz o navegador querer a
  // fonte. Se ela nunca chegar, a promessa ainda termina, e a linha já está onde deveria.
  document.fonts?.ready.then(() => showCurrent(container));
}

/**
 * Traz a página atual para a parte visível da linha, que rola de lado onde as seções não cabem: em
 * um celular, as últimas começam fora da vista, e a linha não diria onde a pessoa está.
 *
 * Só a linha se move. `scrollIntoView` também poderia mover a página.
 *
 * @param {HTMLElement} container a linha
 */
function showCurrent(container) {
  const current = container.querySelector('[aria-current="page"]');
  if (current) {
    const row = container.getBoundingClientRect();
    const link = current.getBoundingClientRect();
    // Do meio da linha ao meio do link; o navegador mantém o valor dentro da faixa.
    container.scrollLeft += link.left + link.width / 2 - (row.left + row.width / 2);
  }
}

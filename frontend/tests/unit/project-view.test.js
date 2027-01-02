/**
 * O que as telas de projetos compartilham: a situação de um projeto, como uma descrição é lida de
 * um formulário (a mesma normalização que a API aplica, para que um valor que só difere por espaços
 * nunca seja enviado como mudança), as conferências do nome e da descrição, e os textos das
 * recusas.
 */
import { describe, expect, it } from 'vitest';
import {
  DESCRIPTION_MAX_LENGTH,
  NAME_MAX_LENGTH,
  PROJECT_FIELDS_BY_CODE,
  PROJECT_MESSAGES,
  PROJECT_NOT_FOUND_CODE,
  descriptionProblem,
  nameProblem,
  normalizeDescription,
  statusBadge,
} from '../../src/features/projects/project-view.js';

describe('statusBadge', () => {
  it('writes an active project as Ativo, in the colour of success', () => {
    const badge = statusBadge('ACTIVE');

    expect(badge.textContent).toBe('Ativo');
    expect(badge.classList.contains('nx-badge--success')).toBe(true);
  });

  it('writes an archived project as Arquivado, in the neutral colour', () => {
    const badge = statusBadge('ARCHIVED');

    expect(badge.textContent).toBe('Arquivado');
    expect(badge.classList.contains('nx-badge--success')).toBe(false);
  });
});

describe('normalizeDescription', () => {
  it('keeps the line breaks and drops the blank around', () => {
    expect(normalizeDescription('  Primeira linha.\r\nSegunda linha.\r\n')).toBe(
      'Primeira linha.\nSegunda linha.',
    );
    expect(normalizeDescription('Uma.\rDuas.')).toBe('Uma.\nDuas.');
  });

  it.each(['', '   ', '\n\n', null, undefined])('reads %j as no description', (typed) => {
    expect(normalizeDescription(typed)).toBeNull();
  });

  it('composes characters', () => {
    expect(normalizeDescription('Descric\u0327a\u0303o')).toBe('Descrição');
  });
});

describe('nameProblem', () => {
  it('asks for a name when there is none', () => {
    expect(nameProblem('')).toBe('Informe o nome do projeto.');
  });

  it('accepts a name of the longest length and refuses one character more', () => {
    expect(nameProblem('a'.repeat(NAME_MAX_LENGTH))).toBeNull();
    expect(nameProblem('a'.repeat(NAME_MAX_LENGTH + 1))).toBe(
      'O nome pode ter até 150 caracteres.',
    );
  });

  it('counts characters as a person sees them, not the units that store them', () => {
    // Cada um destes ocupa duas unidades de um texto de JavaScript e é um caractere para a API.
    expect(nameProblem('😀'.repeat(NAME_MAX_LENGTH))).toBeNull();
  });
});

describe('descriptionProblem', () => {
  it('accepts no description', () => {
    expect(descriptionProblem(null)).toBeNull();
  });

  it('accepts the longest description and refuses one character more', () => {
    expect(descriptionProblem('a'.repeat(DESCRIPTION_MAX_LENGTH))).toBeNull();
    expect(descriptionProblem('a'.repeat(DESCRIPTION_MAX_LENGTH + 1))).toBe(
      'A descrição pode ter até 2000 caracteres.',
    );
  });
});

describe('the texts of the refusals', () => {
  it('ties each refused field to the field of the form that holds it', () => {
    expect(PROJECT_FIELDS_BY_CODE['project.invalid_name'].field).toBe('name');
    expect(PROJECT_FIELDS_BY_CODE['project.invalid_description'].field).toBe('description');
  });

  it('name, for a refusal the form could not foresee, the characters the API does not take', () => {
    // Os comprimentos são conferidos antes do envio: o que resta à API recusar é um caractere.
    expect(PROJECT_FIELDS_BY_CODE['project.invalid_name'].message).toContain(
      'sem caracteres de controle',
    );
    expect(PROJECT_FIELDS_BY_CODE['project.invalid_description'].message).toContain(
      'sem tabulações nem outros caracteres de controle',
    );
  });

  it('has a title and a message for every refusal a change to a project can get', () => {
    // Um projeto que não existe mais não está aqui de propósito: ele encerra a página que o mostra,
    // e ela desenha um estado próprio em vez de um aviso (project-page.js).
    expect(Object.keys(PROJECT_MESSAGES).sort()).toEqual([
      'authorization.permission_denied',
      'project.archived',
      'project.member_not_found',
      'project.version_mismatch',
    ]);
    expect(PROJECT_MESSAGES).not.toHaveProperty(PROJECT_NOT_FOUND_CODE);
    for (const { title, message } of Object.values(PROJECT_MESSAGES)) {
      expect(title.trim()).not.toBe('');
      expect(message.trim()).not.toBe('');
    }
  });

  it('never tells the person that a refused change was applied', () => {
    expect(PROJECT_MESSAGES['project.archived'].message).toContain('Nada foi alterado');
    expect(PROJECT_MESSAGES['project.version_mismatch'].message).toContain(
      'Nada do que você pediu foi aplicado',
    );
  });
});

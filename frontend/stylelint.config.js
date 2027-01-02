/**
 * Regras de Stylelint da interface: o conjunto padrão, mais as regras do projeto
 * (.junie/guidelines_frontend.md, seção 7).
 */
export default {
  extends: ['stylelint-config-standard'],
  rules: {
    // Sobrepor à força esconde um problema de cascata; as camadas em main.css tornam isso
    // desnecessário.
    'declaration-no-important': true,
    // Estilo por id prende uma regra a um elemento e pesa mais do que qualquer classe.
    'selector-max-id': 0,
    // As classes próprias são BEM com `nx-` (`nx-card__title--muted`); as do Bootstrap são
    // kebab-case simples.
    'selector-class-pattern': [
      '^[a-z][a-z0-9]*(-[a-z0-9]+)*(__[a-z0-9]+(-[a-z0-9]+)*)?(--[a-z0-9]+(-[a-z0-9]+)*)?$',
      { message: 'Use kebab-case, or BEM with the nx- prefix (block__element--modifier)' },
    ],
    // O `url()` em volta do @import mantém explícita a sintaxe layer() de main.css.
    'import-notation': 'url',
    // Uma ordem previsível das propriedades precisaria de um plugin; o agrupamento é revisto por
    // pessoas.
    'no-descending-specificity': null,
  },
  overrides: [
    {
      // O tema das páginas do provedor de identidade ajusta o HTML dele: as variáveis do PatternFly
      // têm maiúsculas no nome, e dois elementos só são alcançados pelo id.
      files: ['../infra/keycloak/themes/**/*.css'],
      rules: { 'custom-property-pattern': null, 'selector-max-id': 1 },
    },
  ],
};

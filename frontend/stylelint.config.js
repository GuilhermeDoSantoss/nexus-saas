/**
 * Stylelint rules of the interface: the standard set, plus the rules of the project
 * (.junie/guidelines_frontend.md, section 7).
 */
export default {
  extends: ['stylelint-config-standard'],
  rules: {
    // Overriding by force hides a cascade problem; the layers in main.css make it unnecessary.
    'declaration-no-important': true,
    // Styling by id ties a rule to one element and outweighs every class.
    'selector-max-id': 0,
    // Own classes are `nx-` BEM (`nx-card__title--muted`); Bootstrap classes are plain kebab-case.
    'selector-class-pattern': [
      '^[a-z][a-z0-9]*(-[a-z0-9]+)*(__[a-z0-9]+(-[a-z0-9]+)*)?(--[a-z0-9]+(-[a-z0-9]+)*)?$',
      { message: 'Use kebab-case, or BEM with the nx- prefix (block__element--modifier)' },
    ],
    // `url()` around @import keeps the layer() syntax of main.css explicit.
    'import-notation': 'url',
    // Properties in one predictable order would need a plugin; grouping is reviewed by people.
    'no-descending-specificity': null,
  },
};

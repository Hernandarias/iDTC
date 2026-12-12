export default {
  extends: ['stylelint-config-standard'],
  ignoreFiles: ['.nuxt/**', '.output/**', 'node_modules/**'],
  overrides: [
    { files: ['**/*.vue'], customSyntax: 'postcss-html' },
    {
      files: ['app/assets/css/tokens.css'],
      rules: { 'color-no-hex': null, 'function-disallowed-list': null },
    },
  ],
  rules: {
    'no-descending-specificity': null,
    'color-no-hex': true,
    'font-family-no-missing-generic-family-keyword': [
      true,
      { ignoreFontFamilies: ['Material Symbols Rounded', 'Landing Material Symbols'] },
    ],
    'function-disallowed-list': ['rgb', 'rgba', 'hsl', 'hsla'],
    'selector-pseudo-class-no-unknown': [true, { ignorePseudoClasses: ['deep', 'global', 'slotted'] }],
    'selector-class-pattern': '^[a-z][a-z0-9]*(?:[-_]+[a-z0-9]+)*$',
    'selector-id-pattern': '^(?:__nuxt|[a-z][a-z0-9]*(?:-[a-z0-9]+)*)$',
  },
}

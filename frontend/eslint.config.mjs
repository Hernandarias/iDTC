import simpleImportSort from 'eslint-plugin-simple-import-sort'

import withNuxt from './.nuxt/eslint.config.mjs'

export default withNuxt(
  {
    files: ['app/components/ai/AssistantMessage.vue'],
    //el único HTML dinámico de este componente procede del sanitizador de assistant-markdown
    rules: { 'vue/no-v-html': 'off' },
  },
  {
    files: ['app/pages/landing.vue'],
    //el manual es un archivo de la aplicación y el renderizador de Markdown descarta HTML crudo
    rules: { 'vue/no-v-html': 'off' },
  },
  {
    plugins: { 'simple-import-sort': simpleImportSort },
    rules: {
      curly: ['error', 'all'],
      'simple-import-sort/imports': 'error',
      'simple-import-sort/exports': 'error',
      'no-restricted-syntax': ['error', 'ConditionalExpression'],
      'vue/no-restricted-syntax': ['error', 'ConditionalExpression'],
      'vue/max-attributes-per-line': ['error', { singleline: 3, multiline: 1 }],
      'vue/html-indent': ['error', 2],
      'vue/html-self-closing': ['error', { html: { void: 'always', normal: 'always', component: 'always' } }],
      'vue/multiline-html-element-content-newline': 'error',
    },
  },
)

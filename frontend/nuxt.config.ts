import { appearanceDefaults } from './shared/appearance'

const apiProxyTarget = process.env.NUXT_API_PROXY_TARGET || 'http://127.0.0.1:8080'

export default defineNuxtConfig({
  sourcemap: {
    server: false,
    client: false,
  },

  vite: {
    optimizeDeps: {
      include: ['@vue/devtools-core', '@vue/devtools-kit'],
    },
  },

  modules: ['@nuxtjs/i18n', '@nuxt/eslint'],

  components: [{ path: '~/components', pathPrefix: false }],

  css: ['katex/dist/katex.min.css', '~/assets/css/main.css'],

  runtimeConfig: {
    public: {
      apiBaseUrl: '/api/v1',
      aiMaxFileBytes: 104857600,
      appearance: appearanceDefaults,
    },
  },

  nitro: {
    sourceMap: false,
    devProxy: {
      '/api/v1': {
        target: `${apiProxyTarget}/api/v1`,
        changeOrigin: true,
      },
    },
  },

  i18n: {
    defaultLocale: 'es-UY',
    strategy: 'prefix_except_default',
    locales: [
      {
        code: 'es-UY',
        name: 'Español',
        language: 'es-UY',
        file: 'es-UY.ts',
      },
      {
        code: 'en',
        name: 'English',
        language: 'en',
        file: 'en.ts',
      },
      {
        code: 'pt-BR',
        name: 'Português',
        language: 'pt-BR',
        file: 'pt-BR.ts',
      },
    ],
    detectBrowserLanguage: {
      useCookie: true,
      cookieKey: 'idtc_locale',
      redirectOn: 'root',
      fallbackLocale: 'es-UY',
    },
  },

  app: {
    head: {
      script: [{ src: '/theme.js', tagPosition: 'head' }],
      link: [
        {
          rel: 'icon',
          type: 'image/x-icon',
          href: '/favicon.ico',
        },
        {
          rel: 'icon',
          type: 'image/png',
          sizes: '64x64',
          href: '/favicon.png',
        },
        {
          rel: 'preconnect',
          href: 'https://fonts.googleapis.com',
        },
        {
          rel: 'preconnect',
          href: 'https://fonts.gstatic.com',
          crossorigin: 'anonymous',
        },
        {
          rel: 'stylesheet',
          href: 'https://fonts.googleapis.com/css2?family=Nunito:wght@400;500;600;700;800;900&family=Material+Symbols+Rounded:opsz,wght,FILL,GRAD@24,400,0,0&display=swap',
        },
      ],
    },
  },
})

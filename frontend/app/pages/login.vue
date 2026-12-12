<script setup lang="ts">
import type { ApiErrorBody } from '~/types/auth'

definePageMeta({ middleware: 'guest' })

const { t, te } = useI18n()
const auth = useAuth()
const localePath = useLocalePath()
const route = useRoute()
const form = reactive({ email: '', password: '' })
const pending = ref(false)
const showPassword = ref(false)
const errorMessage = ref('')
const passwordInputType = computed(() => {
  if (showPassword.value) {
    return 'text'
  }
  return 'password'
})
const passwordToggleLabelKey = computed(() => {
  if (showPassword.value) {
    return 'auth.login.hidePassword'
  }
  return 'auth.login.showPassword'
})
const passwordToggleIcon = computed(() => {
  if (showPassword.value) {
    return 'visibility_off'
  }
  return 'visibility'
})
const submitLabelKey = computed(() => {
  if (pending.value) {
    return 'auth.login.submitting'
  }
  return 'auth.login.submit'
})

useHead({
  title: computed(() => `${t('auth.login.pageTitle')} · ${t('common.appName')}`),
  meta: [{ name: 'description', content: computed(() => t('auth.login.description')) }],
})

function translatedError(error: unknown): string {
  const body =
    (error as { data?: ApiErrorBody }).data ||
    (error as { response?: { _data?: ApiErrorBody } }).response?._data
  let key = 'errors.generic'
  if (body?.code) {
    key = `errors.${body.code}`
  }
  if (te(key)) {
    return t(key)
  }
  return t('errors.generic')
}

async function handleLogin(): Promise<void> {
  pending.value = true
  errorMessage.value = ''

  try {
    const user = await auth.login(form.email, form.password)
    let requestedPath: string | null = null
    if (typeof route.query.redirect === 'string') {
      requestedPath = route.query.redirect
    }
    let destination = requestedPath
    if (!destination) {
      destination = localePath('/')
      if (user.role === 'ADMIN') {
        destination = localePath('/admin/users')
      }
    }
    await navigateTo(destination, { replace: true })
  } catch (error) {
    errorMessage.value = translatedError(error)
  } finally {
    pending.value = false
  }
}
</script>

<template>
  <main class="login-page">
    <div class="login-tools">
      <LanguageSwitcher />
      <ThemeToggle />
    </div>

    <section
      class="login-card"
      aria-labelledby="login-title"
    >
      <header class="login-brand">
        <strong class="idtc-wordmark">{{ $t('common.appName') }}</strong>
      </header>

      <div class="login-heading">
        <span class="eyebrow">{{ $t('auth.login.eyebrow') }}</span>
        <h1 id="login-title">{{ $t('auth.login.title') }}</h1>
        <p>{{ $t('auth.login.description') }}</p>
      </div>

      <form
        class="form-stack"
        @submit.prevent="handleLogin"
      >
        <label class="field">
          <span>{{ $t('auth.login.email') }}</span>
          <input
            v-model.trim="form.email"
            class="input"
            type="email"
            autocomplete="username"
            :placeholder="$t('auth.login.emailPlaceholder')"
            required
          />
        </label>

        <label class="field">
          <span>{{ $t('auth.login.password') }}</span>
          <span class="password-control">
            <input
              v-model="form.password"
              class="input"
              :type="passwordInputType"
              autocomplete="current-password"
              required
            />
            <button
              class="password-toggle"
              type="button"
              :aria-label="$t(passwordToggleLabelKey)"
              @click="showPassword = !showPassword"
            >
              <span
                class="material-symbols-rounded"
                aria-hidden="true"
              >
                {{ passwordToggleIcon }}
              </span>
            </button>
          </span>
        </label>

        <p
          v-if="errorMessage"
          class="form-error"
          role="alert"
        >
          {{ errorMessage }}
        </p>

        <button
          class="primary-btn"
          type="submit"
          :disabled="pending"
        >
          <span
            v-if="pending"
            class="spinner"
            aria-hidden="true"
          />
          {{ $t(submitLabelKey) }}
        </button>
      </form>
    </section>
  </main>
</template>

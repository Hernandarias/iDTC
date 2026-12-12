<script setup lang="ts">
import type { ApiErrorBody } from '~/types/auth'
import { isValidPassword, PASSWORD_MAX_LENGTH, PASSWORD_MIN_LENGTH } from '~/utils/password'

const auth = useAuth()
const api = useApi()
const localePath = useLocalePath()
const route = useRoute()
const { t, te } = useI18n()
const settingsOpen = ref(false)
const contactOpen = ref(false)
const mobileNavOpen = ref(false)
const passwordFormOpen = ref(false)
const passwordPending = ref(false)
const passwordError = ref('')
const successMessage = ref('')
const hydrated = ref(false)
const passwordForm = reactive({ currentPassword: '', newPassword: '', confirmPassword: '' })
const settingsIcon = computed(() => {
  if (settingsOpen.value) {
    return 'expand_more'
  }
  return 'settings'
})

function openPasswordForm(): void {
  settingsOpen.value = false
  mobileNavOpen.value = false
  passwordForm.currentPassword = ''
  passwordForm.newPassword = ''
  passwordForm.confirmPassword = ''
  passwordError.value = ''
  passwordFormOpen.value = true
}

function openContact(): void {
  settingsOpen.value = false
  mobileNavOpen.value = false
  contactOpen.value = true
}

async function changePassword(): Promise<void> {
  passwordError.value = ''
  if (!isValidPassword(passwordForm.newPassword)) {
    passwordError.value = t('common.passwordRules')
    return
  }
  if (passwordForm.newPassword !== passwordForm.confirmPassword) {
    passwordError.value = t('admin.account.passwordMismatch')
    return
  }

  passwordPending.value = true
  try {
    await api.request('/me/password', {
      method: 'PUT',
      body: {
        currentPassword: passwordForm.currentPassword,
        newPassword: passwordForm.newPassword,
      },
    })
    if (auth.user.value) {
      await auth.login(auth.user.value.email, passwordForm.newPassword)
    }
    passwordFormOpen.value = false
    showSuccess(t('admin.account.passwordChanged'))
  } catch (error) {
    passwordError.value = translatedError(error)
  } finally {
    passwordPending.value = false
  }
}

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

function showSuccess(message: string): void {
  successMessage.value = message
  window.setTimeout(() => {
    if (successMessage.value === message) {
      successMessage.value = ''
    }
  }, 3500)
}

watch(
  () => route.fullPath,
  () => {
    mobileNavOpen.value = false
    settingsOpen.value = false
  },
)

onMounted(() => {
  hydrated.value = true
})
</script>

<template>
  <div class="admin-shell">
    <header class="admin-mobile-topbar">
      <NuxtLink
        class="admin-mobile-brand"
        :to="localePath('/admin/users')"
      >
        <strong class="idtc-wordmark">{{ $t('common.appName') }}</strong>
      </NuxtLink>
      <button
        class="admin-mobile-menu"
        type="button"
        :aria-label="$t('admin.nav.openNavigation')"
        :aria-expanded="mobileNavOpen"
        @click="mobileNavOpen = !mobileNavOpen"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          menu
        </span>
      </button>
    </header>

    <button
      v-if="mobileNavOpen"
      class="admin-mobile-backdrop"
      type="button"
      :aria-label="$t('common.close')"
      @click="mobileNavOpen = false"
    />

    <aside
      class="admin-sidebar"
      :class="{ 'is-mobile-open': mobileNavOpen }"
    >
      <div class="admin-drawer-head">
        <NuxtLink
          class="admin-brand"
          :to="localePath('/admin/users')"
        >
          <div class="admin-brand-copy">
            <strong class="idtc-wordmark">{{ $t('common.appName') }}</strong>
            <span>{{ $t('common.administration') }}</span>
          </div>
        </NuxtLink>
        <button
          class="admin-drawer-close"
          type="button"
          :aria-label="$t('common.close')"
          @click="mobileNavOpen = false"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            close
          </span>
        </button>
      </div>

      <nav
        class="admin-nav"
        :aria-label="$t('common.administration')"
      >
        <NuxtLink
          class="admin-nav-link"
          :class="{ 'is-active': route.path.includes('/admin/users') }"
          :to="localePath('/admin/users')"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            group
          </span>
          {{ $t('admin.nav.users') }}
        </NuxtLink>
        <NuxtLink
          class="admin-nav-link"
          :class="{ 'is-active': route.path.includes('/admin/forms') }"
          :to="localePath('/admin/forms')"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            dashboard_customize
          </span>
          {{ $t('admin.nav.forms') }}
        </NuxtLink>
        <NuxtLink
          class="admin-nav-link"
          :class="{ 'is-active': route.path.includes('/admin/ai-sources') }"
          :to="localePath('/admin/ai-sources')"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            auto_awesome_motion
          </span>
          {{ $t('admin.nav.aiSources') }}
        </NuxtLink>
        <NuxtLink
          class="admin-nav-link"
          :class="{ 'is-active': route.path.includes('/admin/ai-settings') }"
          :to="localePath('/admin/ai-settings')"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            tune
          </span>
          {{ $t('admin.nav.aiSettings') }}
        </NuxtLink>
      </nav>

      <div class="sidebar-account">
        <Transition name="settings-popover">
          <section
            v-if="settingsOpen"
            class="account-menu"
            :aria-label="$t('admin.account.title')"
          >
            <header>
              <span
                class="material-symbols-rounded"
                aria-hidden="true"
              >
                manage_accounts
              </span>
              <strong>{{ $t('admin.account.settings') }}</strong>
            </header>
            <div class="account-preferences">
              <LanguageSwitcher />
              <ThemeToggle />
            </div>
            <button
              class="account-menu-action"
              type="button"
              @click="openPasswordForm"
            >
              <span
                class="material-symbols-rounded"
                aria-hidden="true"
              >
                password
              </span>
              {{ $t('admin.account.changePassword') }}
            </button>
            <button
              class="account-menu-action"
              type="button"
              @click="openContact"
            >
              <span
                class="material-symbols-rounded"
                aria-hidden="true"
              >
                mail
              </span>
              {{ $t('contact.title') }}
            </button>
            <button
              class="account-menu-action danger"
              type="button"
              @click="auth.logout()"
            >
              <span
                class="material-symbols-rounded"
                aria-hidden="true"
              >
                logout
              </span>
              {{ $t('common.logout') }}
            </button>
          </section>
        </Transition>
        <button
          class="admin-profile"
          type="button"
          :aria-expanded="settingsOpen"
          :title="$t('common.settings')"
          @click="settingsOpen = !settingsOpen"
        >
          <span
            v-if="hydrated"
            class="profile-avatar"
          >
            {{ auth.user.value?.firstName?.charAt(0) }}{{ auth.user.value?.lastName?.charAt(0) }}
          </span>
          <span v-if="hydrated">
            <strong>{{ auth.user.value?.firstName }} {{ auth.user.value?.lastName }}</strong>
            <small>{{ auth.user.value?.email }}</small>
          </span>
          <span
            class="material-symbols-rounded profile-chevron"
            aria-hidden="true"
          >
            {{ settingsIcon }}
          </span>
        </button>
      </div>
    </aside>

    <main class="admin-main">
      <slot />
    </main>

    <ContactDialog
      :open="contactOpen"
      @close="contactOpen = false"
    />

    <AppDialog
      :open="passwordFormOpen"
      size="small"
      form
      :eyebrow="$t('common.account')"
      :title="$t('admin.account.passwordTitle')"
      :description="$t('admin.account.passwordDescription')"
      :close-disabled="passwordPending"
      @close="passwordFormOpen = false"
      @submit="changePassword"
    >
      <div class="password-form">
        <label class="field">
          <span>{{ $t('admin.account.currentPassword') }}</span>
          <input
            v-model="passwordForm.currentPassword"
            class="input"
            type="password"
            autocomplete="current-password"
            required
          />
        </label>
        <label class="field">
          <span>{{ $t('admin.account.newPassword') }}</span>
          <input
            v-model="passwordForm.newPassword"
            class="input"
            type="password"
            autocomplete="new-password"
            :minlength="PASSWORD_MIN_LENGTH"
            :maxlength="PASSWORD_MAX_LENGTH"
            required
          />
          <small class="field-hint">{{ $t('common.passwordRules') }}</small>
        </label>
        <label class="field">
          <span>{{ $t('admin.account.confirmPassword') }}</span>
          <input
            v-model="passwordForm.confirmPassword"
            class="input"
            type="password"
            autocomplete="new-password"
            :minlength="PASSWORD_MIN_LENGTH"
            :maxlength="PASSWORD_MAX_LENGTH"
            required
          />
        </label>
        <p
          v-if="passwordError"
          class="form-error"
          role="alert"
        >
          {{ passwordError }}
        </p>
      </div>
      <template #footer>
        <button
          class="secondary-btn"
          type="button"
          @click="passwordFormOpen = false"
        >
          {{ $t('common.cancel') }}
        </button>
        <button
          class="primary-btn"
          type="submit"
          :disabled="passwordPending"
        >
          <span
            v-if="passwordPending"
            class="spinner"
          />
          {{ $t('common.save') }}
        </button>
      </template>
    </AppDialog>

    <Transition name="toast">
      <p
        v-if="successMessage"
        class="success-toast"
        role="status"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          check_circle
        </span>
        {{ successMessage }}
      </p>
    </Transition>
  </div>
</template>

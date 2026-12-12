<script setup lang="ts">
import type { ApiErrorBody } from '~/types/auth'
import { isValidPassword, PASSWORD_MAX_LENGTH, PASSWORD_MIN_LENGTH } from '~/utils/password'

const auth = useAuth()
const api = useApi()
const localePath = useLocalePath()
const route = useRoute()
const { t } = useI18n()
const accountOpen = ref(false)
const contactOpen = ref(false)
const mobileNavOpen = ref(false)
const passwordOpen = ref(false)
const passwordPending = ref(false)
const passwordError = ref('')
const hydrated = ref(false)
const passwordForm = reactive({ currentPassword: '', newPassword: '', confirmPassword: '' })
const assistantOpen = ref(false)
const assistant = provideTeacherAssistant()
const zotero = useZoteroImporter()
provideResourceImportProviders([zotero.provider])

const assistantContext = computed(() => assistant.registration.value?.academicContext.value)
watch(assistant.launchRequest, () => {
  assistantOpen.value = true
})

const beforeAssistantQuery = computed(() => assistant.registration.value?.beforeQuery)

const initials = computed(() => {
  const first = auth.user.value?.firstName?.[0] || ''
  const last = auth.user.value?.lastName?.[0] || ''
  return `${first}${last}`.toUpperCase()
})

const mobileMenuIcon = computed(() => {
  if (mobileNavOpen.value) {
    return 'close'
  }
  return 'menu'
})

const accountIcon = computed(() => {
  if (accountOpen.value) {
    return 'expand_less'
  }
  return 'expand_more'
})

const teachingActive = computed(() => {
  if (route.path.includes('/teacher/plannings')) {
    return true
  }
  return route.path.includes('/teacher/developments')
})

onMounted(() => {
  hydrated.value = true
})

watch(
  () => route.fullPath,
  () => {
    assistantOpen.value = false
  },
)

function openPassword(): void {
  accountOpen.value = false
  passwordError.value = ''
  passwordForm.currentPassword = ''
  passwordForm.newPassword = ''
  passwordForm.confirmPassword = ''
  passwordOpen.value = true
}

function openContact(): void {
  accountOpen.value = false
  contactOpen.value = true
}

async function changePassword(): Promise<void> {
  passwordError.value = ''
  if (!isValidPassword(passwordForm.newPassword)) {
    passwordError.value = t('common.passwordRules')
    return
  }
  if (passwordForm.newPassword !== passwordForm.confirmPassword) {
    passwordError.value = t('programs.teacher.layout.passwordMismatch')
    return
  }
  passwordPending.value = true
  try {
    await api.request('/me/password', {
      method: 'PUT',
      body: { currentPassword: passwordForm.currentPassword, newPassword: passwordForm.newPassword },
    })
    if (auth.user.value?.email) {
      await auth.login(auth.user.value.email, passwordForm.newPassword)
    }
    passwordOpen.value = false
  } catch (error) {
    const body = (error as { data?: ApiErrorBody }).data
    if (body?.code) {
      passwordError.value = t(`errors.${body.code}`)
    } else {
      passwordError.value = t('programs.teacher.layout.passwordError')
    }
  } finally {
    passwordPending.value = false
  }
}
</script>

<template>
  <div class="teacher-app-shell">
    <header class="teacher-topbar">
      <div class="teacher-topbar-left">
        <NuxtLink
          class="brand"
          :to="localePath('/teacher/programs')"
        >
          <span class="teacher-brand-copy">
            <strong class="idtc-wordmark">{{ $t('common.appName') }}</strong>
          </span>
        </NuxtLink>
      </div>

      <nav
        class="teacher-top-nav"
        :class="{ open: mobileNavOpen }"
        :aria-label="$t('programs.teacher.layout.navigation')"
      >
        <NuxtLink
          :class="{ active: route.path.includes('/teacher/programs') }"
          :to="localePath('/teacher/programs')"
          @click="mobileNavOpen = false"
        >
          <span class="material-symbols-rounded">library_books</span>
          {{ $t('programs.teacher.layout.programs') }}
        </NuxtLink>
        <NuxtLink
          :class="{ active: teachingActive }"
          :to="localePath('/teacher/plannings')"
          @click="mobileNavOpen = false"
        >
          <span class="material-symbols-rounded">event_note</span>
          {{ $t('deliveries.navigation') }}
        </NuxtLink>
      </nav>

      <div class="teacher-account">
        <button
          class="teacher-mobile-menu"
          type="button"
          :aria-expanded="mobileNavOpen"
          :aria-label="$t('programs.teacher.layout.openNavigation')"
          @click="mobileNavOpen = !mobileNavOpen"
        >
          <span class="material-symbols-rounded">{{ mobileMenuIcon }}</span>
        </button>
        <button
          class="teacher-user-chip"
          type="button"
          :aria-expanded="accountOpen"
          :title="$t('common.settings')"
          @click="accountOpen = !accountOpen"
        >
          <span
            v-if="hydrated"
            class="profile-avatar"
          >
            {{ initials }}
          </span>
          <span
            v-if="hydrated"
            class="user-meta"
          >
            <strong>{{ auth.user.value?.firstName }} {{ auth.user.value?.lastName }}</strong>
            <small>{{ $t('programs.teacher.layout.role') }}</small>
          </span>
          <span
            class="material-symbols-rounded profile-chevron"
            aria-hidden="true"
          >
            {{ accountIcon }}
          </span>
        </button>

        <Transition name="settings-popover">
          <div
            v-if="accountOpen"
            class="teacher-user-menu"
          >
            <div class="account-preferences">
              <LanguageSwitcher />
              <ThemeToggle />
            </div>
            <button
              type="button"
              @click="openPassword"
            >
              <span class="material-symbols-rounded">key</span>
              {{ $t('programs.teacher.layout.changePassword') }}
            </button>
            <NuxtLink
              :to="localePath('/landing')"
              @click="accountOpen = false"
            >
              <span
                class="material-symbols-rounded"
                aria-hidden="true"
              >
                help
              </span>
              {{ $t('landing.help') }}
            </NuxtLink>
            <button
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
              class="danger"
              type="button"
              @click="auth.logout()"
            >
              <span class="material-symbols-rounded">logout</span>
              {{ $t('common.logout') }}
            </button>
          </div>
        </Transition>
      </div>
    </header>

    <main class="teacher-content">
      <slot />
    </main>
    <ZoteroImportDialog
      :request="zotero.request.value"
      @finish="zotero.finish"
    />
    <ContactDialog
      :open="contactOpen"
      @close="contactOpen = false"
    />

    <button
      class="teacher-assistant-launcher"
      type="button"
      :title="$t('ai.assistant.open')"
      :aria-label="$t('ai.assistant.open')"
      @click="assistantOpen = true"
    >
      <span
        class="teacher-assistant-glyph"
        aria-hidden="true"
      >
        ✦
      </span>
    </button>

    <AssistantChat
      v-model:open="assistantOpen"
      :academic-context="assistantContext"
      :before-query="beforeAssistantQuery"
      :launch-request="assistant.launchRequest.value"
    />

    <AppDialog
      :open="passwordOpen"
      size="small"
      form
      :eyebrow="$t('common.account')"
      :title="$t('programs.teacher.layout.changePassword')"
      :close-disabled="passwordPending"
      @close="passwordOpen = false"
      @submit="changePassword"
    >
      <div class="form-stack">
        <label class="field">
          <span>{{ $t('programs.teacher.layout.currentPassword') }}</span>
          <input
            v-model="passwordForm.currentPassword"
            class="input"
            type="password"
            required
          />
        </label>
        <label class="field">
          <span>{{ $t('programs.teacher.layout.newPassword') }}</span>
          <input
            v-model="passwordForm.newPassword"
            class="input"
            type="password"
            :minlength="PASSWORD_MIN_LENGTH"
            :maxlength="PASSWORD_MAX_LENGTH"
            required
          />
          <small class="field-hint">{{ $t('common.passwordRules') }}</small>
        </label>
        <label class="field">
          <span>{{ $t('programs.teacher.layout.confirmPassword') }}</span>
          <input
            v-model="passwordForm.confirmPassword"
            class="input"
            type="password"
            :minlength="PASSWORD_MIN_LENGTH"
            :maxlength="PASSWORD_MAX_LENGTH"
            required
          />
        </label>
        <p
          v-if="passwordError"
          class="form-error"
        >
          {{ passwordError }}
        </p>
      </div>
      <template #footer>
        <button
          class="secondary-btn"
          type="button"
          @click="passwordOpen = false"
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
  </div>
</template>

<style scoped>
.teacher-assistant-launcher {
  position: fixed;
  z-index: 120;
  right: 24px;
  bottom: 24px;
  display: grid;
  width: 62px;
  height: 62px;
  border: 1px solid color-mix(in srgb, var(--on-brand) 28%, transparent);
  border-radius: 50%;
  background: linear-gradient(135deg, var(--brand-primary), var(--assistant-gradient-end, var(--accent)));
  box-shadow: 0 18px 44px color-mix(in srgb, var(--brand-primary) 32%, transparent);
  color: var(--on-brand);
  place-items: center;
  transition:
    transform 0.18s ease,
    box-shadow 0.18s ease;
}

.teacher-assistant-launcher::after {
  content: '';
  position: absolute;
  inset: -3px;
  border-radius: inherit;
  border: 2px solid color-mix(in srgb, var(--assistant-ring, var(--accent)) 75%, transparent);
  opacity: 0;
  pointer-events: none;
  animation: assistant-glow 5s ease-out infinite;
}

.teacher-assistant-launcher .teacher-assistant-glyph {
  animation: assistant-sparkle 5s ease-in-out infinite;
}

.teacher-assistant-launcher:hover {
  box-shadow: 0 15px 34px
    color-mix(in srgb, var(--assistant-hover, var(--brand-primary-strong)) 42%, transparent);
  transform: translateY(-2px);
}

.teacher-assistant-launcher:focus-visible {
  outline: 3px solid color-mix(in srgb, var(--brand-primary) 28%, transparent);
  outline-offset: 3px;
}

.teacher-assistant-glyph {
  font-size: 2rem;
  line-height: 1;
}

@keyframes assistant-glow {
  6%,
  16% {
    opacity: 0.75;
    box-shadow: 0 0 18px 7px color-mix(in srgb, var(--assistant-glow, var(--accent)) 48%, transparent);
  }

  0%,
  24%,
  100% {
    opacity: 0;
    box-shadow: none;
  }
}

@keyframes assistant-sparkle {
  0%,
  5%,
  20%,
  100% {
    transform: scale(1);
  }

  11% {
    transform: scale(1.18) rotate(20deg);
  }
}

@media (prefers-reduced-motion: reduce) {
  .teacher-assistant-launcher::after,
  .teacher-assistant-launcher .teacher-assistant-glyph {
    animation: none;
  }
}

@media (width <= 640px) {
  .teacher-assistant-launcher {
    right: 16px;
    bottom: 16px;
    width: 54px;
    height: 54px;
  }
}
</style>

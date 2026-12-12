<script setup lang="ts">
import type {
  AdminUser,
  CreatedUserResponse,
  PageResponse,
  TemporaryPasswordResponse,
  UserPayload,
  UserRole,
  UserStatus,
} from '~/types/admin'
import type { ApiErrorBody } from '~/types/auth'
import { isValidPassword, PASSWORD_MAX_LENGTH, PASSWORD_MIN_LENGTH } from '~/utils/password'

definePageMeta({ layout: 'admin', middleware: ['auth', 'admin'] })

const { availableLocales, locale, t, te } = useI18n()
const api = useApi()

const users = ref<AdminUser[]>([])
const pending = ref(true)
const errorMessage = ref('')
const successMessage = ref('')
const search = ref('')
const searchFields = ['FULL_NAME', 'FIRST_NAME', 'LAST_NAME', 'EMAIL', 'DOCUMENT', 'INSTITUTION'] as const
const searchField = ref<(typeof searchFields)[number]>('FULL_NAME')
const roleFilter = ref('')
const statusFilter = ref('')
type UserSortField = 'USER' | 'DOCUMENT' | 'ROLE' | 'INSTITUTION' | 'STATUS' | 'LAST_LOGIN'
type SortDirection = 'ASC' | 'DESC'
const sortColumns: Array<{ field: UserSortField; labelKey: string }> = [
  { field: 'USER', labelKey: 'admin.users.table.user' },
  { field: 'DOCUMENT', labelKey: 'admin.users.table.document' },
  { field: 'ROLE', labelKey: 'admin.users.table.role' },
  { field: 'INSTITUTION', labelKey: 'admin.users.table.institution' },
  { field: 'STATUS', labelKey: 'admin.users.table.status' },
  { field: 'LAST_LOGIN', labelKey: 'admin.users.table.lastLogin' },
]
const sortBy = ref<UserSortField>('USER')
const sortDir = ref<SortDirection>('ASC')
const page = ref(0)
const size = ref(10)
const totalItems = ref(0)
const totalPages = ref(0)
const editingUser = ref<AdminUser | null>(null)
const formOpen = ref(false)
const formPending = ref(false)
const formError = ref('')
const statusTarget = ref<AdminUser | null>(null)
const statusPending = ref(false)
const temporaryPassword = ref('')
const temporaryPasswordOpen = ref(false)
const passwordResetTarget = ref<AdminUser | null>(null)
const passwordResetPending = ref(false)

const roles: UserRole[] = ['ADMIN', 'TEACHER', 'STUDENT']
const statuses: UserStatus[] = ['ACTIVE', 'INACTIVE']

const localeOptions = computed(() => availableLocales.map((code) => ({ code, label: localeLabel(code) })))

const emptyForm = (): UserPayload => ({
  email: '',
  document: '',
  firstName: '',
  lastName: '',
  institution: 'iDTC',
  status: 'ACTIVE',
  preferredLocale: defaultUserLocale(),
  role: 'STUDENT',
  password: '',
})

const form = ref<UserPayload>(emptyForm())

useHead({ title: computed(() => `${t('admin.users.title')} · ${t('common.appName')}`) })

const resultFrom = computed(() => {
  if (totalItems.value === 0) {
    return 0
  }
  return page.value * size.value + 1
})
const resultTo = computed(() => Math.min((page.value + 1) * size.value, totalItems.value))
const currentPageNumber = computed(() => {
  if (totalPages.value === 0) {
    return 0
  }
  return page.value + 1
})
const userFormTitleKey = computed(() => {
  if (editingUser.value) {
    return 'admin.users.form.editTitle'
  }
  return 'admin.users.form.createTitle'
})
const userFormSubmitKey = computed(() => {
  if (editingUser.value) {
    return 'common.save'
  }
  return 'common.create'
})
const loginDate = computed(
  () =>
    new Intl.DateTimeFormat(locale.value, {
      dateStyle: 'short',
      timeStyle: 'short',
      timeZone: 'America/Montevideo',
    }),
)

function defaultUserLocale(): string {
  if (availableLocales.includes(locale.value)) {
    return locale.value
  }
  return availableLocales[0] || locale.value
}

function localeLabel(code: string): string {
  try {
    const displayNames = new Intl.DisplayNames([locale.value], { type: 'language' })
    return displayNames.of(code) || code
  } catch {
    return code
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

let usersRequest = 0
async function loadUsers(): Promise<void> {
  const request = ++usersRequest
  pending.value = true
  errorMessage.value = ''
  try {
    const response = await api.request<PageResponse<AdminUser>>('/admin/users', {
      query: {
        search: search.value || undefined,
        searchField: searchField.value,
        role: roleFilter.value || undefined,
        status: statusFilter.value || undefined,
        sortBy: sortBy.value,
        sortDir: sortDir.value,
        page: page.value,
        size: size.value,
      },
    })
    if (request !== usersRequest) {
      return
    }
    users.value = response.items
    page.value = response.page
    totalItems.value = response.totalItems
    totalPages.value = response.totalPages
  } catch (error) {
    if (request === usersRequest) {
      errorMessage.value = translatedError(error)
    }
  } finally {
    if (request === usersRequest) {
      pending.value = false
    }
  }
}

function openCreate(): void {
  editingUser.value = null
  form.value = emptyForm()
  formError.value = ''
  formOpen.value = true
}

function openEdit(user: AdminUser): void {
  editingUser.value = user
  form.value = {
    email: user.email,
    document: user.document,
    firstName: user.firstName,
    lastName: user.lastName,
    institution: user.institution,
    status: user.status,
    preferredLocale: user.preferredLocale,
    role: user.role,
  }
  formError.value = ''
  formOpen.value = true
}

async function submitForm(): Promise<void> {
  if (!editingUser.value && form.value.password && !isValidPassword(form.value.password)) {
    formError.value = t('common.passwordRules')
    return
  }
  formPending.value = true
  formError.value = ''
  try {
    if (editingUser.value) {
      await api.request<AdminUser>(`/admin/users/${editingUser.value.id}`, {
        method: 'PUT',
        body: form.value,
      })
      showSuccess(t('admin.users.updated'))
    } else {
      const response = await api.request<CreatedUserResponse>('/admin/users', {
        method: 'POST',
        body: { ...form.value, password: form.value.password || null },
      })
      if (response.temporaryPassword) {
        showTemporaryPassword(response.temporaryPassword)
      }
      showSuccess(t('admin.users.created'))
    }
    formOpen.value = false
    await loadUsers()
  } catch (error) {
    formError.value = translatedError(error)
  } finally {
    formPending.value = false
  }
}

async function confirmStatusChange(): Promise<void> {
  if (!statusTarget.value) {
    return
  }
  statusPending.value = true
  let nextStatus: UserStatus = 'ACTIVE'
  if (statusTarget.value.status === 'ACTIVE') {
    nextStatus = 'INACTIVE'
  }
  try {
    await api.request<AdminUser>(`/admin/users/${statusTarget.value.id}/status`, {
      method: 'PATCH',
      body: { status: nextStatus },
    })
    let successKey = 'admin.users.disabled'
    if (nextStatus === 'ACTIVE') {
      successKey = 'admin.users.reactivated'
    }
    showSuccess(t(successKey))
    statusTarget.value = null
    await loadUsers()
  } catch (error) {
    errorMessage.value = translatedError(error)
    statusTarget.value = null
  } finally {
    statusPending.value = false
  }
}

async function confirmPasswordReset(): Promise<void> {
  if (!passwordResetTarget.value) {
    return
  }
  passwordResetPending.value = true
  try {
    const response = await api.request<TemporaryPasswordResponse>(
      `/admin/users/${passwordResetTarget.value.id}/reset-password`,
      {
        method: 'POST',
      },
    )
    passwordResetTarget.value = null
    showTemporaryPassword(response.temporaryPassword)
    showSuccess(t('admin.users.passwordReset'))
    await loadUsers()
  } catch (error) {
    errorMessage.value = translatedError(error)
    passwordResetTarget.value = null
  } finally {
    passwordResetPending.value = false
  }
}

function statusActionKey(user: AdminUser): string {
  if (user.status === 'ACTIVE') {
    return 'admin.users.disable'
  }
  return 'admin.users.reactivate'
}

function statusIcon(user: AdminUser): string {
  if (user.status === 'ACTIVE') {
    return 'person_off'
  }
  return 'person_check'
}

function statusDialogClass(user: AdminUser): 'danger' | 'success' {
  if (user.status === 'ACTIVE') {
    return 'danger'
  }
  return 'success'
}

function statusDialogTitleKey(user: AdminUser): string {
  if (user.status === 'ACTIVE') {
    return 'admin.users.disableTitle'
  }
  return 'admin.users.reactivateTitle'
}

function statusDialogDescriptionKey(user: AdminUser): string {
  if (user.status === 'ACTIVE') {
    return 'admin.users.disableDescription'
  }
  return 'admin.users.reactivateDescription'
}

function showTemporaryPassword(password: string): void {
  temporaryPassword.value = password
  temporaryPasswordOpen.value = true
}

function showSuccess(message: string): void {
  successMessage.value = message
  window.setTimeout(() => {
    if (successMessage.value === message) {
      successMessage.value = ''
    }
  }, 3500)
}

function initials(user: AdminUser): string {
  return `${user.firstName.charAt(0)}${user.lastName.charAt(0)}`.toUpperCase()
}

function goToPage(nextPage: number): void {
  if (nextPage < 0 || nextPage >= totalPages.value || nextPage === page.value) {
    return
  }
  page.value = nextPage
  void loadUsers()
}

function toggleSort(field: UserSortField): void {
  if (sortBy.value === field) {
    if (sortDir.value === 'ASC') {
      sortDir.value = 'DESC'
    } else {
      sortDir.value = 'ASC'
    }
  } else {
    sortBy.value = field
    if (field === 'LAST_LOGIN') {
      sortDir.value = 'DESC'
    } else {
      sortDir.value = 'ASC'
    }
  }
  page.value = 0
  void loadUsers()
}

function ariaSort(field: UserSortField): 'ascending' | 'descending' | 'none' {
  if (sortBy.value !== field) {
    return 'none'
  }
  if (sortDir.value === 'ASC') {
    return 'ascending'
  }
  return 'descending'
}

function sortIcon(field: UserSortField): string {
  if (sortBy.value !== field) {
    return 'unfold_more'
  }
  if (sortDir.value === 'ASC') {
    return 'arrow_upward'
  }
  return 'arrow_downward'
}

let searchTimer: ReturnType<typeof setTimeout> | undefined
watch(search, () => {
  clearTimeout(searchTimer)
  usersRequest++
  pending.value = true
  searchTimer = setTimeout(() => {
    page.value = 0
    void loadUsers()
  }, 300)
})

watch([searchField, roleFilter, statusFilter, size], () => {
  clearTimeout(searchTimer)
  page.value = 0
  void loadUsers()
})

onMounted(loadUsers)
onBeforeUnmount(() => {
  clearTimeout(searchTimer)
  usersRequest++
})
</script>

<template>
  <div>
    <header class="admin-topbar">
      <div>
        <span class="eyebrow">{{ $t('admin.users.eyebrow') }}</span>
        <h1>{{ $t('admin.users.title') }}</h1>
        <p>{{ $t('admin.users.description') }}</p>
      </div>
      <div class="admin-topbar-actions">
        <button
          class="primary-btn"
          type="button"
          @click="openCreate"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            person_add
          </span>
          {{ $t('admin.users.new') }}
        </button>
      </div>
    </header>

    <section
      class="users-panel panel"
      aria-labelledby="users-list-title"
    >
      <h2
        id="users-list-title"
        class="sr-only"
      >
        {{ $t('admin.users.title') }}
      </h2>
      <div class="users-toolbar">
        <div class="users-search">
          <label class="search-control">
            <span
              class="material-symbols-rounded"
              aria-hidden="true"
            >
              search
            </span>
            <span class="sr-only">{{ $t('common.search') }}</span>
            <input
              v-model.trim="search"
              type="search"
              :placeholder="$t('common.search')"
            />
          </label>
          <label class="filter-control">
            <span class="sr-only">{{ $t('admin.users.searchField') }}</span>
            <select v-model="searchField">
              <option
                v-for="field in searchFields"
                :key="field"
                :value="field"
              >
                {{ $t(`admin.users.searchFields.${field}`) }}
              </option>
            </select>
          </label>
        </div>
        <label class="filter-control">
          <span class="sr-only">{{ $t('admin.users.roleFilter') }}</span>
          <select v-model="roleFilter">
            <option value="">{{ $t('common.all') }} · {{ $t('admin.users.table.role') }}</option>
            <option
              v-for="role in roles"
              :key="role"
              :value="role"
            >
              {{ $t(`admin.users.roles.${role}`) }}
            </option>
          </select>
        </label>
        <label class="filter-control">
          <span class="sr-only">{{ $t('admin.users.statusFilter') }}</span>
          <select v-model="statusFilter">
            <option value="">{{ $t('common.all') }} · {{ $t('admin.users.table.status') }}</option>
            <option
              v-for="status in statuses"
              :key="status"
              :value="status"
            >
              {{ $t(`admin.users.status.${status}`) }}
            </option>
          </select>
        </label>
      </div>

      <p
        v-if="errorMessage"
        class="panel-message is-error"
        role="alert"
      >
        {{ errorMessage }}
      </p>
      <div
        v-if="pending"
        class="users-loading"
      >
        <span class="spinner brand" />
        {{ $t('common.loading') }}
      </div>
      <div
        v-else-if="users.length === 0"
        class="users-empty"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          person_search
        </span>
        <p>{{ $t('admin.users.empty') }}</p>
      </div>
      <div
        v-else
        class="table-scroll"
      >
        <table class="users-table">
          <thead>
            <tr>
              <th
                v-for="column in sortColumns"
                :key="column.field"
                :aria-sort="ariaSort(column.field)"
              >
                <button
                  class="table-sort-btn"
                  :class="{ active: sortBy === column.field }"
                  type="button"
                  @click="toggleSort(column.field)"
                >
                  <span>{{ $t(column.labelKey) }}</span>
                  <span
                    class="material-symbols-rounded"
                    aria-hidden="true"
                  >
                    {{ sortIcon(column.field) }}
                  </span>
                </button>
              </th>
              <th>
                <span class="sr-only">{{ $t('common.actions') }}</span>
              </th>
            </tr>
          </thead>
          <tbody>
            <tr
              v-for="user in users"
              :key="user.id"
            >
              <td>
                <div class="user-cell">
                  <span class="user-avatar">{{ initials(user) }}</span>
                  <span>
                    <strong>{{ user.firstName }} {{ user.lastName }}</strong>
                    <small>{{ user.email }}</small>
                  </span>
                </div>
              </td>
              <td class="document-cell">{{ user.document }}</td>
              <td>
                <AppBadge variant="primary">{{ $t(`admin.users.roles.${user.role}`) }}</AppBadge>
              </td>
              <td>{{ user.institution }}</td>
              <td>
                <AppBadge :class="user.status.toLowerCase()">
                  <i class="status-dot" />
                  {{ $t(`admin.users.status.${user.status}`) }}
                </AppBadge>
              </td>
              <td>
                <time
                  v-if="user.lastLoginAt"
                  :datetime="user.lastLoginAt"
                >
                  {{ loginDate.format(new Date(user.lastLoginAt)) }}
                </time>
                <span v-else>—</span>
              </td>
              <td>
                <div class="row-actions">
                  <button
                    class="table-action"
                    type="button"
                    :title="$t('common.edit')"
                    @click="openEdit(user)"
                  >
                    <span
                      class="material-symbols-rounded"
                      aria-hidden="true"
                    >
                      edit
                    </span>
                  </button>
                  <button
                    class="table-action"
                    type="button"
                    :title="$t('admin.users.resetPassword')"
                    @click="passwordResetTarget = user"
                  >
                    <span
                      class="material-symbols-rounded"
                      aria-hidden="true"
                    >
                      key
                    </span>
                  </button>
                  <button
                    class="table-action"
                    :class="{ danger: user.status === 'ACTIVE' }"
                    type="button"
                    :title="$t(statusActionKey(user))"
                    @click="statusTarget = user"
                  >
                    <span
                      class="material-symbols-rounded"
                      aria-hidden="true"
                    >
                      {{ statusIcon(user) }}
                    </span>
                  </button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <footer class="table-footer">
        <p>{{ $t('admin.users.results', { from: resultFrom, to: resultTo, total: totalItems }) }}</p>
        <label class="page-size">
          {{ $t('admin.users.pageSize') }}
          <select v-model.number="size">
            <option :value="5">5</option>
            <option :value="10">10</option>
            <option :value="20">20</option>
          </select>
        </label>
        <div class="pagination">
          <button
            class="table-action"
            type="button"
            :disabled="page === 0"
            :title="$t('common.previous')"
            @click="goToPage(page - 1)"
          >
            <span
              class="material-symbols-rounded"
              aria-hidden="true"
            >
              chevron_left
            </span>
          </button>
          <span>{{ currentPageNumber }} / {{ totalPages }}</span>
          <button
            class="table-action"
            type="button"
            :disabled="page + 1 >= totalPages"
            :title="$t('common.next')"
            @click="goToPage(page + 1)"
          >
            <span
              class="material-symbols-rounded"
              aria-hidden="true"
            >
              chevron_right
            </span>
          </button>
        </div>
      </footer>
    </section>

    <Transition name="toast">
      <p
        v-if="successMessage"
        class="success-toast"
        role="status"
      >
        <span class="material-symbols-rounded">check_circle</span>
        {{ successMessage }}
      </p>
    </Transition>

    <AppDialog
      :open="formOpen"
      form
      :eyebrow="$t('admin.users.eyebrow')"
      :title="$t(userFormTitleKey)"
      :close-disabled="formPending"
      @close="formOpen = false"
      @submit="submitForm"
    >
      <div class="user-form">
        <label class="field">
          <span>{{ $t('admin.users.form.firstName') }}</span>
          <input
            v-model.trim="form.firstName"
            class="input"
            required
            maxlength="100"
          />
        </label>
        <label class="field">
          <span>{{ $t('admin.users.form.lastName') }}</span>
          <input
            v-model.trim="form.lastName"
            class="input"
            required
            maxlength="100"
          />
        </label>
        <label class="field">
          <span>{{ $t('admin.users.form.document') }}</span>
          <input
            v-model.trim="form.document"
            class="input"
            required
            maxlength="50"
            pattern="[A-Za-z0-9.-]+"
            autocomplete="off"
          />
        </label>
        <label class="field">
          <span>{{ $t('admin.users.form.email') }}</span>
          <input
            v-model.trim="form.email"
            class="input"
            type="email"
            required
            maxlength="255"
            autocomplete="off"
          />
        </label>
        <label class="field span-two">
          <span>{{ $t('admin.users.form.institution') }}</span>
          <input
            v-model.trim="form.institution"
            class="input"
            required
            maxlength="255"
          />
        </label>
        <label class="field">
          <span>{{ $t('admin.users.form.role') }}</span>
          <select
            v-model="form.role"
            class="input"
          >
            <option
              v-for="role in roles"
              :key="role"
              :value="role"
            >
              {{ $t(`admin.users.roles.${role}`) }}
            </option>
          </select>
        </label>
        <label class="field">
          <span>{{ $t('admin.users.form.locale') }}</span>
          <select
            v-model="form.preferredLocale"
            class="input"
          >
            <option
              v-for="option in localeOptions"
              :key="option.code"
              :value="option.code"
            >
              {{ option.label }}
            </option>
          </select>
        </label>
        <label
          v-if="!editingUser"
          class="field span-two"
        >
          <span>{{ $t('admin.users.form.password') }}</span>
          <input
            v-model="form.password"
            class="input"
            type="password"
            autocomplete="new-password"
            :minlength="PASSWORD_MIN_LENGTH"
            :maxlength="PASSWORD_MAX_LENGTH"
          />
          <small class="field-hint">
            {{ $t('admin.users.form.passwordHelp') }} {{ $t('common.passwordRules') }}
          </small>
        </label>
        <p
          v-if="formError"
          class="form-error span-two"
          role="alert"
        >
          {{ formError }}
        </p>
      </div>
      <template #footer>
        <button
          class="secondary-btn"
          type="button"
          @click="formOpen = false"
        >
          {{ $t('common.cancel') }}
        </button>
        <button
          class="primary-btn"
          type="submit"
          :disabled="formPending"
        >
          <span
            v-if="formPending"
            class="spinner"
          />
          {{ $t(userFormSubmitKey) }}
        </button>
      </template>
    </AppDialog>

    <AppDialog
      v-if="statusTarget"
      :open="true"
      variant="confirmation"
      size="small"
      role="alertdialog"
      :tone="statusDialogClass(statusTarget)"
      :icon="statusIcon(statusTarget)"
      :title="$t(statusDialogTitleKey(statusTarget))"
      :description="
        $t(statusDialogDescriptionKey(statusTarget), {
          name: `${statusTarget.firstName} ${statusTarget.lastName}`,
        })
      "
      :close-disabled="statusPending"
      @close="statusTarget = null"
    >
      <template #footer>
        <button
          class="secondary-btn"
          type="button"
          @click="statusTarget = null"
        >
          {{ $t('common.cancel') }}
        </button>
        <button
          class="primary-btn"
          type="button"
          :disabled="statusPending"
          @click="confirmStatusChange"
        >
          {{ $t('common.confirm') }}
        </button>
      </template>
    </AppDialog>

    <AppDialog
      v-if="passwordResetTarget"
      :open="true"
      variant="confirmation"
      size="small"
      role="alertdialog"
      tone="danger"
      icon="key"
      :title="$t('admin.users.resetPasswordTitle')"
      :description="
        $t('admin.users.resetPasswordDescription', {
          name: `${passwordResetTarget.firstName} ${passwordResetTarget.lastName}`,
        })
      "
      :close-disabled="passwordResetPending"
      @close="passwordResetTarget = null"
    >
      <template #footer>
        <button
          class="secondary-btn"
          type="button"
          @click="passwordResetTarget = null"
        >
          {{ $t('common.cancel') }}
        </button>
        <button
          class="primary-btn"
          type="button"
          :disabled="passwordResetPending"
          @click="confirmPasswordReset"
        >
          <span
            v-if="passwordResetPending"
            class="spinner"
          />
          {{ $t('common.confirm') }}
        </button>
      </template>
    </AppDialog>

    <AppDialog
      :open="temporaryPasswordOpen"
      variant="confirmation"
      size="small"
      tone="success"
      icon="key"
      :title="$t('admin.users.temporaryPasswordTitle')"
      :description="$t('admin.users.temporaryPasswordDescription')"
      @close="temporaryPasswordOpen = false"
    >
      <code class="temporary-password">{{ temporaryPassword }}</code>
      <template #footer>
        <button
          class="primary-btn"
          type="button"
          @click="temporaryPasswordOpen = false"
        >
          {{ $t('common.close') }}
        </button>
      </template>
    </AppDialog>
  </div>
</template>

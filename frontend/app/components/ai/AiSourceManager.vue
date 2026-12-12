<script setup lang="ts">
import type {
  AiRevisionStatus,
  AiSource,
  AiSourceDetail,
  AiSourcePayload,
  AiSourceRevision,
} from '~/types/ai'
import { apiErrorCode } from '~/utils/api-error'

const props = defineProps<{
  endpoint: string
  readonlyExceptToggle?: boolean
}>()

const api = useApi()
const { locale, t, te } = useI18n()
const sources = ref<AiSource[]>([])
const pending = ref(true)
const acting = ref(false)
const errorMessage = ref('')
const successMessage = ref('')
const search = ref('')
const categoryFilter = ref('')
const statusFilter = ref('')
const enabledFilter = ref('')
const formOpen = ref(false)
const editing = ref<AiSource | null>(null)
const formFileInput = ref<HTMLInputElement | null>(null)
const uploadFileInput = ref<HTMLInputElement | null>(null)
const formFile = ref<File | null>(null)
const formFileError = ref('')
const fileInputKey = ref(0)
const uploadTarget = ref<AiSource | null>(null)
const uploadFile = ref<File | null>(null)
const uploadFileError = ref('')
const uploadInputKey = ref(0)
const detail = ref<AiSourceDetail | null>(null)
const detailPending = ref(false)
const deleteTarget = ref<AiSource | null>(null)
const form = reactive<AiSourcePayload>({
  name: '',
  description: '',
  category: '',
})

let refreshTimer: ReturnType<typeof setTimeout> | undefined
const configuredFileLimit = Number(useRuntimeConfig().public.aiMaxFileBytes)
let maxFileBytes = 104857600
if (Number.isFinite(configuredFileLimit) && configuredFileLimit > 0) {
  maxFileBytes = configuredFileLimit
}
const maxFileMiB = Number((maxFileBytes / 1048576).toFixed(1))

const categories = computed(() => [...new Set(sources.value.map((source) => source.category))].sort())
const visibleSources = computed(() =>
  sources.value.filter((source) => {
    const needle = search.value.trim().toLocaleLowerCase(locale.value)
    if (
      needle &&
      !`${source.name} ${source.description || ''}`.toLocaleLowerCase(locale.value).includes(needle)
    ) {
      return false
    }
    if (categoryFilter.value && source.category !== categoryFilter.value) {
      return false
    }
    if (statusFilter.value && source.latestRevision?.status !== statusFilter.value) {
      return false
    }
    if (enabledFilter.value === 'enabled' && !source.enabled) {
      return false
    }
    if (enabledFilter.value === 'disabled' && source.enabled) {
      return false
    }
    return true
  }),
)

const hasProcessingSources = computed(() =>
  sources.value.some((source) => {
    const status = source.latestRevision?.status
    return status === 'PENDING' || status === 'PROCESSING'
  }),
)

function resetForm(): void {
  form.name = ''
  form.description = ''
  form.category = ''
  form.expectedVersion = undefined
  formFile.value = null
  formFileError.value = ''
  fileInputKey.value += 1
}

function openCreate(): void {
  editing.value = null
  resetForm()
  formOpen.value = true
}

function openEdit(source: AiSource): void {
  editing.value = source
  form.name = source.name
  form.description = source.description || ''
  form.category = source.category
  form.expectedVersion = source.version
  formFile.value = null
  formFileError.value = ''
  fileInputKey.value += 1
  formOpen.value = true
}

function openUpload(source: AiSource): void {
  uploadTarget.value = source
  uploadFile.value = null
  uploadFileError.value = ''
  uploadInputKey.value += 1
}

function readFile(event: Event, target: 'form' | 'upload'): void {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0] || null
  let error = ''
  if (file && file.size > maxFileBytes) {
    error = t('ai.sources.fields.fileTooLarge', { size: maxFileMiB })
  }
  if (file && !/\.(pdf|docx|pptx|txt|md)$/i.test(file.name)) {
    error = t('ai.sources.fields.fileType')
  }
  if (error) {
    input.value = ''
  }
  let selectedFile = file
  if (error) {
    selectedFile = null
  }
  if (target === 'form') {
    formFile.value = selectedFile
    formFileError.value = error
  } else {
    uploadFile.value = selectedFile
    uploadFileError.value = error
  }
}

function translatedError(error: unknown): string {
  const code = apiErrorCode(error)
  if (code && te(`errors.${code}`)) {
    return t(`errors.${code}`)
  }
  return t('errors.generic')
}

async function loadSources(showLoader = true): Promise<void> {
  if (showLoader) {
    pending.value = true
  }
  errorMessage.value = ''
  try {
    sources.value = await api.request<AiSource[]>(props.endpoint)
    scheduleRefresh()
  } catch (error) {
    errorMessage.value = translatedError(error)
  } finally {
    pending.value = false
  }
}

function scheduleRefresh(): void {
  clearTimeout(refreshTimer)
  if (!hasProcessingSources.value) {
    return
  }
  refreshTimer = setTimeout(() => void loadSources(false), 5000)
}

async function submitForm(): Promise<void> {
  if (formFileError.value) {
    return
  }
  acting.value = true
  errorMessage.value = ''
  try {
    let saved: AiSource
    if (editing.value) {
      saved = await api.request<AiSource>(`${props.endpoint}/${editing.value.id}`, {
        method: 'PUT',
        body: {
          name: form.name,
          description: form.description,
          category: form.category,
          expectedVersion: editing.value.version,
        },
      })
      showSuccess(t('ai.sources.messages.updated'))
    } else {
      const body: AiSourcePayload = {
        name: form.name,
        description: form.description,
        category: form.category,
      }
      saved = await api.request<AiSource>(props.endpoint, { method: 'POST', body })
      formOpen.value = false
      showSuccess(t('ai.sources.messages.created'))
      if (formFile.value) {
        try {
          await upload(saved, formFile.value)
          showSuccess(t('ai.sources.messages.uploaded'))
        } catch (error) {
          errorMessage.value = translatedError(error)
          await loadSources(false)
          return
        }
      }
    }
    formOpen.value = false
    await loadSources(false)
  } catch (error) {
    errorMessage.value = translatedError(error)
  } finally {
    acting.value = false
  }
}

async function upload(source: AiSource, file: File): Promise<void> {
  const body = new FormData()
  body.append('file', file)
  await api.request<AiSourceRevision>(`${props.endpoint}/${source.id}/revisions`, { method: 'POST', body })
}

async function submitUpload(): Promise<void> {
  if (!uploadTarget.value || !uploadFile.value || uploadFileError.value) {
    return
  }
  acting.value = true
  errorMessage.value = ''
  try {
    await upload(uploadTarget.value, uploadFile.value)
    uploadTarget.value = null
    showSuccess(t('ai.sources.messages.uploaded'))
    await loadSources(false)
  } catch (error) {
    uploadFileError.value = translatedError(error)
  } finally {
    acting.value = false
  }
}

async function toggleEnabled(source: AiSource): Promise<void> {
  acting.value = true
  errorMessage.value = ''
  try {
    await api.request<AiSource>(`${props.endpoint}/${source.id}/enabled`, {
      method: 'PATCH',
      body: { enabled: !source.enabled, expectedVersion: source.version },
    })
    let messageKey = 'ai.sources.messages.enabled'
    if (source.enabled) {
      messageKey = 'ai.sources.messages.disabled'
    }
    showSuccess(t(messageKey))
    await loadSources(false)
  } catch (error) {
    errorMessage.value = translatedError(error)
  } finally {
    acting.value = false
  }
}

async function openDetail(source: AiSource): Promise<void> {
  detailPending.value = true
  errorMessage.value = ''
  try {
    detail.value = await api.request<AiSourceDetail>(`${props.endpoint}/${source.id}`)
  } catch (error) {
    errorMessage.value = translatedError(error)
  } finally {
    detailPending.value = false
  }
}

async function reindex(source: AiSource): Promise<void> {
  acting.value = true
  errorMessage.value = ''
  try {
    await api.request<AiSourceRevision>(`${props.endpoint}/${source.id}/reindex`, { method: 'POST' })
    detail.value = null
    showSuccess(t('ai.sources.messages.reindexing'))
    await loadSources(false)
  } catch (error) {
    errorMessage.value = translatedError(error)
  } finally {
    acting.value = false
  }
}

async function deleteSource(): Promise<void> {
  if (!deleteTarget.value) {
    return
  }
  acting.value = true
  errorMessage.value = ''
  try {
    await api.request<unknown>(`${props.endpoint}/${deleteTarget.value.id}`, {
      method: 'DELETE',
      query: { expectedVersion: deleteTarget.value.version },
    })
    deleteTarget.value = null
    detail.value = null
    showSuccess(t('ai.sources.messages.deleted'))
    await loadSources(false)
  } catch (error) {
    errorMessage.value = translatedError(error)
  } finally {
    acting.value = false
  }
}

function canManage(source: AiSource): boolean {
  return source.access === 'MANAGE'
}

function canMutate(source: AiSource): boolean {
  return canManage(source) && !props.readonlyExceptToggle
}

function canReindex(source: AiSource): boolean {
  return (
    canMutate(source) &&
    Boolean(
      source.latestRevision?.status === 'FAILED' ||
      (source.latestRevision?.active && source.latestRevision.status === 'READY'),
    )
  )
}

function canEnable(source: AiSource): boolean {
  return Boolean(source.latestRevision?.active && source.latestRevision.status === 'READY')
}

function statusKey(status: AiRevisionStatus | undefined): string {
  if (!status) {
    return 'empty'
  }
  return status.toLocaleLowerCase()
}

function revisionError(value: string): string {
  if (te(`errors.${value}`)) {
    return t(`errors.${value}`)
  }
  return value
}

function formTitleKey(): string {
  if (editing.value) {
    return 'ai.sources.form.editTitle'
  }
  return 'ai.sources.form.createTitle'
}

function formSubmitKey(): string {
  if (editing.value) {
    return 'common.save'
  }
  return 'common.create'
}

function formatDate(value: string | null): string {
  if (!value) {
    return t('common.notAvailable')
  }
  return new Intl.DateTimeFormat(locale.value, { dateStyle: 'medium', timeStyle: 'short' }).format(
    new Date(value),
  )
}

function formatBytes(value: number): string {
  return new Intl.NumberFormat(locale.value, {
    style: 'unit',
    unit: 'kilobyte',
    maximumFractionDigits: 1,
  }).format(value / 1024)
}

function showSuccess(message: string): void {
  successMessage.value = message
  window.setTimeout(() => {
    if (successMessage.value === message) {
      successMessage.value = ''
    }
  }, 3500)
}

onMounted(() => loadSources())
onBeforeUnmount(() => clearTimeout(refreshTimer))
watch(
  () => props.readonlyExceptToggle,
  (readonly) => {
    if (!readonly) {
      return
    }
    formOpen.value = false
    uploadTarget.value = null
    deleteTarget.value = null
  },
)
function clearSourceFile(): void {
  formFile.value = null
  formFileError.value = ''
  fileInputKey.value++
}

function clearUploadFile(): void {
  uploadFile.value = null
  uploadFileError.value = ''
  uploadInputKey.value++
}

function uploadSelectedSource(): void {
  if (!detail.value) {
    return
  }
  openUpload(detail.value.source)
  detail.value = null
}
</script>

<template>
  <section class="ai-source-manager">
    <header class="ai-source-toolbar">
      <div class="ai-source-filters">
        <label class="ai-search">
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            search
          </span>
          <input
            v-model="search"
            :placeholder="$t('ai.sources.filters.search')"
          />
        </label>
        <select
          v-model="categoryFilter"
          :aria-label="$t('ai.sources.fields.category')"
        >
          <option value="">{{ $t('ai.sources.filters.allCategories') }}</option>
          <option
            v-for="category in categories"
            :key="category"
            :value="category"
          >
            {{ category }}
          </option>
        </select>
        <select
          v-model="statusFilter"
          :aria-label="$t('ai.sources.fields.status')"
        >
          <option value="">{{ $t('ai.sources.filters.allStatuses') }}</option>
          <option
            v-for="status in ['PENDING', 'PROCESSING', 'READY', 'FAILED', 'SUPERSEDED']"
            :key="status"
            :value="status"
          >
            {{ $t(`ai.sources.statuses.${status.toLocaleLowerCase()}`) }}
          </option>
        </select>
        <select
          v-model="enabledFilter"
          :aria-label="$t('ai.sources.fields.enabled')"
        >
          <option value="">{{ $t('ai.sources.filters.allAvailability') }}</option>
          <option value="enabled">{{ $t('ai.sources.enabled') }}</option>
          <option value="disabled">{{ $t('ai.sources.disabled') }}</option>
        </select>
      </div>
      <button
        v-if="!readonlyExceptToggle"
        class="primary-btn"
        type="button"
        @click="openCreate"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          add
        </span>
        {{ $t('ai.sources.add') }}
      </button>
    </header>

    <p
      v-if="errorMessage"
      class="panel-message is-error"
      role="alert"
    >
      {{ errorMessage }}
    </p>

    <div
      v-if="pending"
      class="ai-source-state"
    >
      <span class="spinner brand" />
      {{ $t('ai.sources.loading') }}
    </div>
    <div
      v-else-if="visibleSources.length"
      class="ai-source-list"
    >
      <article
        v-for="source in visibleSources"
        :key="source.id"
        class="ai-source-row"
      >
        <div class="ai-source-icon">
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            description
          </span>
        </div>
        <div class="ai-source-copy">
          <div class="ai-source-title">
            <h3>{{ source.name }}</h3>
            <span class="ai-pill category">{{ source.category }}</span>
          </div>
          <p>{{ source.description || $t('ai.sources.noDescription') }}</p>
          <div class="ai-source-meta">
            <span
              class="ai-status"
              :class="statusKey(source.latestRevision?.status)"
            >
              <i />
              {{ $t(`ai.sources.statuses.${statusKey(source.latestRevision?.status)}`) }}
            </span>
            <span v-if="source.latestRevision">{{ source.latestRevision.originalFileName }}</span>
          </div>
          <p
            v-if="source.latestRevision?.status === 'FAILED' && source.latestRevision.sanitizedError"
            class="ai-revision-error"
            role="alert"
          >
            {{ revisionError(source.latestRevision.sanitizedError) }}
          </p>
        </div>
        <div class="ai-source-controls">
          <label
            class="status-toggle"
            :title="$t('ai.sources.fields.enabled')"
          >
            <input
              :checked="source.enabled"
              type="checkbox"
              :disabled="acting || !canManage(source) || (!source.enabled && !canEnable(source))"
              @change="toggleEnabled(source)"
            />
            <span />
          </label>
          <button
            class="table-action"
            type="button"
            :title="$t('ai.sources.actions.detail')"
            @click="openDetail(source)"
          >
            <span
              class="material-symbols-rounded"
              aria-hidden="true"
            >
              visibility
            </span>
          </button>
          <button
            v-if="canMutate(source)"
            class="table-action"
            type="button"
            :title="$t('common.edit')"
            @click="openEdit(source)"
          >
            <span
              class="material-symbols-rounded"
              aria-hidden="true"
            >
              edit
            </span>
          </button>
          <button
            v-if="canMutate(source) && !source.latestRevision"
            class="table-action"
            type="button"
            :title="$t('ai.sources.actions.upload')"
            @click="openUpload(source)"
          >
            <span
              class="material-symbols-rounded"
              aria-hidden="true"
            >
              upload_file
            </span>
          </button>
          <button
            v-if="canMutate(source)"
            class="table-action danger"
            type="button"
            :title="$t('ai.sources.actions.delete')"
            @click="deleteTarget = source"
          >
            <span
              class="material-symbols-rounded"
              aria-hidden="true"
            >
              delete
            </span>
          </button>
        </div>
      </article>
    </div>
    <div
      v-else
      class="ai-source-state empty"
    >
      <span
        class="material-symbols-rounded"
        aria-hidden="true"
      >
        library_books
      </span>
      <strong>{{ $t('ai.sources.emptyTitle') }}</strong>
      <p>{{ $t('ai.sources.emptyText') }}</p>
    </div>

    <AppDialog
      :open="formOpen"
      :title="$t(formTitleKey())"
      :eyebrow="$t('ai.sources.eyebrow')"
      :close-disabled="acting"
      form
      @close="formOpen = false"
      @submit="submitForm"
    >
      <div class="ai-source-form">
        <label class="field">
          <span>{{ $t('ai.sources.fields.name') }}</span>
          <input
            v-model.trim="form.name"
            class="input"
            maxlength="200"
            required
          />
        </label>
        <label class="field">
          <span>{{ $t('ai.sources.fields.description') }}</span>
          <textarea
            v-model.trim="form.description"
            class="textarea"
            rows="3"
          />
        </label>
        <div class="ai-form-grid">
          <label class="field">
            <span>{{ $t('ai.sources.fields.category') }}</span>
            <input
              v-model.trim="form.category"
              class="input"
              maxlength="80"
              required
              list="ai-source-categories"
            />
            <datalist id="ai-source-categories">
              <option
                v-for="category in categories"
                :key="category"
                :value="category"
              />
            </datalist>
          </label>
        </div>
        <div
          v-if="!editing"
          class="field"
        >
          <span>{{ $t('ai.sources.fields.initialFile') }}</span>
          <div
            class="ai-file-chooser"
            :class="{ 'has-file': formFile }"
          >
            <input
              :key="fileInputKey"
              ref="formFileInput"
              class="sr-only"
              type="file"
              accept=".pdf,.docx,.pptx,.txt,.md"
              @change="readFile($event, 'form')"
            />
            <button
              class="secondary-btn"
              type="button"
              @click="($refs.formFileInput as HTMLInputElement)?.click()"
            >
              <span
                class="material-symbols-rounded"
                aria-hidden="true"
              >
                upload_file
              </span>
              <span v-if="formFile">{{ formFile.name }}</span>
              <span v-else>{{ $t('ai.sources.fields.chooseFile') }}</span>
            </button>
            <button
              v-if="formFile"
              class="chat-icon"
              type="button"
              @click="clearSourceFile"
            >
              <span
                class="material-symbols-rounded"
                aria-hidden="true"
              >
                close
              </span>
            </button>
          </div>
          <small>{{ $t('ai.sources.fields.fileHelp', { size: maxFileMiB }) }}</small>
          <small
            v-if="formFileError"
            class="ai-file-error"
            role="alert"
          >
            {{ formFileError }}
          </small>
        </div>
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
          :disabled="acting || !!formFileError || (!editing && !formFile)"
        >
          <span
            v-if="acting"
            class="spinner"
          />
          {{ $t(formSubmitKey()) }}
        </button>
      </template>
    </AppDialog>

    <AppDialog
      :open="!!uploadTarget"
      :title="$t('ai.sources.upload.title')"
      :description="$t('ai.sources.upload.text', { name: uploadTarget?.name || '' })"
      icon="upload_file"
      size="small"
      variant="confirmation"
      :close-disabled="acting"
      @close="uploadTarget = null"
    >
      <div
        class="ai-file-chooser"
        :class="{ 'has-file': uploadFile }"
      >
        <input
          :key="uploadInputKey"
          ref="uploadFileInput"
          class="sr-only"
          type="file"
          accept=".pdf,.docx,.pptx,.txt,.md"
          @change="readFile($event, 'upload')"
        />
        <button
          class="secondary-btn"
          type="button"
          @click="($refs.uploadFileInput as HTMLInputElement)?.click()"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            upload_file
          </span>
          <span v-if="uploadFile">{{ uploadFile.name }}</span>
          <span v-else>{{ $t('ai.sources.fields.chooseFile') }}</span>
        </button>
        <button
          v-if="uploadFile"
          class="chat-icon"
          type="button"
          @click="clearUploadFile"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            close
          </span>
        </button>
      </div>
      <small class="ai-file-help">{{ $t('ai.sources.fields.fileHelp', { size: maxFileMiB }) }}</small>
      <small
        v-if="uploadFileError"
        class="ai-file-error"
        role="alert"
      >
        {{ uploadFileError }}
      </small>
      <template #footer>
        <button
          class="secondary-btn"
          type="button"
          @click="uploadTarget = null"
        >
          {{ $t('common.cancel') }}
        </button>
        <button
          class="primary-btn"
          type="button"
          :disabled="acting || !uploadFile || !!uploadFileError"
          @click="submitUpload"
        >
          {{ $t('ai.sources.actions.upload') }}
        </button>
      </template>
    </AppDialog>

    <AppDialog
      :open="!!detail || detailPending"
      :title="detail?.source.name || $t('ai.sources.detail.eyebrow')"
      :eyebrow="$t('ai.sources.detail.eyebrow')"
      size="large"
      @close="detail = null"
    >
      <div
        v-if="detailPending"
        class="ai-source-state"
      >
        <span class="spinner brand" />
        {{ $t('common.loading') }}
      </div>
      <template v-else-if="detail">
        <div class="ai-detail-summary">
          <span>{{ detail.source.category }}</span>
        </div>
        <div class="ai-revision-list">
          <article
            v-for="revision in detail.revisions"
            :key="revision.id"
            class="ai-revision-row"
          >
            <div class="ai-revision-number">
              {{ $t('common.revisionBadge', { number: revision.revisionNumber }) }}
            </div>
            <div>
              <strong>{{ revision.originalFileName }}</strong>
              <p>{{ formatBytes(revision.sizeBytes) }} · {{ formatDate(revision.createdAt) }}</p>
              <p
                v-if="revision.sanitizedError"
                class="ai-revision-error"
              >
                {{ revisionError(revision.sanitizedError) }}
              </p>
            </div>
            <div class="ai-revision-state">
              <span
                class="ai-status"
                :class="statusKey(revision.status)"
              >
                <i />
                {{ $t(`ai.sources.statuses.${statusKey(revision.status)}`) }}
              </span>
              <small v-if="revision.active">{{ $t('ai.sources.detail.active') }}</small>
              <small v-if="revision.ingestionAttempts">
                {{ $t('ai.sources.detail.attempts', { count: revision.ingestionAttempts }) }}
              </small>
            </div>
          </article>
          <p
            v-if="!detail.revisions.length"
            class="muted-copy"
          >
            {{ $t('ai.sources.detail.noRevisions') }}
          </p>
        </div>
      </template>
      <template
        v-if="detail && canMutate(detail.source)"
        #footer
      >
        <button
          v-if="!detail.source.latestRevision"
          class="secondary-btn"
          type="button"
          @click="uploadSelectedSource"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            upload_file
          </span>
          {{ $t('ai.sources.actions.upload') }}
        </button>
        <button
          class="secondary-btn"
          type="button"
          :disabled="acting || !canReindex(detail.source)"
          @click="reindex(detail.source)"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            refresh
          </span>
          {{ $t('ai.sources.actions.reindex') }}
        </button>
      </template>
    </AppDialog>

    <AppDialog
      :open="!!deleteTarget"
      :title="$t('ai.sources.delete.title')"
      :description="$t('ai.sources.delete.text', { name: deleteTarget?.name || '' })"
      icon="delete"
      size="small"
      tone="danger"
      variant="confirmation"
      :close-disabled="acting"
      @close="deleteTarget = null"
    >
      <template #footer>
        <button
          class="secondary-btn"
          type="button"
          @click="deleteTarget = null"
        >
          {{ $t('common.cancel') }}
        </button>
        <button
          class="danger-btn"
          type="button"
          :disabled="acting"
          @click="deleteSource"
        >
          {{ $t('ai.sources.actions.delete') }}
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
  </section>
</template>

<style scoped>
.ai-source-manager {
  display: grid;
  gap: 16px;
}

.ai-source-toolbar {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 14px;
}

.ai-source-filters {
  display: flex;
  flex: 1;
  flex-wrap: wrap;
  gap: 10px;
}

.ai-source-filters select,
.ai-search {
  min-height: 44px;
  border: 1px solid var(--line);
  border-radius: 13px;
  background: var(--control);
  color: var(--text);
  transition:
    border-color 0.16s ease,
    box-shadow 0.16s ease;
}

.ai-source-filters select {
  padding: 0 12px;
}

.ai-search {
  display: flex;
  min-width: min(280px, 100%);
  align-items: center;
  gap: 8px;
  padding: 0 13px;
}

.ai-search input {
  width: 100%;
  border: 0;
  outline: 0;
  background: transparent;
  color: inherit;
}

.ai-search .material-symbols-rounded {
  color: var(--muted);
  font-size: 20px;
}

.ai-source-list {
  display: grid;
  overflow: hidden;
  border: 1px solid var(--line);
  border-radius: 22px;
  background: var(--panel);
  box-shadow: var(--shadow);
}

.ai-source-row {
  display: grid;
  min-height: 106px;
  align-items: center;
  gap: 14px;
  padding: 16px 20px;
  border-top: 1px solid var(--line-soft);
  grid-template-columns: auto minmax(0, 1fr) auto;
}

.ai-source-row:first-child {
  border-top: 0;
}

.ai-source-icon {
  display: grid;
  width: 44px;
  height: 44px;
  border-radius: 14px;
  background: color-mix(in srgb, var(--brand-primary) 10%, transparent);
  color: var(--brand-primary);
  place-items: center;
}

.ai-source-copy {
  display: grid;
  gap: 6px;
}

.ai-source-title,
.ai-source-meta,
.ai-source-controls {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.ai-source-title h3,
.ai-source-copy p {
  margin: 0;
}

.ai-source-title h3 {
  font-size: 0.95rem;
}

.ai-source-copy > p {
  overflow: hidden;
  color: var(--muted);
  font-size: 0.78rem;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ai-pill {
  padding: 4px 9px;
  border-radius: 999px;
  background: color-mix(in srgb, var(--brand-primary) 10%, transparent);
  color: var(--brand-primary);
  font-size: 0.66rem;
  font-weight: 900;
}

.ai-pill.category {
  background: var(--bg-secondary);
  color: var(--muted);
}

.ai-source-meta {
  color: var(--muted);
  font-size: 0.72rem;
}

.ai-source-meta > span {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.ai-source-meta .material-symbols-rounded {
  font-size: 15px;
}

.ai-source-controls {
  flex-wrap: nowrap;
}

.ai-status {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-weight: 850;
}

.ai-status i {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: currentcolor;
}

.ai-status.ready {
  color: var(--success);
}

.ai-status.failed {
  color: var(--danger);
}

.ai-status.pending,
.ai-status.processing {
  color: var(--warning);
}

.ai-status.superseded,
.ai-status.empty {
  color: var(--muted);
}

.ai-source-state {
  display: grid;
  min-height: 220px;
  align-content: center;
  justify-items: center;
  gap: 9px;
  color: var(--muted);
  text-align: center;
  padding: 28px;
  border: 1px dashed var(--line);
  border-radius: 22px;
  background: var(--panel);
}

.ai-source-state.empty > .material-symbols-rounded {
  color: var(--brand-primary);
  font-size: 42px;
}

.ai-source-state p {
  max-width: 440px;
  margin: 0;
}

.ai-source-form {
  display: grid;
  gap: 14px;
}

.ai-form-grid {
  display: grid;
  gap: 12px;
  grid-template-columns: repeat(2, minmax(0, 1fr));
}

.ai-file-chooser {
  display: flex;
  align-items: center;
  gap: 8px;
}

.ai-file-chooser .secondary-btn {
  display: flex;
  align-items: center;
  gap: 6px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  max-width: 100%;
}

.ai-file-chooser .secondary-btn .material-symbols-rounded {
  font-size: 18px;
}

.file-input {
  padding: 8px;
  width: 100%;
}

.ai-file-help,
.ai-file-error {
  display: block;
  margin-top: 6px;
}

.ai-file-help {
  color: var(--muted);
}

.field .ai-file-error,
.ai-file-error {
  color: var(--danger);
}

.ai-detail-summary {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 16px;
}

.ai-detail-summary span {
  padding: 6px 10px;
  border-radius: 10px;
  background: var(--bg-secondary);
  color: var(--muted);
  font-size: 0.72rem;
  font-weight: 850;
}

.ai-revision-list {
  display: grid;
  overflow: hidden;
  border: 1px solid var(--line);
  border-radius: 16px;
}

.ai-revision-row {
  display: grid;
  align-items: center;
  gap: 12px;
  padding: 13px 15px;
  border-top: 1px solid var(--line-soft);
  grid-template-columns: auto minmax(0, 1fr) auto;
}

.ai-revision-row:first-child {
  border-top: 0;
}

.ai-revision-number {
  display: grid;
  width: 38px;
  height: 38px;
  border-radius: 11px;
  background: var(--bg-secondary);
  color: var(--brand-primary);
  font-size: 0.75rem;
  font-weight: 900;
  place-items: center;
}

.ai-revision-row p {
  margin: 3px 0 0;
  color: var(--muted);
  font-size: 0.7rem;
}

.ai-revision-row .ai-revision-error {
  color: var(--danger);
}

.ai-revision-state {
  display: grid;
  justify-items: end;
  gap: 4px;
  font-size: 0.7rem;
}

.ai-revision-state small {
  color: var(--muted);
}

@media (width <= 860px) {
  .ai-source-toolbar {
    align-items: stretch;
    flex-direction: column;
  }

  .ai-source-toolbar > .primary-btn {
    align-self: flex-start;
  }

  .ai-source-row {
    align-items: start;
    grid-template-columns: auto minmax(0, 1fr);
  }

  .ai-source-controls {
    grid-column: 2;
  }
}

@media (width <= 620px) {
  .ai-source-filters {
    display: grid;
    grid-template-columns: 1fr;
  }

  .ai-search {
    min-width: 0;
  }

  .ai-source-row {
    padding: 14px;
    grid-template-columns: 1fr;
  }

  .ai-source-icon {
    display: none;
  }

  .ai-source-controls {
    grid-column: 1;
    justify-content: flex-end;
  }

  .ai-form-grid {
    grid-template-columns: 1fr;
  }

  .ai-revision-row {
    align-items: start;
    grid-template-columns: auto minmax(0, 1fr);
  }

  .ai-revision-state {
    justify-items: start;
    grid-column: 2;
  }
}

.ai-source-filters select:focus,
.ai-search:focus-within {
  border-color: var(--brand-primary);
  box-shadow: 0 0 0 3px color-mix(in srgb, var(--brand-primary) 12%, transparent);
  outline: none;
}

@media (width <= 620px) {
  .ai-source-filters {
    grid-template-columns: minmax(0, 1fr);
  }

  .ai-source-row {
    grid-template-columns: minmax(0, 1fr);
  }

  .ai-form-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>

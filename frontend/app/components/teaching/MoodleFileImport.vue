<script setup lang="ts">
import type { ApiErrorBody } from '~/types/auth'
import type {
  MoodleConnection,
  MoodleFileConfigurationRequest,
  MoodleImportBatch,
  MoodleImportDatasetType,
} from '~/types/development'

const props = defineProps<{
  developmentId: string
  connection: MoodleConnection
}>()

const emit = defineEmits<{
  imported: []
  dialogState: [open: boolean]
}>()

const api = useApi()
const { locale, t, te } = useI18n()
const triggerButton = ref<HTMLElement | null>(null)
const reuseConfirmation = ref<HTMLElement | null>(null)
const deleteConfirmation = ref<HTMLElement | null>(null)
const fileInput = ref<HTMLInputElement | null>(null)
const resultPanel = ref<HTMLElement | null>(null)
const dialogOpen = ref(false)
const importing = ref(false)
const historyLoading = ref(false)
const historyLoaded = ref(false)
const historyError = ref('')
const deleteError = ref('')
const formError = ref('')
const validationIssues = ref<string[]>([])
const reuseOperation = ref<'IMPORT' | null>(null)
const selectedFile = ref<File | null>(null)
const datasetType = ref<MoodleImportDatasetType>('BACKUP')
const activityName = ref('')
const importResult = ref<MoodleImportBatch | null>(null)
const importHistory = ref<MoodleImportBatch[]>([])
const deleteCandidate = ref<MoodleImportBatch | null>(null)
const deletingBatchId = ref<number | null>(null)
const refreshDashboardOnClose = ref(false)
const configuration = reactive({
  courseUrl: '',
  courseName: '',
})

const tabularExtensions = ['.csv', '.xlsx', '.ods']
const tabularFormats = tabularExtensions.join(', ')
const hasBackupImport = computed(() => importHistory.value.some((item) => item.datasetType === 'BACKUP'))
const hasManualImports = computed(() => importHistory.value.some((item) => item.datasetType !== 'BACKUP'))
const manualImportsAllowed = computed(() => {
  if (historyLoaded.value && !historyError.value) {
    return hasManualImports.value
  }
  return props.connection.manualImportsAllowed
})

const allDatasetOptions = computed<
  Array<{
    value: MoodleImportDatasetType
    label: string
    format: string
    extensions: string[]
    maximumBytes: number | null
    disabled: boolean
  }>
>(() => [
  {
    value: 'GRADEBOOK',
    label: t('deliveries.detail.dashboard.moodle.files.types.gradebook'),
    format: tabularFormats,
    extensions: tabularExtensions,
    maximumBytes: 10 * 1024 * 1024,
    disabled: hasBackupImport.value,
  },
  {
    value: 'LOGS',
    label: t('deliveries.detail.dashboard.moodle.files.types.logs'),
    format: tabularFormats,
    extensions: tabularExtensions,
    maximumBytes: 10 * 1024 * 1024,
    disabled: hasBackupImport.value,
  },
  {
    value: 'ACTIVITY_GRADES',
    label: t('deliveries.detail.dashboard.moodle.files.types.activityGrades'),
    format: tabularFormats,
    extensions: tabularExtensions,
    maximumBytes: 10 * 1024 * 1024,
    disabled: hasBackupImport.value,
  },
  {
    value: 'BACKUP',
    label: t('deliveries.detail.dashboard.moodle.files.types.backup'),
    format: '.mbz',
    extensions: ['.mbz'],
    maximumBytes: props.connection.maxBackupBytes,
    disabled: hasManualImports.value,
  },
])

const datasetOptions = computed(() =>
  allDatasetOptions.value.filter((option) => manualImportsAllowed.value || option.value === 'BACKUP'),
)

const selectedDataset = computed(() => {
  return datasetOptions.value.find((option) => option.value === datasetType.value) || datasetOptions.value[0]
})

const fileAccept = computed(() => selectedDataset.value?.extensions.join(',') || '')

const datasetGuideKeys: Record<MoodleImportDatasetType, string> = {
  GRADEBOOK: 'gradebook',
  LOGS: 'logs',
  ACTIVITY_GRADES: 'activityGrades',
  BACKUP: 'backup',
}

const selectedGuideKey = computed(() => datasetGuideKeys[datasetType.value])

const backupRequirements = computed(() => {
  const keys = [
    'enrolledUsers',
    'roleAssignments',
    'activities',
    'calendar',
    'completion',
    'courseLogs',
    'gradeHistory',
    'questionBank',
    'groups',
  ]
  return keys.map((key) =>
    t(`deliveries.detail.dashboard.moodle.files.downloadGuide.backup.requirements.${key}`),
  )
})

const importModeNotice = computed(() => {
  if (hasBackupImport.value) {
    return t('deliveries.detail.dashboard.moodle.files.backupModeActive')
  }
  if (hasManualImports.value) {
    return t('deliveries.detail.dashboard.moodle.files.manualModeActive')
  }
  if (datasetType.value === 'BACKUP') {
    return t('deliveries.detail.dashboard.moodle.files.backupNotice')
  }
  return t('deliveries.detail.dashboard.moodle.files.manualFilesNotice')
})

const lastImport = computed(() => importHistory.value[0] || null)

const lastImportDate = computed(() => {
  if (historyLoaded.value) {
    return lastImport.value?.importedAt || null
  }
  return props.connection.lastImportedAt
})

const lastImportResponsible = computed(() => {
  if (historyLoaded.value) {
    return lastImport.value?.importedBy || null
  }
  return props.connection.configuredBy
})

const reuseConfirmationPending = computed(() => reuseOperation.value !== null)
const busy = computed(() => importing.value || deletingBatchId.value !== null)
const canImport = computed(() => !busy.value && !reuseConfirmationPending.value && !!selectedFile.value)

const importButtonLabel = computed(() => {
  if (importResult.value) {
    return t('deliveries.detail.dashboard.moodle.files.importedTitle')
  }
  if (importing.value) {
    return t('deliveries.detail.dashboard.moodle.files.importing')
  }
  return t('deliveries.detail.dashboard.moodle.files.import')
})

function openDialog(): void {
  configuration.courseUrl = props.connection.baseUrl || ''
  configuration.courseName = props.connection.courseName || ''
  formError.value = ''
  validationIssues.value = []
  reuseOperation.value = null
  deleteCandidate.value = null
  deleteError.value = ''
  importResult.value = null
  refreshDashboardOnClose.value = false
  historyLoaded.value = false
  dialogOpen.value = true
  emit('dialogState', true)
  void loadHistory()
}

function closeDialog(): void {
  if (busy.value) {
    return
  }
  dialogOpen.value = false
  clearFileSelection()
  activityName.value = ''
  emit('dialogState', false)
  const shouldRefresh = refreshDashboardOnClose.value
  refreshDashboardOnClose.value = false
  void nextTick(() => triggerButton.value?.focus())
  if (shouldRefresh) {
    emit('imported')
  }
}

async function loadHistory(): Promise<void> {
  historyLoading.value = true
  historyError.value = ''
  try {
    importHistory.value = await api.request<MoodleImportBatch[]>(
      `/teacher/developments/${props.developmentId}/moodle/imports`,
    )
    if (!hasManualImports.value || hasBackupImport.value) {
      datasetType.value = 'BACKUP'
    } else if (datasetType.value === 'BACKUP' && importHistory.value.length) {
      datasetType.value = 'GRADEBOOK'
    }
  } catch (error) {
    historyError.value = apiError(error)
  } finally {
    historyLoading.value = false
    historyLoaded.value = true
  }
}

async function requestDeleteBatch(batch: MoodleImportBatch): Promise<void> {
  deleteCandidate.value = batch
  deleteError.value = ''
  await nextTick()
  deleteConfirmation.value?.focus()
}

function cancelDeleteBatch(): void {
  if (deletingBatchId.value !== null) {
    return
  }
  deleteCandidate.value = null
  deleteError.value = ''
}

async function deleteImportBatch(): Promise<void> {
  const batch = deleteCandidate.value
  if (!batch || deletingBatchId.value !== null) {
    return
  }
  deletingBatchId.value = batch.batchId
  deleteError.value = ''
  try {
    await api.request<unknown>(
      `/teacher/developments/${props.developmentId}/moodle/imports/${batch.batchId}`,
      { method: 'DELETE' },
    )
    if (importResult.value?.batchId === batch.batchId) {
      importResult.value = null
    }
    importHistory.value = importHistory.value.filter((item) => item.batchId !== batch.batchId)
    if (!hasManualImports.value) {
      datasetType.value = 'BACKUP'
    }
    historyLoaded.value = true
    deleteCandidate.value = null
    refreshDashboardOnClose.value = true
    void loadHistory()
  } catch (error) {
    deleteError.value = apiError(error)
  } finally {
    deletingBatchId.value = null
  }
}

function selectFile(event: Event): void {
  const target = event.target as HTMLInputElement
  selectedFile.value = target.files?.[0] || null
  formError.value = ''
  validationIssues.value = []
  resetReuseConfirmation()
  importResult.value = null
}

function clearFileSelection(): void {
  selectedFile.value = null
  if (fileInput.value) {
    fileInput.value.value = ''
  }
}

function resetDatasetFile(): void {
  clearFileSelection()
  activityName.value = ''
  formError.value = ''
  validationIssues.value = []
  reuseOperation.value = null
  importResult.value = null
}

function resetReuseConfirmation(): void {
  reuseOperation.value = null
}

function configurationPayload(confirmReuse: boolean): MoodleFileConfigurationRequest | null {
  const baseUrl = configuration.courseUrl.trim()
  const courseName = configuration.courseName.trim()
  if (!baseUrl || !courseName) {
    formError.value = t('deliveries.detail.dashboard.moodle.files.courseRequired')
    return null
  }
  try {
    const url = new URL(baseUrl)
    if (url.protocol !== 'http:' && url.protocol !== 'https:') {
      formError.value = t('deliveries.detail.dashboard.moodle.files.invalidCourseUrl')
      return null
    }
  } catch {
    formError.value = t('deliveries.detail.dashboard.moodle.files.invalidCourseUrl')
    return null
  }
  return {
    baseUrl,
    courseName,
    confirmReuse,
  }
}

function validSelectedFile(file: File): boolean {
  const selected = selectedDataset.value
  if (!selected || selected.disabled) {
    formError.value = t('errors.MOODLE_IMPORT_MODE_CONFLICT')
    return false
  }
  if (selected.maximumBytes != null && file.size > selected.maximumBytes) {
    formError.value = uploadSizeError()
    return false
  }
  const extension = file.name.slice(file.name.lastIndexOf('.')).toLowerCase()
  if (!selected.extensions.includes(extension)) {
    formError.value = t('deliveries.detail.dashboard.moodle.files.wrongFormat', {
      format: selectedDataset.value?.format,
    })
    return false
  }
  return true
}

async function configureFileMode(confirmReuse: boolean, operation: 'IMPORT'): Promise<boolean> {
  const configBody = configurationPayload(confirmReuse)
  if (!configBody) {
    return false
  }
  try {
    await api.request<MoodleConnection>(`/teacher/developments/${props.developmentId}/moodle/configuration`, {
      method: 'PUT',
      body: configBody,
    })
    refreshDashboardOnClose.value = true
    reuseOperation.value = null
    return true
  } catch (error) {
    const body = apiErrorBody(error)
    if (body?.code === 'MOODLE_COURSE_REUSE_CONFIRMATION_REQUIRED' && !confirmReuse) {
      reuseOperation.value = operation
      await nextTick()
      reuseConfirmation.value?.focus()
    } else {
      formError.value = apiError(error)
      validationIssues.value = body?.issues?.map((issue) => issue.message).filter(Boolean) || []
    }
    return false
  }
}

async function importFile(confirmReuse = false): Promise<void> {
  const file = selectedFile.value
  if (busy.value || !file) {
    return
  }
  formError.value = ''
  validationIssues.value = []
  importResult.value = null
  if (!validSelectedFile(file)) {
    return
  }
  const query = new URLSearchParams({ datasetType: datasetType.value })
  if (datasetType.value === 'ACTIVITY_GRADES' && activityName.value.trim()) {
    query.set('activityName', activityName.value.trim())
  }
  importing.value = true
  try {
    const configured = await configureFileMode(confirmReuse, 'IMPORT')
    if (!configured) {
      return
    }
    const formData = new FormData()
    formData.append('file', file)
    importResult.value = await api.request<MoodleImportBatch>(
      `/teacher/developments/${props.developmentId}/moodle/imports?${query.toString()}`,
      { method: 'POST', body: formData },
    )
    clearFileSelection()
    refreshDashboardOnClose.value = true
    await nextTick()
    resultPanel.value?.focus()
    await loadHistory()
  } catch (error) {
    const body = apiErrorBody(error)
    if (body?.code === 'MOODLE_UPLOAD_TOO_LARGE' || body?.code === 'MOODLE_BACKUP_FILE_TOO_LARGE') {
      formError.value = uploadSizeError()
    } else {
      formError.value = apiError(error)
    }
    validationIssues.value = body?.issues?.map((issue) => issue.message).filter(Boolean) || []
  } finally {
    importing.value = false
  }
}

async function confirmCourseReuse(): Promise<void> {
  const operation = reuseOperation.value
  reuseOperation.value = null
  if (operation === 'IMPORT') {
    await importFile(true)
  }
}

function datasetLabel(type: MoodleImportDatasetType): string {
  return datasetOptions.value.find((option) => option.value === type)?.label || type
}

function formatDate(value: string | null): string {
  if (!value) {
    return t('deliveries.detail.dashboard.noData')
  }
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) {
    return t('deliveries.detail.dashboard.noData')
  }
  return new Intl.DateTimeFormat(locale.value, {
    dateStyle: 'medium',
    timeStyle: 'short',
  }).format(date)
}

function apiErrorBody(error: unknown): ApiErrorBody | undefined {
  return (
    (error as { data?: ApiErrorBody }).data ||
    (error as { response?: { _data?: ApiErrorBody } }).response?._data
  )
}

function uploadSizeError(): string {
  if (datasetType.value !== 'BACKUP') {
    return t('errors.MOODLE_IMPORT_FILE_TOO_LARGE')
  }
  const maximum = props.connection.maxBackupBytes
  if (maximum == null) {
    return t('errors.MOODLE_UPLOAD_TOO_LARGE')
  }
  const mib = 1024 * 1024
  const formatter = new Intl.NumberFormat(locale.value)
  let limit = `${formatter.format(maximum)} B`
  if (maximum % mib === 0) {
    limit = `${formatter.format(maximum / mib)} MiB`
  }
  return t('errors.MOODLE_BACKUP_FILE_TOO_LARGE', { limit })
}

function apiError(error: unknown): string {
  const body = apiErrorBody(error)
  if (body?.code) {
    const key = `errors.${body.code}`
    if (te(key)) {
      return t(key)
    }
  }
  return t('errors.generic')
}

onBeforeUnmount(() => {
  if (dialogOpen.value) {
    emit('dialogState', false)
  }
})
</script>

<template>
  <span class="moodle-file-import-action">
    <button
      ref="triggerButton"
      class="secondary-btn import-trigger"
      type="button"
      @click="openDialog"
    >
      <span
        class="material-symbols-rounded"
        aria-hidden="true"
      >
        upload_file
      </span>
      {{ $t('deliveries.detail.dashboard.moodle.files.open') }}
    </button>
  </span>

  <AppDialog
    :open="dialogOpen"
    size="wide"
    :title="$t('deliveries.detail.dashboard.moodle.files.title')"
    :eyebrow="$t('deliveries.detail.dashboard.moodle.eyebrow')"
    :close-disabled="busy"
    @close="closeDialog"
  >
    <div class="file-import-body">
      <p
        id="moodle-file-import-description"
        class="file-import-intro"
      >
        {{ $t('deliveries.detail.dashboard.moodle.files.description') }}
      </p>

      <section
        class="file-import-section"
        aria-labelledby="file-course-title"
      >
        <header>
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            school
          </span>
          <div>
            <h4 id="file-course-title">{{ $t('deliveries.detail.dashboard.moodle.files.courseTitle') }}</h4>
            <p>{{ $t('deliveries.detail.dashboard.moodle.files.courseText') }}</p>
          </div>
        </header>
        <div class="file-course-fields">
          <label class="field file-course-url">
            {{ $t('deliveries.detail.dashboard.moodle.files.courseUrl') }}
            <input
              v-model="configuration.courseUrl"
              class="input"
              type="url"
              autocomplete="url"
              :placeholder="$t('deliveries.detail.dashboard.moodle.files.courseUrlPlaceholder')"
              required
              :disabled="busy"
              @input="resetReuseConfirmation"
            />
          </label>
          <label class="field">
            {{ $t('deliveries.detail.dashboard.moodle.files.courseName') }}
            <input
              v-model="configuration.courseName"
              class="input"
              type="text"
              maxlength="500"
              required
              :disabled="busy"
              @input="resetReuseConfirmation"
            />
          </label>
        </div>
      </section>

      <section
        class="file-import-section"
        aria-labelledby="file-selection-title"
      >
        <header>
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            upload
          </span>
          <div>
            <h4 id="file-selection-title">{{ $t('deliveries.detail.dashboard.moodle.files.fileTitle') }}</h4>
            <p>{{ $t('deliveries.detail.dashboard.moodle.files.manualNotice') }}</p>
            <p v-if="datasetType === 'BACKUP'">
              {{ $t('deliveries.detail.dashboard.moodle.files.backupComparisonHelp') }}
            </p>
          </div>
        </header>
        <div class="file-selection-grid">
          <label class="field">
            {{ $t('deliveries.detail.dashboard.moodle.files.datasetType') }}
            <select
              v-model="datasetType"
              class="input"
              :disabled="busy"
              @change="resetDatasetFile"
            >
              <option
                v-for="option in datasetOptions"
                :key="option.value"
                :value="option.value"
                :disabled="option.disabled"
              >
                {{ option.label }} ({{ option.format }})
              </option>
            </select>
          </label>
          <label
            v-if="datasetType === 'ACTIVITY_GRADES'"
            class="field"
          >
            {{ $t('deliveries.detail.dashboard.moodle.files.activityName') }}
            <input
              v-model="activityName"
              class="input"
              type="text"
              maxlength="500"
              :disabled="busy"
            />
            <small>{{ $t('deliveries.detail.dashboard.moodle.files.activityNameHelp') }}</small>
          </label>
          <label class="field file-picker">
            {{ $t('deliveries.detail.dashboard.moodle.files.file') }}
            <input
              ref="fileInput"
              class="input"
              type="file"
              :accept="fileAccept"
              required
              :disabled="busy"
              @change="selectFile"
            />
            <small>
              {{
                $t('deliveries.detail.dashboard.moodle.files.expectedFormat', {
                  format: selectedDataset?.format,
                })
              }}
            </small>
          </label>
        </div>
        <p class="import-mode-notice">
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            info
          </span>
          {{ importModeNotice }}
        </p>
        <details
          :key="datasetType"
          class="download-guide"
          open
        >
          <summary>
            <span
              class="guide-help-icon material-symbols-rounded"
              aria-hidden="true"
            >
              help
            </span>
            <span class="guide-summary-copy">
              <strong>{{ $t('deliveries.detail.dashboard.moodle.files.downloadGuide.title') }}</strong>
              <small>{{ selectedDataset?.label }}</small>
            </span>
            <span
              class="guide-chevron material-symbols-rounded"
              aria-hidden="true"
            >
              expand_more
            </span>
          </summary>
          <div class="download-guide-content">
            <p class="download-route">
              {{ $t(`deliveries.detail.dashboard.moodle.files.downloadGuide.${selectedGuideKey}.path`) }}
            </p>
            <p>
              {{ $t(`deliveries.detail.dashboard.moodle.files.downloadGuide.${selectedGuideKey}.note`) }}
            </p>
            <ul
              v-if="datasetType === 'BACKUP'"
              class="backup-requirements"
            >
              <li
                v-for="requirement in backupRequirements"
                :key="requirement"
              >
                <span
                  class="material-symbols-rounded"
                  aria-hidden="true"
                >
                  check
                </span>
                {{ requirement }}
              </li>
            </ul>
            <p
              v-if="datasetType === 'BACKUP'"
              class="backup-omit-files"
            >
              <strong>
                {{ $t('deliveries.detail.dashboard.moodle.files.downloadGuide.backup.omitFiles') }}
              </strong>
            </p>
          </div>
        </details>
      </section>

      <section
        v-if="reuseConfirmationPending"
        ref="reuseConfirmation"
        class="reuse-confirmation"
        role="alert"
        aria-live="assertive"
        tabindex="-1"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          warning
        </span>
        <div>
          <h4>{{ $t('deliveries.detail.dashboard.moodle.files.reuseTitle') }}</h4>
          <p>{{ $t('deliveries.detail.dashboard.moodle.files.reuseText') }}</p>
          <div class="inline-actions">
            <button
              class="secondary-btn"
              type="button"
              :disabled="busy"
              @click="resetReuseConfirmation"
            >
              {{ $t('common.cancel') }}
            </button>
            <button
              class="danger-btn"
              type="button"
              :disabled="busy"
              @click="confirmCourseReuse"
            >
              <span
                v-if="importing"
                class="spinner"
              />
              {{ $t('deliveries.detail.dashboard.moodle.files.reuseConfirm') }}
            </button>
          </div>
        </div>
      </section>

      <div
        v-if="formError"
        class="file-import-error"
        role="alert"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          error
        </span>
        <div>
          <strong>{{ formError }}</strong>
          <ul v-if="validationIssues.length">
            <li
              v-for="(issue, index) in validationIssues"
              :key="`${index}-${issue}`"
            >
              {{ issue }}
            </li>
          </ul>
        </div>
      </div>

      <section
        v-if="importResult"
        ref="resultPanel"
        class="import-result"
        role="status"
        tabindex="-1"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          check_circle
        </span>
        <div>
          <h4>{{ $t('deliveries.detail.dashboard.moodle.files.importedTitle') }}</h4>
          <p>
            {{
              $t(
                'deliveries.detail.dashboard.moodle.files.importedText',
                {
                  file: importResult.fileName,
                  count: importResult.rowCount,
                },
                importResult.rowCount,
              )
            }}
          </p>
          <details v-if="importResult.warnings.length">
            <summary>
              {{
                $t('deliveries.detail.dashboard.moodle.files.warningCount', {
                  count: importResult.warnings.length,
                })
              }}
            </summary>
            <ul>
              <li
                v-for="(warning, index) in importResult.warnings"
                :key="`${warning.code}-${warning.row}-${index}`"
              >
                <strong v-if="warning.row">
                  {{ $t('deliveries.detail.dashboard.moodle.files.row', { row: warning.row }) }}:
                </strong>
                {{ warning.message }}
              </li>
            </ul>
          </details>
        </div>
      </section>

      <section
        class="file-import-section import-history"
        aria-labelledby="file-history-title"
      >
        <header>
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            history
          </span>
          <div>
            <h4 id="file-history-title">{{ $t('deliveries.detail.dashboard.moodle.files.historyTitle') }}</h4>
            <p v-if="lastImportDate && lastImportResponsible">
              {{
                $t('deliveries.detail.dashboard.moodle.files.lastImport', {
                  date: formatDate(lastImportDate),
                  responsible: lastImportResponsible,
                })
              }}
            </p>
            <p v-else>{{ $t('deliveries.detail.dashboard.moodle.files.historyText') }}</p>
          </div>
        </header>
        <div
          v-if="historyLoading"
          class="history-state"
          aria-live="polite"
        >
          <span class="spinner brand" />
          {{ $t('deliveries.detail.dashboard.moodle.files.loadingHistory') }}
        </div>
        <p
          v-else-if="historyError"
          class="history-error"
          role="alert"
        >
          {{ historyError }}
        </p>
        <ol
          v-else-if="importHistory.length"
          class="import-history-list"
        >
          <li
            v-for="batch in importHistory"
            :key="batch.batchId"
          >
            <span
              class="history-file-icon material-symbols-rounded"
              aria-hidden="true"
            >
              description
            </span>
            <div>
              <strong>{{ batch.fileName }}</strong>
              <span>
                {{ datasetLabel(batch.datasetType) }}
                <template v-if="batch.activityName">· {{ batch.activityName }}</template>
              </span>
              <small>{{ formatDate(batch.importedAt) }} · {{ batch.importedBy }}</small>
            </div>
            <div class="history-actions">
              <span class="history-rows">
                {{
                  $t(
                    'deliveries.detail.dashboard.moodle.files.rows',
                    { count: batch.rowCount },
                    batch.rowCount,
                  )
                }}
              </span>
              <button
                class="history-delete-button"
                type="button"
                :disabled="busy"
                :aria-label="
                  $t('deliveries.detail.dashboard.moodle.files.deleteLabel', { file: batch.fileName })
                "
                @click="requestDeleteBatch(batch)"
              >
                <span
                  class="material-symbols-rounded"
                  aria-hidden="true"
                >
                  delete
                </span>
              </button>
            </div>
          </li>
        </ol>
        <div
          v-else
          class="history-state"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            inventory_2
          </span>
          {{ $t('deliveries.detail.dashboard.moodle.files.noHistory') }}
        </div>

        <section
          v-if="deleteCandidate"
          ref="deleteConfirmation"
          class="delete-confirmation"
          role="alert"
          aria-live="assertive"
          tabindex="-1"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            delete_forever
          </span>
          <div>
            <h4>{{ $t('deliveries.detail.dashboard.moodle.files.deleteTitle') }}</h4>
            <p>
              {{
                $t('deliveries.detail.dashboard.moodle.files.deleteText', { file: deleteCandidate.fileName })
              }}
            </p>
            <p
              v-if="deleteError"
              class="delete-error"
            >
              {{ deleteError }}
            </p>
            <div class="inline-actions">
              <button
                class="secondary-btn"
                type="button"
                :disabled="busy"
                @click="cancelDeleteBatch"
              >
                {{ $t('common.cancel') }}
              </button>
              <button
                class="danger-btn"
                type="button"
                :disabled="busy"
                @click="deleteImportBatch"
              >
                <span
                  v-if="deletingBatchId !== null"
                  class="spinner"
                />
                <span
                  v-else
                  class="material-symbols-rounded"
                  aria-hidden="true"
                >
                  delete
                </span>
                <template v-if="deletingBatchId !== null">
                  {{ $t('deliveries.detail.dashboard.moodle.files.deleting') }}
                </template>
                <template v-else>
                  {{ $t('deliveries.detail.dashboard.moodle.files.deleteConfirm') }}
                </template>
              </button>
            </div>
          </div>
        </section>
      </section>
    </div>

    <template #footer>
      <button
        class="secondary-btn"
        type="button"
        :disabled="busy"
        @click="closeDialog"
      >
        {{ $t('common.close') }}
      </button>

      <button
        class="primary-btn"
        type="button"
        :disabled="!canImport"
        @click="importFile(false)"
      >
        <span
          v-if="importResult"
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          check_circle
        </span>
        <span
          v-else-if="importing"
          class="spinner"
        />
        <span
          v-else
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          upload
        </span>
        {{ importButtonLabel }}
      </button>
    </template>
  </AppDialog>
</template>

<style scoped>
.moodle-file-import-action {
  display: inline-flex;
}

.import-trigger {
  min-height: 40px;
  padding: 0 13px;
  white-space: nowrap;
}

.import-trigger .material-symbols-rounded {
  font-size: 19px;
}

.file-import-body {
  display: grid;
  gap: 18px;
  align-content: start;
}

.file-import-intro {
  margin: 0;
  color: var(--muted);
  line-height: 1.5;
}

.file-import-section {
  display: grid;
  gap: 14px;
  padding: 16px;
  border: 1px solid var(--line-soft);
  border-radius: 18px;
  background: var(--bg-secondary);
}

.file-import-section > header {
  display: flex;
  align-items: flex-start;
  gap: 10px;
}

.file-import-section > header > span {
  display: grid;
  width: 36px;
  height: 36px;
  flex: 0 0 auto;
  border-radius: 11px;
  background: color-mix(in srgb, var(--brand-primary) 10%, transparent);
  color: var(--brand-primary);
  place-items: center;
}

.file-import-section h4,
.file-import-section p {
  margin: 0;
}

.file-import-section h4 {
  font-size: 0.9rem;
}

.file-import-section p {
  margin-top: 3px;
  color: var(--muted);
  font-size: 0.78rem;
  line-height: 1.4;
}

.file-course-fields {
  display: grid;
  align-items: start;
  gap: 13px;
  grid-template-columns: repeat(2, minmax(0, 1fr));
}

.file-course-url {
  grid-column: 1 / -1;
}

.file-selection-grid {
  display: grid;
  align-items: start;
  gap: 13px;
  grid-template-columns: repeat(2, minmax(0, 1fr));
}

.file-picker {
  grid-column: 1 / -1;
}

.file-import-section .field small {
  color: var(--muted);
  font-size: 0.72rem;
  font-weight: 650;
  line-height: 1.4;
}

.file-import-section .import-mode-notice {
  display: flex;
  align-items: flex-start;
  gap: 7px;
  margin: 0;
  padding: 10px 12px;
  border-radius: 12px;
  background: color-mix(in srgb, var(--brand-primary) 7%, transparent);
  color: var(--text);
}

.import-mode-notice .material-symbols-rounded {
  color: var(--brand-primary);
  font-size: 18px;
}

.download-guide {
  overflow: hidden;
  border: 1px solid color-mix(in srgb, var(--brand-primary) 18%, transparent);
  border-radius: 14px;
  background: var(--panel);
}

.download-guide > summary {
  display: grid;
  align-items: center;
  gap: 10px;
  padding: 11px 12px;
  color: var(--text);
  cursor: pointer;
  grid-template-columns: 32px minmax(0, 1fr) 24px;
  list-style: none;
}

.download-guide > summary::-webkit-details-marker {
  display: none;
}

.guide-help-icon {
  display: grid;
  width: 32px;
  height: 32px;
  border-radius: 10px;
  background: color-mix(in srgb, var(--brand-primary) 10%, transparent);
  color: var(--brand-primary);
  font-size: 19px;
  place-items: center;
}

.guide-summary-copy {
  display: grid;
  min-width: 0;
  gap: 1px;
}

.guide-summary-copy strong {
  font-size: 0.8rem;
}

.guide-summary-copy small {
  overflow: hidden;
  color: var(--muted);
  font-size: 0.7rem;
  font-weight: 750;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.guide-chevron {
  color: var(--muted);
  font-size: 21px;
  transition: transform 0.18s ease;
}

.download-guide[open] .guide-chevron {
  transform: rotate(180deg);
}

.download-guide-content {
  display: grid;
  gap: 6px;
  padding: 0 12px 12px 54px;
}

.download-guide-content .download-route,
.download-guide-content .backup-omit-files > strong {
  color: var(--text);
  font-weight: 850;
}

.backup-requirements {
  display: grid;
  gap: 5px;
  padding: 0;
  margin: 5px 0 0;
  list-style: none;
  grid-template-columns: repeat(2, minmax(0, 1fr));
}

.backup-requirements li {
  display: flex;
  align-items: flex-start;
  gap: 5px;
  color: var(--text);
  font-size: 0.72rem;
  font-weight: 750;
  line-height: 1.35;
}

.backup-requirements .material-symbols-rounded {
  flex: 0 0 auto;
  color: var(--success);
  font-size: 16px;
}

.reuse-confirmation,
.delete-confirmation,
.file-import-error,
.import-result {
  display: grid;
  align-items: start;
  gap: 11px;
  padding: 14px;
  border-radius: 16px;
  grid-template-columns: 32px minmax(0, 1fr);
}

.reuse-confirmation {
  border: 1px solid color-mix(in srgb, var(--warning) 28%, transparent);
  background: color-mix(in srgb, var(--warning) 8%, transparent);
}

.reuse-confirmation > span {
  color: var(--warning);
}

.reuse-confirmation h4,
.reuse-confirmation p,
.delete-confirmation h4,
.delete-confirmation p {
  margin: 0;
}

.reuse-confirmation p,
.delete-confirmation p {
  margin: 4px 0 11px;
  color: var(--muted);
  font-size: 0.82rem;
  line-height: 1.45;
}

.delete-confirmation {
  border: 1px solid color-mix(in srgb, var(--danger) 28%, transparent);
  background: color-mix(in srgb, var(--danger) 8%, transparent);
}

.delete-confirmation > span,
.delete-confirmation .delete-error {
  color: var(--danger);
}

.delete-confirmation .delete-error {
  font-weight: 750;
}

.file-import-error {
  background: color-mix(in srgb, var(--danger) 9%, transparent);
  color: var(--danger);
}

.file-import-error ul {
  margin: 7px 0 0;
  padding-left: 18px;
  font-size: 0.8rem;
}

.import-result {
  border: 1px solid color-mix(in srgb, var(--success) 25%, transparent);
  background: color-mix(in srgb, var(--success) 8%, transparent);
}

.import-result > span {
  color: var(--success);
}

.import-result h4,
.import-result p {
  margin: 0;
}

.import-result p {
  margin-top: 3px;
  color: var(--muted);
  font-size: 0.82rem;
  line-height: 1.45;
}

.import-result details {
  margin-top: 9px;
  color: var(--muted);
  font-size: 0.78rem;
}

.import-result summary {
  cursor: pointer;
  font-weight: 850;
}

.import-result ul {
  margin: 7px 0 0;
  padding-left: 18px;
}

.history-state {
  display: flex;
  min-height: 72px;
  align-items: center;
  justify-content: center;
  gap: 9px;
  color: var(--muted);
  font-size: 0.82rem;
  text-align: center;
}

.history-error {
  padding: 10px 12px;
  border-radius: 12px;
  background: color-mix(in srgb, var(--danger) 8%, transparent);
  color: var(--danger) !important;
}

.import-history-list {
  display: grid;
  gap: 8px;
  padding: 0;
  margin: 0;
  list-style: none;
}

.import-history-list li {
  display: grid;
  min-width: 0;
  align-items: center;
  gap: 10px;
  padding: 11px;
  border: 1px solid var(--line-soft);
  border-radius: 14px;
  background: var(--panel);
  grid-template-columns: 36px minmax(0, 1fr) auto;
}

.history-file-icon {
  display: grid;
  width: 36px;
  height: 36px;
  border-radius: 11px;
  background: color-mix(in srgb, var(--brand-primary) 9%, transparent);
  color: var(--brand-primary);
  place-items: center;
}

.import-history-list li > div {
  min-width: 0;
}

.import-history-list strong,
.import-history-list li > div > span,
.import-history-list small {
  display: block;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.import-history-list strong {
  color: var(--text);
  font-size: 0.82rem;
}

.import-history-list li > div > span {
  margin-top: 2px;
  color: var(--brand-primary);
  font-size: 0.7rem;
  font-weight: 850;
}

.import-history-list small {
  margin-top: 2px;
  color: var(--muted);
  font-size: 0.68rem;
}

.history-rows {
  padding: 5px 8px;
  border-radius: 999px;
  background: var(--bg-secondary);
  color: var(--muted);
  font-size: 0.7rem;
  font-weight: 850;
  white-space: nowrap;
}

.history-actions {
  display: flex;
  align-items: center;
  gap: 6px;
}

.history-delete-button {
  display: grid;
  width: 32px;
  height: 32px;
  padding: 0;
  border: 1px solid color-mix(in srgb, var(--danger) 22%, transparent);
  border-radius: 10px;
  background: color-mix(in srgb, var(--danger) 7%, transparent);
  color: var(--danger);
  cursor: pointer;
  place-items: center;
}

.history-delete-button:hover:not(:disabled) {
  border-color: color-mix(in srgb, var(--danger) 42%, transparent);
  background: color-mix(in srgb, var(--danger) 13%, transparent);
}

.history-delete-button:focus-visible {
  outline: 3px solid color-mix(in srgb, var(--danger) 20%, transparent);
  outline-offset: 2px;
}

.history-delete-button:disabled {
  cursor: not-allowed;
  opacity: 0.55;
}

.history-delete-button .material-symbols-rounded {
  font-size: 18px;
}

@media (width <= 680px) {
  .moodle-file-import-action,
  .import-trigger {
    width: 100%;
  }

  .file-course-fields,
  .file-selection-grid {
    grid-template-columns: 1fr;
  }

  .file-course-url,
  .file-picker {
    grid-column: auto;
  }

  .download-guide-content {
    padding-left: 12px;
  }

  .backup-requirements {
    grid-template-columns: 1fr;
  }

  .import-history-list li {
    align-items: start;
    grid-template-columns: 36px minmax(0, 1fr);
  }

  .history-actions {
    grid-column: 2;
    justify-self: start;
  }
}
</style>

<script setup lang="ts">
import type { ApiErrorBody } from '~/types/auth'
import type {
  CompiledForm,
  CompiledFormNode,
  FormIssue,
  FormRendererHandle,
  FormRendererMode,
} from '~/types/forms'
import type { AcademicLineageNode } from '~/types/lineage'
import type { Program, SemanticValidationResponse, SemanticValidationResult } from '~/types/program'
import type { SemanticResourceSubmission, VersionedFormSubmissionRequest } from '~/types/semantic'
import { academicCopyName } from '~/utils/academic-copy'
import { publishAcademicDraft } from '~/utils/academic-publication'
import { clonePlain } from '~/utils/clone'
import { applyFormDefaults, projectSemanticResource } from '~/utils/semantic-form'
import { contextualValidationMessage, mergeFormIssues } from '~/utils/semantic-validation'

definePageMeta({ layout: 'teacher', middleware: ['auth', 'teacher'] })

const api = useApi()
const route = useRoute()
const localePath = useLocalePath()
const { locale, t, te } = useI18n()
const programId = String(route.params.id)
const program = ref<Program | null>(null)
const activeTab = ref<'program' | 'sources'>('program')
const form = ref<CompiledForm | null>(null)
const editRoot = ref<SemanticResourceSubmission | null>(null)
const savedRoot = ref<SemanticResourceSubmission | null>(null)
const loading = ref(true)
const acting = ref(false)
const errorMessage = ref('')
const successMessage = ref('')
const submissionIssues = ref<FormIssue[]>([])
const formRenderer = ref<FormRendererHandle | null>(null)
const copyOpen = ref(false)
const copyName = ref('')
const archiveOpen = ref(false)
const publishOpen = ref(false)
const publishedFormUnavailable = ref(false)
const exportPdfOpen = ref(false)
const teacherAssistant = useTeacherAssistant()
teacherAssistant.register({
  academicContext: computed(() => ({ programId })),
  beforeQuery: prepareAssistantQuery,
})
const collaborationOpen = ref(false)
const contentLocked = ref(false)
let localizationRequest = 0
const {
  publicationIssues,
  issuesOpen: publicationIssuesOpen,
  reset: resetPublicationFeedback,
  handleFailure: handlePublicationFailure,
  closeIssues: closePublicationIssues,
} = usePublicationFeedback({
  confirmationOpen: publishOpen,
  errorMessage,
  submissionIssues,
  reviewMessage: () => t('programs.teacher.detail.validation.review'),
  focusIssue: focusPublicationIssue,
})
const runtimeIssues = computed(() => mergeFormIssues(submissionIssues.value, publicationIssues.value))

function hasEditableFormNodes(nodes: CompiledFormNode[]): boolean {
  for (const node of nodes) {
    if (node.visible === false || node.managedBySystem) {
      continue
    }
    if (node.type === 'PROPERTY' || node.type === 'RELATION') {
      const semanticLocked = Boolean(node.semantic?.systemManaged || node.semantic?.editable === false)
      if (!node.readOnly && !semanticLocked) {
        return true
      }
    }
    if (node.children?.length && hasEditableFormNodes(node.children)) {
      return true
    }
  }
  return false
}

const hasPublishedEditableFields = computed(() => {
  if (!form.value) {
    return false
  }
  return hasEditableFormNodes(form.value.nodes)
})

const canEdit = computed(() => {
  if (!program.value || contentLocked.value || program.value.status === 'ARCHIVED') {
    return false
  }
  const hasRole = program.value.accessRole === 'OWNER' || program.value.accessRole === 'EDITOR'
  if (!hasRole) {
    return false
  }
  if (program.value.status === 'PUBLISHED') {
    return hasPublishedEditableFields.value
  }
  return true
})
const canManage = computed(() => program.value?.accessRole === 'OWNER')
const canManageSources = computed(
  () => program.value?.accessRole === 'OWNER' || program.value?.accessRole === 'EDITOR',
)
const canCreateRelated = computed(() => {
  if (contentLocked.value) {
    return false
  }
  return Boolean(program.value?.accessRole)
})

const autosave = useDraftAutosave<SemanticResourceSubmission, Program>({
  value: editRoot,
  save: saveSnapshot,
  apply: (saved) => {
    program.value = saved
    savedRoot.value = clonePlain(saved.root)
    return saved.root
  },
  onSaved: () => {
    errorMessage.value = ''
    resetPublicationFeedback()
    submissionIssues.value = []
    showSuccess(t('programs.teacher.detail.saved'))
  },
  onError: (error) => {
    if (['ACADEMIC_CONTENT_STALE', 'FORM_VERSION_NOT_ACTIVE'].includes(apiCode(error) || '')) {
      lockContent()
    }
    errorMessage.value = apiError(error)
    submissionIssues.value = apiIssues(error)
  },
  delay: 900,
})

const formMode = computed<FormRendererMode>(() => {
  if (canEdit.value) {
    return 'edit'
  }
  return 'read'
})

const formEditLabel = computed(() => {
  if (program.value?.status === 'PUBLISHED') {
    return t('programs.teacher.detail.publishedEditLabel')
  }
  return ''
})
const formEditHelp = computed<string | null>(() => {
  if (program.value?.status === 'PUBLISHED') {
    return null
  }
  return ''
})

const autosaveSetting = computed<boolean | null>(() => {
  if (program.value?.status === 'DRAFT' && canEdit.value) {
    return autosave.enabled.value
  }
  return null
})

const displayName = computed(() => {
  if (program.value?.name?.trim()) {
    return program.value.name
  }
  return t('programs.teacher.list.nameFallback')
})

const tabLabel = computed(() => {
  if (program.value?.status === 'DRAFT') {
    return t('programs.teacher.detail.tabs.edit')
  }
  return t('programs.teacher.detail.tabs.program')
})

const tabIcon = computed(() => {
  if (program.value?.status === 'DRAFT') {
    return 'edit_note'
  }
  return 'article'
})

useHead({ title: computed(() => `${displayName.value} · iDTC`) })

useAcademicContentGuard({
  path: `/teacher/programs/${programId}/content-state`,
  enabled: computed(() => canEdit.value),
  busy: computed(() => acting.value || autosave.saving.value),
  baseline: () => {
    if (!program.value) {
      return null
    }
    return {
      token: String(program.value.contentVersion),
      status: program.value.status,
      accessRole: program.value.accessRole,
    }
  },
  onConflict: lockContent,
})

async function load(): Promise<void> {
  loading.value = true
  contentLocked.value = false
  publishedFormUnavailable.value = false
  errorMessage.value = ''
  submissionIssues.value = []
  try {
    const loaded = await api.request<Program>(`/teacher/programs/${programId}`)
    program.value = loaded
    await loadForm(loaded)
    if (loaded.status === 'DRAFT' && canEdit.value) {
      autosave.start()
    }
  } catch (error) {
    errorMessage.value = apiError(error)
    submissionIssues.value = apiIssues(error)
  } finally {
    loading.value = false
  }
}

async function loadForm(value: Program): Promise<void> {
  ++localizationRequest
  let formKey = 'program-create'
  if (value.publishedAt) {
    formKey = 'program-edit'
  }
  form.value = await api.request<CompiledForm>(
    `/teacher/runtime-forms/${formKey}/versions/${value.formVersionId}`,
  )
  const loadedRoot = applyFormDefaults(clonePlain(value.root), form.value.nodes)
  editRoot.value = loadedRoot
  savedRoot.value = clonePlain(loadedRoot)
}

async function saveSnapshot(root: SemanticResourceSubmission): Promise<Program> {
  if (!form.value) {
    throw new Error(t('errors.generic'))
  }
  if (!program.value) {
    throw new Error(t('errors.generic'))
  }
  const body: VersionedFormSubmissionRequest = {
    expectedContentVersion: program.value.contentVersion,
    formVersionId: form.value.formVersionId,
    root: projectSemanticResource(root, form.value.nodes),
  }
  return api.request<Program>(`/teacher/programs/${programId}`, { method: 'PUT', body })
}

async function saveManually(): Promise<void> {
  if (!editRoot.value || !program.value) {
    return
  }
  if (program.value.status === 'DRAFT') {
    await autosave.flush({ force: true, notify: true })
    return
  }
  if (
    program.value.status === 'PUBLISHED' &&
    JSON.stringify(editRoot.value) === JSON.stringify(savedRoot.value)
  ) {
    showSuccess(t('programs.teacher.detail.noChanges'))
    return
  }
  acting.value = true
  errorMessage.value = ''
  submissionIssues.value = []
  try {
    const saved = await saveSnapshot(editRoot.value)
    program.value = saved
    const loadedRoot = applyFormDefaults(clonePlain(saved.root), form.value?.nodes || [])
    editRoot.value = loadedRoot
    savedRoot.value = clonePlain(loadedRoot)
    submissionIssues.value = []
    showSuccess(t('programs.teacher.detail.programSaved'))
  } catch (error) {
    if (['ACADEMIC_CONTENT_STALE', 'FORM_VERSION_NOT_ACTIVE'].includes(apiCode(error) || '')) {
      lockContent()
    }
    errorMessage.value = apiError(error)
    submissionIssues.value = apiIssues(error)
  } finally {
    acting.value = false
  }
}

async function saveOnBlur(): Promise<void> {
  if (program.value?.status !== 'DRAFT' || !autosave.enabled.value) {
    return
  }
  await autosave.flush({ notify: true })
}

async function prepareAssistantQuery(): Promise<boolean> {
  if (!canEdit.value || program.value?.status !== 'DRAFT' || !autosave.enabled.value) {
    return true
  }
  return autosave.flush()
}

async function showTab(tab: 'program' | 'sources'): Promise<void> {
  if (tab === activeTab.value) {
    return
  }
  if (activeTab.value === 'program' && program.value?.status === 'DRAFT' && canEdit.value) {
    const saved = await autosave.flush()
    if (!saved) {
      return
    }
  }
  try {
    const current = await api.request<Program>(`/teacher/programs/${programId}`)
    if (
      current.contentVersion !== program.value?.contentVersion ||
      current.status !== program.value?.status ||
      current.accessRole !== program.value?.accessRole
    ) {
      lockContent()
      return
    }
    if (tab === 'sources' && !canManageSources.value) {
      return
    }
    activeTab.value = tab
  } catch (error) {
    errorMessage.value = apiError(error)
  }
}

async function focusPublicationIssue(): Promise<void> {
  activeTab.value = 'program'
  await nextTick()
  await formRenderer.value?.focusIssue(runtimeIssues.value.find((issue) => issue.severity === 'VIOLATION'))
}

async function publish(): Promise<void> {
  acting.value = true
  resetPublicationFeedback()
  try {
    const result = await publishAcademicDraft({
      autosave,
      validate: () =>
        api.request<SemanticValidationResponse>(`/teacher/programs/${programId}/validate`, {
          method: 'POST',
        }),
      publish: () => api.request<Program>(`/teacher/programs/${programId}/publish`, { method: 'POST' }),
    })
    if (result.status !== 'published') {
      if (result.status === 'invalid') {
        publicationIssues.value = result.issues
      }
      await handlePublicationFailure()
      return
    }
    const published = result.value
    publishOpen.value = false
    program.value = published
    form.value = null
    showSuccess(t('programs.teacher.detail.publishedSuccess'))
    try {
      await loadForm(published)
    } catch {
      publishedFormUnavailable.value = true
    }
  } catch (error) {
    if (program.value?.status === 'DRAFT') {
      autosave.start()
    }
    errorMessage.value = apiError(error)
    const issues = apiIssues(error)
    if (issues.length) {
      submissionIssues.value = issues
    }
    await handlePublicationFailure()
  } finally {
    acting.value = false
  }
}

function openCopy(): void {
  copyName.value = academicCopyName(displayName.value, (name) =>
    t('programs.teacher.detail.copyGeneratedName', { name }),
  )
  copyOpen.value = true
}

async function copyProgram(): Promise<void> {
  if (acting.value) {
    return
  }
  acting.value = true
  errorMessage.value = ''
  try {
    const copied = await api.request<Program>(`/teacher/programs/${programId}/copy`, {
      method: 'POST',
      body: { name: copyName.value },
    })
    await navigateTo(localePath(`/teacher/programs/${copied.id}`))
  } catch (error) {
    copyOpen.value = false
    errorMessage.value = apiError(error)
  } finally {
    acting.value = false
  }
}

async function archiveProgram(): Promise<void> {
  acting.value = true
  errorMessage.value = ''
  autosave.stop()
  try {
    program.value = await api.request<Program>(`/teacher/programs/${programId}`, { method: 'DELETE' })
    archiveOpen.value = false
    await loadForm(program.value)
  } catch (error) {
    if (program.value?.status === 'DRAFT') {
      autosave.start()
    }
    errorMessage.value = apiError(error)
  } finally {
    acting.value = false
  }
}

function statusLabel(value: Program['status']): string {
  return t(`programs.teacher.list.${value.toLocaleLowerCase()}`)
}

function lockContent(): void {
  if (contentLocked.value) {
    return
  }
  contentLocked.value = true
  autosave.stop()
}

function reloadPage(): void {
  window.location.reload()
}

function apiCode(error: unknown): string | undefined {
  const body =
    (error as { data?: ApiErrorBody }).data ||
    (error as { response?: { _data?: ApiErrorBody } }).response?._data
  return body?.code
}

function apiError(error: unknown): string {
  const body =
    (error as { data?: ApiErrorBody }).data ||
    (error as { response?: { _data?: ApiErrorBody } }).response?._data
  if (body?.code) {
    const key = `errors.${body.code}`
    if (te(key)) {
      return t(key)
    }
  }
  return t('errors.generic')
}

function apiIssues(error: unknown): FormIssue[] {
  const body =
    (error as { data?: ApiErrorBody }).data ||
    (error as { response?: { _data?: ApiErrorBody } }).response?._data
  return body?.issues || []
}

function validationMessage(issue: SemanticValidationResult): string {
  return contextualValidationMessage(
    issue,
    form.value?.nodes || [],
    locale.value,
    t('programs.teacher.detail.validation.review'),
  )
}

function showSuccess(message: string): void {
  successMessage.value = message
  setTimeout(() => {
    if (successMessage.value === message) {
      successMessage.value = ''
    }
  }, 2800)
}

async function reloadLocalizedForm(): Promise<void> {
  const currentForm = form.value
  const currentProgram = program.value
  if (!currentForm || !currentProgram) {
    return
  }
  const requestId = ++localizationRequest
  let formKey = 'program-create'
  if (currentProgram.publishedAt) {
    formKey = 'program-edit'
  }
  try {
    const localized = await api.request<CompiledForm>(
      `/teacher/runtime-forms/${formKey}/versions/${currentForm.formVersionId}`,
    )
    if (requestId === localizationRequest && form.value === currentForm) {
      form.value = localized
    }
  } catch (error) {
    if (requestId === localizationRequest) {
      errorMessage.value = apiError(error)
    }
  }
}

watch(locale, () => {
  void reloadLocalizedForm()
})

const lineageNodes = computed<AcademicLineageNode[]>(() => {
  if (!program.value) {
    return []
  }
  return [
    {
      id: `program-${program.value.id}`,
      kind: 'program',
      eyebrow: t('deliveries.lineage.kinds.program'),
      label: displayName.value,
      current: true,
    },
  ]
})

onMounted(load)
onBeforeUnmount(autosave.dispose)
</script>

<template>
  <section class="academic-page">
    <div
      v-if="loading"
      class="courses-loading"
    >
      <span class="spinner brand" />
      {{ $t('programs.teacher.detail.loading') }}
    </div>

    <template v-else-if="program">
      <div class="course-cover-hero">
        <div class="course-cover-content">
          <div>
            <span class="eyebrow">{{ $t('programs.teacher.detail.programEntity') }}</span>
            <h1>{{ displayName }}</h1>
            <p v-if="program.status === 'DRAFT'">{{ $t('programs.teacher.detail.programHelp') }}</p>
            <AppBadge
              variant="surface"
              class="course-hero-status"
            >
              {{ statusLabel(program.status) }}
            </AppBadge>
          </div>
          <div class="cover-actions">
            <NuxtLink
              class="secondary-btn"
              :to="localePath('/teacher/programs')"
            >
              <span
                class="material-symbols-rounded"
                aria-hidden="true"
              >
                arrow_back
              </span>
              {{ $t('programs.teacher.detail.back') }}
            </NuxtLink>
            <button
              class="secondary-btn"
              type="button"
              @click="exportPdfOpen = true"
            >
              <span
                class="material-symbols-rounded"
                aria-hidden="true"
              >
                picture_as_pdf
              </span>
              {{ $t('common.exportPdf') }}
            </button>
            <button
              v-if="canManage && !contentLocked"
              class="secondary-btn"
              type="button"
              @click="collaborationOpen = true"
            >
              <span
                class="material-symbols-rounded"
                aria-hidden="true"
              >
                group_add
              </span>
              {{ $t('collaboration.manage') }}
            </button>
            <div
              v-if="program.status === 'PUBLISHED' && canCreateRelated"
              class="split-action-btn is-secondary"
            >
              <NuxtLink
                class="secondary-btn split-action-main"
                :to="{ path: localePath('/teacher/plannings/new'), query: { programId } }"
              >
                <span
                  class="material-symbols-rounded"
                  aria-hidden="true"
                >
                  event_note
                </span>
                {{ $t('programs.teacher.detail.createPlanning') }}
              </NuxtLink>
              <ActionInfoButton
                embedded
                :title="$t('programs.teacher.detail.createPlanningHelpTitle')"
                :description="$t('programs.teacher.detail.createPlanningHelpText', { name: displayName })"
              />
            </div>
            <div
              v-if="program.status !== 'DRAFT' && canCreateRelated"
              class="split-action-btn is-secondary"
            >
              <button
                class="secondary-btn split-action-main"
                type="button"
                @click="openCopy"
              >
                <span
                  class="material-symbols-rounded"
                  aria-hidden="true"
                >
                  content_copy
                </span>
                {{ $t('programs.teacher.detail.copy') }}
              </button>
              <ActionInfoButton
                embedded
                :title="$t('programs.teacher.detail.copyHelpTitle')"
                :description="$t('programs.teacher.detail.copyHelpInfo', { name: displayName })"
              />
            </div>
            <div
              v-if="program.status !== 'ARCHIVED' && canManage && !contentLocked"
              class="split-action-btn is-secondary"
            >
              <button
                class="secondary-btn split-action-main"
                type="button"
                @click="archiveOpen = true"
              >
                <span
                  class="material-symbols-rounded"
                  aria-hidden="true"
                >
                  archive
                </span>
                {{ $t('programs.teacher.detail.archive') }}
              </button>
              <ActionInfoButton
                embedded
                :title="$t('programs.teacher.detail.archiveHelpTitle')"
                :description="$t('programs.teacher.detail.archiveText', { name: displayName })"
              />
            </div>
            <div
              v-if="program.status === 'DRAFT' && canManage && !contentLocked"
              class="split-action-btn is-primary"
            >
              <button
                class="primary-btn split-action-main"
                type="button"
                @click="publishOpen = true"
              >
                <span
                  class="material-symbols-rounded"
                  aria-hidden="true"
                >
                  publish
                </span>
                {{ $t('programs.teacher.detail.publish') }}
              </button>
              <ActionInfoButton
                embedded
                :title="$t('programs.teacher.detail.publishHelpTitle')"
                :description="$t('programs.teacher.detail.publishText', { name: displayName })"
              />
            </div>
          </div>
        </div>
      </div>

      <p
        v-if="errorMessage"
        class="panel-message is-error course-page-message"
      >
        {{ errorMessage }}
      </p>
      <div
        v-if="contentLocked"
        class="stale-content-notice"
        role="alert"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          sync_problem
        </span>
        <p>{{ $t('collaboration.staleContent') }}</p>
        <button
          class="primary-btn compact"
          type="button"
          @click="reloadPage"
        >
          {{ $t('collaboration.reload') }}
        </button>
      </div>

      <div class="course-workspace course-single-workspace">
        <div class="course-workspace-sidebar">
          <aside class="course-workspace-menu">
            <button
              :class="{ active: activeTab === 'program' }"
              :aria-pressed="activeTab === 'program'"
              type="button"
              @click="showTab('program')"
            >
              <span
                class="material-symbols-rounded"
                aria-hidden="true"
              >
                {{ tabIcon }}
              </span>
              {{ tabLabel }}
            </button>
            <div
              v-if="canManageSources"
              class="split-action-btn ai-sources-tab"
              :class="{ active: activeTab === 'sources' }"
            >
              <button
                class="split-action-main"
                :aria-pressed="activeTab === 'sources'"
                type="button"
                @click="showTab('sources')"
              >
                <span
                  class="material-symbols-rounded"
                  aria-hidden="true"
                >
                  auto_awesome
                </span>
                <span>{{ $t('programs.teacher.detail.tabs.aiSources') }}</span>
              </button>
              <ActionInfoButton
                embedded
                :title="$t('programs.teacher.detail.aiSourcesHelpTitle')"
                :description="$t('programs.teacher.detail.aiSourcesHelp')"
              />
            </div>
          </aside>

          <AcademicLineageMap :nodes="lineageNodes" />
        </div>

        <main class="course-workspace-main">
          <p
            v-if="activeTab === 'program' && canEdit && form"
            class="draft-save-note"
          >
            <span
              class="material-symbols-rounded"
              aria-hidden="true"
            >
              info
            </span>
            {{ $t('programs.teacher.detail.assistantFormHelp') }}
          </p>
          <div
            v-if="activeTab === 'program' && publishedFormUnavailable"
            class="stale-content-notice"
            role="alert"
          >
            <p>{{ $t('programs.teacher.detail.publishedFormUnavailable') }}</p>
            <button
              class="primary-btn compact"
              type="button"
              @click="load"
            >
              {{ $t('collaboration.reload') }}
            </button>
          </div>
          <FormRenderer
            v-if="activeTab === 'program' && form && editRoot"
            ref="formRenderer"
            v-model="editRoot"
            :form="form"
            :mode="formMode"
            :edit-label="formEditLabel"
            :edit-help="formEditHelp"
            :disabled="!canEdit"
            :busy="acting || autosave.saving.value"
            :show-actions="canEdit"
            :autosave-enabled="autosaveSetting"
            :issues="runtimeIssues"
            :submit-label="$t('programs.teacher.detail.saveProgram')"
            @submit="saveManually"
            @update:autosave-enabled="autosave.enabled.value = $event"
            @blur="saveOnBlur"
          />
          <template v-if="activeTab === 'sources' && canManageSources">
            <p
              v-if="program.status === 'ARCHIVED'"
              class="muted-copy"
            >
              {{ $t('programs.teacher.detail.aiSourcesArchived') }}
            </p>
            <AiSourceManager
              :endpoint="`/teacher/programs/${programId}/ai/sources`"
              :readonly-except-toggle="program.status === 'ARCHIVED'"
            />
          </template>
        </main>
      </div>
    </template>

    <div
      v-else-if="errorMessage"
      class="academic-panel course-load-error"
      role="alert"
    >
      <p class="panel-message is-error">{{ errorMessage }}</p>
      <div class="inline-actions">
        <NuxtLink
          class="secondary-btn"
          :to="localePath('/teacher/programs')"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            arrow_back
          </span>
          {{ $t('programs.teacher.detail.back') }}
        </NuxtLink>
      </div>
    </div>

    <AcademicCopyDialog
      :open="copyOpen"
      :busy="acting"
      :title="$t('programs.teacher.detail.copyTitle')"
      :description="$t('programs.teacher.detail.copyHelp', { name: copyName })"
      :confirm-label="$t('programs.teacher.detail.copy')"
      @close="copyOpen = false"
      @confirm="copyProgram"
    />

    <AppDialog
      :open="publishOpen"
      variant="confirmation"
      size="small"
      icon="publish"
      :title="$t('programs.teacher.detail.publishTitle')"
      :description="$t('programs.teacher.detail.publishText')"
      :close-disabled="acting"
      @close="publishOpen = false"
    >
      <template #footer>
        <button
          class="secondary-btn"
          type="button"
          @click="publishOpen = false"
        >
          {{ $t('common.cancel') }}
        </button>
        <button
          class="primary-btn"
          type="button"
          :disabled="acting"
          @click="publish"
        >
          <span
            v-if="acting"
            class="spinner"
          />
          {{ $t('programs.teacher.detail.publishConfirm') }}
        </button>
      </template>
    </AppDialog>

    <AppDialog
      :open="archiveOpen"
      variant="confirmation"
      size="small"
      tone="danger"
      icon="archive"
      :title="$t('programs.teacher.detail.archiveTitle')"
      :description="$t('programs.teacher.detail.archiveText', { name: displayName })"
      :close-disabled="acting"
      @close="archiveOpen = false"
    >
      <template #footer>
        <button
          class="secondary-btn"
          type="button"
          @click="archiveOpen = false"
        >
          {{ $t('common.cancel') }}
        </button>
        <button
          class="danger-btn"
          type="button"
          :disabled="acting"
          @click="archiveProgram"
        >
          {{ $t('programs.teacher.detail.archiveConfirm') }}
        </button>
      </template>
    </AppDialog>

    <PublicationIssuesDialog
      :open="publicationIssuesOpen"
      :title="$t('programs.teacher.detail.cannotPublishTitle')"
      :description="$t('programs.teacher.detail.cannotPublishText')"
      :confirm-label="$t('programs.teacher.detail.understood')"
      :messages="publicationIssues.map(validationMessage)"
      @close="closePublicationIssues"
    />

    <ClientOnly>
      <FormExportPdfModal
        v-if="form && editRoot && program"
        v-model:open="exportPdfOpen"
        :form="form"
        :submission="editRoot"
        :title="displayName"
        :subtitle="$t('programs.teacher.detail.programEntity')"
        :resource-id="programId"
        :status="program.status"
        :author="program.ownerEmail"
        :published-at="program.publishedAt"
      />
    </ClientOnly>

    <CollaborationDialog
      v-if="program"
      v-model:open="collaborationOpen"
      resource-type="programs"
      :resource-id="programId"
    />

    <Transition name="toast">
      <p
        v-if="successMessage"
        class="success-toast"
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
.course-hero-status {
  margin-top: 12px;
}

.course-single-workspace {
  margin-top: 24px;
}

.ai-sources-tab {
  color: var(--muted);
}

.ai-sources-tab:hover {
  transform: none;
}

.ai-sources-tab.active {
  background: color-mix(in srgb, var(--brand-primary) 11%, transparent);
  color: var(--brand-primary);
}

.ai-sources-tab > .split-action-main {
  flex: 1 1 auto;
  min-width: 0;
  min-height: 46px;
  padding-block: 7px;
  padding-inline-end: 8px;
}

.ai-sources-tab > .split-action-main span:last-child {
  min-width: 0;
  overflow-wrap: anywhere;
}

.ai-sources-tab :deep(.action-info.is-embedded) {
  border-inline-start: 1px solid var(--line);
}

.ai-sources-tab :deep(.action-info-embedded-btn) {
  width: 44px;
  justify-content: center;
  padding: 0;
  color: inherit;
}

.ai-sources-tab > .split-action-main:hover,
.ai-sources-tab :deep(.action-info-embedded-btn:hover) {
  background: color-mix(in srgb, var(--brand-primary) 8%, transparent);
}

.ai-sources-tab :deep(button:focus-visible) {
  outline: 2px solid var(--brand-primary);
  outline-offset: -2px;
}

.stale-content-notice {
  display: flex;
  align-items: center;
  gap: 12px;
  margin: 18px 0 0;
  padding: 14px 16px;
  border: 1px solid color-mix(in srgb, var(--warning) 35%, transparent);
  border-radius: 14px;
  background: color-mix(in srgb, var(--warning) 10%, transparent);
}

.stale-content-notice p {
  flex: 1;
  margin: 0;
}

@media (width <= 379px) {
  .course-workspace-menu {
    display: grid;
  }
}
</style>

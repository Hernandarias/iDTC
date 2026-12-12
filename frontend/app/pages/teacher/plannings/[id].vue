<script setup lang="ts">
import type { ApiErrorBody } from '~/types/auth'
import type { Development } from '~/types/development'
import type {
  CompiledForm,
  CompiledFormNode,
  FormIssue,
  FormRendererHandle,
  FormRendererMode,
} from '~/types/forms'
import type { AcademicLineageNode } from '~/types/lineage'
import type { Planning, PlanningRevision } from '~/types/planning'
import type { SemanticValidationResponse, SemanticValidationResult } from '~/types/program'
import type {
  SemanticOption,
  SemanticResourceSubmission,
  VersionedFormSubmissionRequest,
} from '~/types/semantic'
import { academicCopyName } from '~/utils/academic-copy'
import { lineageRevisionLabel } from '~/utils/academic-lineage'
import { publishAcademicDraft } from '~/utils/academic-publication'
import { clonePlain } from '~/utils/clone'
import { applyFormDefaults, projectSemanticResource } from '~/utils/semantic-form'
import { contextualValidationMessage, mergeFormIssues } from '~/utils/semantic-validation'

type PlanningTab = 'design' | 'history'

definePageMeta({ layout: 'teacher', middleware: ['auth', 'teacher'] })

const PLANS_PROGRAM = 'urn:idtc:ontology:curso-dictado#planificaPrograma'
const ACADEMIC_YEAR = 'urn:idtc:ontology:curso-dictado#anio'
const ACADEMIC_PERIOD = 'urn:idtc:ontology:curso-dictado#periodo'
const START_DATE = 'urn:idtc:ontology:curso-dictado#fechaInicio'
const END_DATE = 'urn:idtc:ontology:curso-dictado#fechaFin'
const api = useApi()
const route = useRoute()
const localePath = useLocalePath()
const { locale, t, te } = useI18n()
const planningId = String(route.params.id)
const planning = ref<Planning | null>(null)
const form = ref<CompiledForm | null>(null)
const editRoot = ref<SemanticResourceSubmission | null>(null)
const activeTab = ref<PlanningTab>('design')
const loading = ref(true)
const acting = ref(false)
const errorMessage = ref('')
const successMessage = ref('')
const submissionIssues = ref<FormIssue[]>([])
const formRenderer = ref<FormRendererHandle | null>(null)
const publishedFormUnavailable = ref(false)
const publishOpen = ref(false)
const archiveOpen = ref(false)
const developmentOpen = ref(false)
const copyOpen = ref(false)
const copyName = ref('')
const exportPdfOpen = ref(false)
const collaborationOpen = ref(false)
const contentLocked = ref(false)
const selectedDevelopmentRevisionId = ref<string | null>(null)
const periodDatesWarning = ref(false)
let periodWatchReady = false
let datesWhenWarned = ''
let localizationRequest = 0
let activeRevisionQuery = ''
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
  reviewMessage: () => t('deliveries.detail.cannotPublishTitle'),
  focusIssue: focusPublicationIssue,
})
const runtimeIssues = computed(() => mergeFormIssues(submissionIssues.value, publicationIssues.value))
const academicPeriodSignature = computed(() =>
  [literalValue(editRoot.value, ACADEMIC_YEAR), literalValue(editRoot.value, ACADEMIC_PERIOD)].join('|'),
)
const planningDatesSignature = computed(() =>
  [literalValue(editRoot.value, START_DATE), literalValue(editRoot.value, END_DATE)].join('|'),
)

const autosave = useDraftAutosave<SemanticResourceSubmission, Planning>({
  value: editRoot,
  save: saveSnapshot,
  apply: (saved) => {
    planning.value = saved
    return saved.planningRoot
  },
  onSaved: () => {
    resetPublicationFeedback()
    submissionIssues.value = []
    showSuccess(t('deliveries.planning.saved'))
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

const viewingOriginal = computed(() => planning.value?.selectedRevision === null)
const hasEditRole = computed(() => {
  return planning.value?.accessRole === 'OWNER' || planning.value?.accessRole === 'EDITOR'
})
const canManage = computed(() => planning.value?.accessRole === 'OWNER')
const canEdit = computed(() => {
  return (
    viewingOriginal.value && planning.value?.status === 'DRAFT' && hasEditRole.value && !contentLocked.value
  )
})
const canCreateDevelopment = computed(() => {
  return planning.value?.status === 'PUBLISHED' && Boolean(planning.value?.accessRole) && !contentLocked.value
})
const canCopy = computed(
  () => planning.value?.status !== 'DRAFT' && Boolean(planning.value?.accessRole) && !contentLocked.value,
)
const formMode = computed<FormRendererMode>(() => {
  if (canEdit.value) {
    return 'edit'
  }
  return 'read'
})
const autosaveSetting = computed<boolean | null>(() => {
  if (canEdit.value) {
    return autosave.enabled.value
  }
  return null
})
const displayName = computed(() => {
  if (planning.value?.name?.trim()) {
    return planning.value.name
  }
  return t('deliveries.list.nameFallback')
})
const selectedStateLabel = computed(() => {
  const revision = planning.value?.selectedRevision
  if (!revision) {
    return t('deliveries.planning.original')
  }
  return t('deliveries.planning.revision', { number: revision.number })
})
const exportResourceId = computed(() => {
  const revision = planning.value?.selectedRevision
  if (revision?.id) {
    return revision.id
  }
  return planningId
})
const programReferenceOptions = computed((): Record<string, SemanticOption[]> => {
  if (!planning.value || !viewingOriginal.value || !editRoot.value) {
    return {}
  }
  const reference = editRoot.value.properties[PLANS_PROGRAM]?.find((value) => value.kind === 'REFERENCE')
  if (!reference?.referenceIri) {
    return {}
  }
  return {
    [PLANS_PROGRAM]: [
      {
        value: reference.referenceIri,
        iri: reference.referenceIri,
        label: planning.value.programName || t('programs.teacher.list.nameFallback'),
      },
    ],
  }
})
const tabs = computed(() => [
  { key: 'design', label: t('deliveries.planning.tabs.design'), icon: 'edit_note' },
  { key: 'history', label: t('deliveries.planning.tabs.history'), icon: 'account_tree' },
])
const assistantContext = computed(() => {
  const revisionId = planning.value?.selectedRevision?.id
  if (revisionId) {
    return { planningId, revisionId }
  }
  return { planningId }
})
const teacherAssistant = useTeacherAssistant()
teacherAssistant.register({ academicContext: assistantContext, beforeQuery: prepareAssistantQuery })
const heroDescription = computed(() => {
  if (!planning.value) {
    return ''
  }
  const program = planning.value.programName?.trim() || t('deliveries.list.program')
  return t('deliveries.planning.source', {
    program,
    year: planningYear(planning.value.year),
    period: planningPeriod(planning.value.period),
    state: selectedStateLabel.value,
  })
})

function findPeriodOptionLabel(nodes: CompiledFormNode[] | undefined, value: string): string | null {
  if (!nodes) {
    return null
  }
  for (const node of nodes) {
    if (node.semantic?.iri === ACADEMIC_PERIOD || node.propertyIri === ACADEMIC_PERIOD) {
      const option = node.semantic?.options?.find((item) => item.value === value)
      if (option?.label) {
        return option.label
      }
    }
    const nested = findPeriodOptionLabel(node.children, value)
    if (nested) {
      return nested
    }
  }
  return null
}

function planningPeriod(value: string | null): string {
  if (!value) {
    return t('deliveries.list.notDefined')
  }
  const optionLabel = findPeriodOptionLabel(form.value?.nodes, value)
  if (optionLabel) {
    return optionLabel
  }
  const local = value.split(/[/#]/).pop() || value
  return local.replace(/([a-záéíóúñ])([A-ZÁÉÍÓÚÑ])/g, '$1 $2')
}

useHead({ title: computed(() => `${displayName.value} · iDTC`) })

useAcademicContentGuard({
  path: `/teacher/plannings/${planningId}/content-state`,
  enabled: computed(() => canEdit.value),
  busy: computed(() => acting.value || autosave.saving.value),
  baseline: () => {
    if (!planning.value) {
      return null
    }
    return {
      token: String(planning.value.contentVersion),
      status: planning.value.status,
      accessRole: planning.value.accessRole,
    }
  },
  onConflict: lockContent,
})

async function load(revisionId = queryValue(route.query.revisionId)): Promise<void> {
  activeRevisionQuery = revisionId
  ++localizationRequest
  autosave.stop()
  loading.value = true
  errorMessage.value = ''
  submissionIssues.value = []
  try {
    let path = `/teacher/plannings/${planningId}`
    if (revisionId) {
      path += `?revisionId=${encodeURIComponent(revisionId)}`
    }
    const loaded = await api.request<Planning>(path)
    planning.value = loaded
    await loadForm(loaded)
    publishedFormUnavailable.value = false
    if (canEdit.value) {
      autosave.start()
    }
  } catch (error) {
    errorMessage.value = apiError(error)
    submissionIssues.value = apiIssues(error)
  } finally {
    loading.value = false
  }
}

async function loadForm(value: Planning): Promise<void> {
  periodWatchReady = false
  periodDatesWarning.value = false
  let formKey = 'planning'
  let formVersionId: number | null = value.planningFormVersionId
  let root: SemanticResourceSubmission | null = value.planningRoot
  if (value.selectedRevision) {
    formKey = 'planning-revision'
    formVersionId = value.revisionFormVersionId
    root = value.revisionRoot
  }
  if (formVersionId === null || root === null) {
    throw new Error(t('errors.generic'))
  }
  form.value = await api.request<CompiledForm>(`/teacher/runtime-forms/${formKey}/versions/${formVersionId}`)
  editRoot.value = applyFormDefaults(clonePlain(root), form.value.nodes)
  await nextTick()
  periodWatchReady = true
}

async function saveSnapshot(root: SemanticResourceSubmission): Promise<Planning> {
  if (!form.value || !viewingOriginal.value) {
    throw new Error(t('errors.generic'))
  }
  if (!planning.value) {
    throw new Error(t('errors.generic'))
  }
  const body: VersionedFormSubmissionRequest = {
    expectedContentVersion: planning.value.contentVersion,
    formVersionId: form.value.formVersionId,
    root: projectSemanticResource(root, form.value.nodes),
  }
  return api.request<Planning>(`/teacher/plannings/${planningId}`, { method: 'PUT', body })
}

async function saveManually(): Promise<void> {
  if (!editRoot.value) {
    return
  }
  acting.value = true
  errorMessage.value = ''
  submissionIssues.value = []
  try {
    if (!(await autosave.flush({ force: true }))) {
      return
    }
    resetPublicationFeedback()
    showSuccess(t('deliveries.planning.saved'))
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
  if (!canEdit.value || !autosave.enabled.value) {
    return
  }
  await autosave.flush({ notify: true })
}

async function focusPublicationIssue(): Promise<void> {
  activeTab.value = 'design'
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
        api.request<SemanticValidationResponse>(`/teacher/plannings/${planningId}/validate`, {
          method: 'POST',
        }),
      publish: () => api.request<Planning>(`/teacher/plannings/${planningId}/publish`, { method: 'POST' }),
    })
    if (result.status !== 'published') {
      if (result.status === 'invalid') {
        publicationIssues.value = result.issues
      }
      await handlePublicationFailure()
      return
    }
    planning.value = result.value
    publishOpen.value = false
    activeTab.value = 'design'
    showSuccess(t('deliveries.planning.published'))
    try {
      await navigateTo(localePath(`/teacher/plannings/${planningId}`), { replace: true })
      await loadForm(planning.value)
    } catch {
      form.value = null
      publishedFormUnavailable.value = true
    }
  } catch (error) {
    if (canEdit.value) {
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

async function archivePlanning(): Promise<void> {
  acting.value = true
  errorMessage.value = ''
  autosave.stop()
  try {
    await api.request<Planning>(`/teacher/plannings/${planningId}`, { method: 'DELETE' })
    archiveOpen.value = false
    await load(queryValue(route.query.revisionId))
  } catch (error) {
    if (canEdit.value) {
      autosave.start()
    }
    errorMessage.value = apiError(error)
  } finally {
    acting.value = false
  }
}

function openDevelopment(): void {
  selectedDevelopmentRevisionId.value = null
  developmentOpen.value = true
}

function closeDevelopment(): void {
  if (acting.value) {
    return
  }
  developmentOpen.value = false
  selectedDevelopmentRevisionId.value = null
}

async function createDevelopment(): Promise<void> {
  if (!planning.value) {
    return
  }
  acting.value = true
  errorMessage.value = ''
  try {
    const development = await api.request<Development>('/teacher/developments', {
      method: 'POST',
      body: {
        name: t('deliveries.development.generatedName', { planning: displayName.value }),
        planningId,
        revisionId: selectedDevelopmentRevisionId.value,
      },
    })
    await navigateTo(localePath(`/teacher/developments/${development.id}`))
  } catch (error) {
    errorMessage.value = apiError(error)
  } finally {
    acting.value = false
  }
}

async function openOriginal(): Promise<void> {
  if (canEdit.value && !(await autosave.flush())) {
    return
  }
  autosave.stop()
  activeTab.value = 'design'
  activeRevisionQuery = ''
  await navigateTo(localePath(`/teacher/plannings/${planningId}`), { replace: true })
  await load('')
}

async function viewRevision(revision: PlanningRevision): Promise<void> {
  if (canEdit.value && !(await autosave.flush())) {
    return
  }
  autosave.stop()
  activeTab.value = 'design'
  activeRevisionQuery = revision.id
  await navigateTo(
    { path: localePath(`/teacher/plannings/${planningId}`), query: { revisionId: revision.id } },
    { replace: true },
  )
  await load(revision.id)
}

function selectTab(key: string): void {
  if (key === 'design' || key === 'history') {
    activeTab.value = key
  }
}

async function prepareAssistantQuery(): Promise<boolean> {
  if (!canEdit.value || !autosave.enabled.value) {
    return true
  }
  return autosave.flush()
}

function queryValue(value: unknown): string {
  if (typeof value === 'string') {
    return value
  }
  if (Array.isArray(value) && typeof value[0] === 'string') {
    return value[0]
  }
  return ''
}

function planningYear(value: number | null): string | number {
  if (value === null) {
    return t('deliveries.list.notDefined')
  }
  return value
}

function statusLabel(): string {
  if (!planning.value) {
    return t('deliveries.list.draft')
  }
  return t(`deliveries.list.${planning.value.status.toLocaleLowerCase()}`)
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

function revisionTitle(revision: PlanningRevision): string {
  if (revision.name?.trim()) {
    return revision.name
  }
  return t('deliveries.planning.revision', { number: revision.number })
}

function parentLabel(revision: PlanningRevision): string {
  if (!revision.parentRevisionId || !planning.value) {
    return t('deliveries.planning.historyRoot')
  }
  const parent = planning.value.revisions.find((item) => item.id === revision.parentRevisionId)
  if (!parent) {
    return t('deliveries.planning.historyRoot')
  }
  return t('deliveries.planning.parent', { number: parent.number })
}

function developmentState(number: number | null): string {
  if (number === null) {
    return t('deliveries.planning.original')
  }
  return t('deliveries.planning.revision', { number })
}

function formatDate(value: string): string {
  return new Intl.DateTimeFormat(locale.value, { dateStyle: 'medium', timeStyle: 'short' }).format(
    new Date(value),
  )
}

function formatCreatedDate(value: string): string {
  const formatted = new Intl.DateTimeFormat(locale.value, { dateStyle: 'medium' }).format(new Date(value))
  return t('deliveries.list.createdAt', { date: formatted })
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
    t('deliveries.detail.invalidData'),
  )
}

function literalValue(resource: SemanticResourceSubmission | null, propertyIri: string): string {
  const value = resource?.properties[propertyIri]?.find((item) => item.kind === 'LITERAL')
  if (!value || value.kind !== 'LITERAL') {
    return ''
  }
  return String(value.literal ?? '')
}

function showSuccess(message: string): void {
  successMessage.value = message
  setTimeout(() => {
    if (successMessage.value === message) {
      successMessage.value = ''
    }
  }, 3200)
}

async function reloadLocalizedForm(): Promise<void> {
  const currentForm = form.value
  if (!currentForm || !planning.value) {
    return
  }
  const requestId = ++localizationRequest
  let formKey = 'planning'
  if (planning.value.selectedRevision) {
    formKey = 'planning-revision'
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

function openCopy(): void {
  copyName.value = academicCopyName(displayName.value, (name) =>
    t('deliveries.planning.copyGeneratedName', { name }),
  )
  copyOpen.value = true
}

async function copyPlanning(): Promise<void> {
  if (!planning.value || acting.value) {
    return
  }
  acting.value = true
  errorMessage.value = ''
  try {
    const copied = await api.request<Planning>(`/teacher/plannings/${planningId}/copy`, {
      method: 'POST',
      body: { name: copyName.value, revisionId: planning.value.selectedRevision?.id || null },
    })
    await navigateTo(localePath(`/teacher/plannings/${copied.id}`))
  } catch (error) {
    copyOpen.value = false
    errorMessage.value = apiError(error)
  } finally {
    acting.value = false
  }
}

function revisionAncestors(selected: PlanningRevision, revisions: PlanningRevision[]): PlanningRevision[] {
  const byId = new Map(revisions.map((item) => [item.id, item]))
  const chain: PlanningRevision[] = []
  const visited = new Set<string>([selected.id])
  let cursorId = selected.parentRevisionId
  while (cursorId && !visited.has(cursorId)) {
    visited.add(cursorId)
    const parent = byId.get(cursorId)
    if (!parent) {
      break
    }
    chain.push(parent)
    cursorId = parent.parentRevisionId
  }
  return chain.reverse()
}

const lineageNodes = computed<AcademicLineageNode[]>(() => {
  const current = planning.value
  if (!current) {
    return []
  }
  const nodes: AcademicLineageNode[] = [
    {
      id: `program-${current.programId}`,
      kind: 'program',
      eyebrow: t('deliveries.lineage.kinds.program'),
      label: current.programName?.trim() || t('programs.teacher.list.nameFallback'),
      to: localePath(`/teacher/programs/${current.programId}`),
      restricted: !current.programAccessRole,
    },
  ]

  const selected = current.selectedRevision
  if (!selected) {
    nodes.push({
      id: `planning-${current.id}`,
      kind: 'planning',
      eyebrow: t('deliveries.lineage.kinds.planning'),
      label: displayName.value,
      current: true,
    })
    return nodes
  }

  nodes.push({
    id: `planning-${current.id}`,
    kind: 'planning',
    eyebrow: t('deliveries.lineage.kinds.planning'),
    label: displayName.value,
    tag: t('deliveries.lineage.originalTag'),
    to: localePath(`/teacher/plannings/${current.id}`),
  })

  const ancestors = revisionAncestors(selected, current.revisions)
  if (ancestors.length) {
    nodes.push({
      id: `planning-revisions-${selected.id}`,
      kind: 'revision',
      eyebrow: t('deliveries.lineage.kinds.revision'),
      label: '',
      collapsedNodes: ancestors.map((rev) => ({
        id: `revision-${rev.id}`,
        kind: 'revision',
        eyebrow: t('deliveries.planning.revision', { number: rev.number }),
        label: lineageRevisionLabel(
          rev,
          current.name,
          t('deliveries.planning.revision', { number: rev.number }),
        ),
        to: { path: localePath(`/teacher/plannings/${current.id}`), query: { revisionId: rev.id } },
      })),
    })
  }

  nodes.push({
    id: `revision-${selected.id}`,
    kind: 'revision',
    eyebrow: t('deliveries.planning.revision', { number: selected.number }),
    label: lineageRevisionLabel(
      selected,
      current.name,
      t('deliveries.planning.revision', { number: selected.number }),
    ),
    current: true,
  })

  return nodes
})

watch(locale, () => {
  void reloadLocalizedForm()
})

watch(
  () => queryValue(route.query.revisionId),
  (next) => {
    if (next === activeRevisionQuery) {
      return
    }
    activeTab.value = 'design'
    void load(next)
  },
)

watch(academicPeriodSignature, (next, previous) => {
  if (!periodWatchReady || next === previous || !planningDatesSignature.value.replace('|', '')) {
    return
  }
  datesWhenWarned = planningDatesSignature.value
  periodDatesWarning.value = true
})

watch(planningDatesSignature, (next) => {
  if (periodDatesWarning.value && next !== datesWhenWarned) {
    periodDatesWarning.value = false
  }
})

onMounted(() => load())
onBeforeUnmount(autosave.dispose)
</script>

<template>
  <section class="academic-page">
    <div
      v-if="loading"
      class="courses-loading"
    >
      <span class="spinner brand" />
      {{ $t('deliveries.planning.loading') }}
    </div>

    <template v-else-if="planning">
      <TeachingWorkspaceShell
        :eyebrow="$t('deliveries.planning.eyebrow')"
        :title="displayName"
        :description="heroDescription"
        :status-label="statusLabel()"
        :back-to="localePath('/teacher/plannings')"
        :back-label="$t('deliveries.planning.back')"
        :tabs="tabs"
        :active-tab="activeTab"
        :lineage="lineageNodes"
        @select-tab="selectTab"
      >
        <template #actions>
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
            v-if="planning.status === 'DRAFT' && canManage && !contentLocked"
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
              {{ $t('deliveries.planning.publish') }}
            </button>
            <ActionInfoButton
              embedded
              :title="$t('programs.teacher.detail.publishHelpTitle')"
              :description="$t('deliveries.planning.publishText', { name: displayName })"
            />
          </div>
          <div
            v-if="planning.status !== 'ARCHIVED' && canManage && !contentLocked"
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
              {{ $t('deliveries.planning.archive') }}
            </button>
            <ActionInfoButton
              embedded
              :title="$t('programs.teacher.detail.archiveHelpTitle')"
              :description="$t('deliveries.planning.archiveText', { name: displayName })"
            />
          </div>
          <div
            v-if="canCreateDevelopment"
            class="split-action-btn is-primary"
          >
            <button
              class="primary-btn split-action-main"
              type="button"
              @click="openDevelopment"
            >
              <span
                class="material-symbols-rounded"
                aria-hidden="true"
              >
                play_circle
              </span>
              {{ $t('deliveries.planning.createDevelopment') }}
            </button>
            <ActionInfoButton
              embedded
              :title="$t('deliveries.planning.createDevelopmentHelpTitle')"
              :description="$t('deliveries.planning.createDevelopmentHelpText')"
            />
          </div>
          <div
            v-if="canCopy"
            class="split-action-btn is-secondary"
          >
            <button
              class="secondary-btn split-action-main"
              type="button"
              :disabled="acting"
              @click="openCopy"
            >
              <span
                class="material-symbols-rounded"
                aria-hidden="true"
              >
                content_copy
              </span>
              {{ $t('deliveries.planning.copy') }}
            </button>
            <ActionInfoButton
              embedded
              :title="$t('programs.teacher.detail.copyHelpTitle')"
              :description="$t('deliveries.planning.copyHelpInfo', { name: displayName })"
            />
          </div>
        </template>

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

        <section
          v-if="activeTab === 'design'"
          class="planning-design"
        >
          <header class="planning-state-header">
            <AppBadge variant="primary">{{ selectedStateLabel }}</AppBadge>
            <button
              v-if="!viewingOriginal"
              class="secondary-btn compact"
              type="button"
              @click="openOriginal"
            >
              {{ $t('deliveries.planning.viewOriginal') }}
            </button>
          </header>
          <div
            v-if="periodDatesWarning"
            class="period-date-warning"
            role="status"
          >
            <span
              class="material-symbols-rounded"
              aria-hidden="true"
            >
              event_busy
            </span>
            <p>{{ $t('deliveries.planning.periodDatesWarning') }}</p>
            <button
              class="icon-btn"
              type="button"
              :aria-label="$t('common.close')"
              @click="periodDatesWarning = false"
            >
              <span
                class="material-symbols-rounded"
                aria-hidden="true"
              >
                close
              </span>
            </button>
          </div>
          <p
            v-if="canEdit && form"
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
            v-if="publishedFormUnavailable"
            class="stale-content-notice"
            role="alert"
          >
            <p>{{ $t('deliveries.planning.publishedFormUnavailable') }}</p>
            <button
              class="primary-btn compact"
              type="button"
              @click="load('')"
            >
              {{ $t('collaboration.reload') }}
            </button>
          </div>
          <FormRenderer
            v-if="form && editRoot"
            ref="formRenderer"
            v-model="editRoot"
            :form="form"
            :mode="formMode"
            :disabled="!canEdit"
            :busy="acting || autosave.saving.value"
            :show-actions="canEdit"
            :autosave-enabled="autosaveSetting"
            :issues="runtimeIssues"
            :external-reference-options="programReferenceOptions"
            :submit-label="$t('deliveries.detail.save')"
            @submit="saveManually"
            @update:autosave-enabled="autosave.enabled.value = $event"
            @blur="saveOnBlur"
          />
        </section>

        <section
          v-if="activeTab === 'history'"
          class="planning-section panel"
        >
          <header class="planning-section-head">
            <div>
              <span class="eyebrow">{{ $t('deliveries.planning.historyEyebrow') }}</span>
              <h2>{{ $t('deliveries.planning.historyTitle') }}</h2>
              <p>{{ $t('deliveries.planning.historyText') }}</p>
            </div>
          </header>

          <div class="planning-history-list">
            <article
              class="planning-history-item"
              :class="{ current: viewingOriginal }"
            >
              <div class="revision-number compact original">
                <span class="material-symbols-rounded">event_note</span>
              </div>
              <div class="planning-history-copy">
                <div class="planning-history-title">
                  <h3>{{ $t('deliveries.planning.original') }}</h3>
                  <AppBadge
                    v-if="viewingOriginal"
                    variant="primary"
                  >
                    {{ $t('deliveries.planning.selectedRevision') }}
                  </AppBadge>
                </div>
                <p>{{ formatDate(planning.createdAt) }}</p>
                <p>{{ $t('deliveries.planning.originalHelp') }}</p>
              </div>
              <button
                class="secondary-btn"
                type="button"
                @click="openOriginal"
              >
                {{ $t('deliveries.planning.viewOriginal') }}
              </button>
            </article>

            <article
              v-for="revision in planning.revisions"
              :key="revision.id"
              class="planning-history-item"
              :class="{ current: revision.id === planning.selectedRevision?.id }"
            >
              <div class="revision-number compact">
                {{ $t('common.revisionBadge', { number: revision.number }) }}
              </div>
              <div class="planning-history-copy">
                <div class="planning-history-title">
                  <h3>{{ revisionTitle(revision) }}</h3>
                  <AppBadge
                    v-if="revision.id === planning.selectedRevision?.id"
                    variant="primary"
                  >
                    {{ $t('deliveries.planning.selectedRevision') }}
                  </AppBadge>
                </div>
                <p>{{ formatDate(revision.createdAt) }} · {{ revision.createdBy }}</p>
                <p>{{ parentLabel(revision) }}</p>
                <p v-if="revision.originDevelopmentName">
                  {{ $t('deliveries.planning.origin', { name: revision.originDevelopmentName }) }}
                </p>
                <p
                  v-if="revision.rationale"
                  class="planning-rationale"
                >
                  {{ revision.rationale }}
                </p>
              </div>
              <button
                class="secondary-btn"
                type="button"
                @click="viewRevision(revision)"
              >
                {{ $t('deliveries.planning.viewRevision') }}
              </button>
            </article>
          </div>

          <section class="planning-developments">
            <header class="planning-section-head compact-head">
              <div>
                <span class="eyebrow">{{ $t('deliveries.list.availableDevelopments') }}</span>
                <h2>{{ $t('deliveries.planning.developmentsTitle') }}</h2>
              </div>
            </header>
            <div
              v-if="planning.developments.length"
              class="planning-development-list"
            >
              <NuxtLink
                v-for="development in planning.developments"
                :key="development.id"
                class="planning-development-item"
                :to="localePath(`/teacher/developments/${development.id}`)"
              >
                <span>
                  <strong>{{ development.name }}</strong>
                  <small>{{ developmentState(development.currentRevisionNumber) }}</small>
                  <small
                    v-if="development.createdAt"
                    :title="formatDate(development.createdAt)"
                  >
                    {{ formatCreatedDate(development.createdAt) }}
                  </small>
                </span>
                <AppBadge :class="development.status.toLocaleLowerCase()">
                  {{ $t(`deliveries.development.status.${development.status.toLocaleLowerCase()}`) }}
                </AppBadge>
                <span
                  class="material-symbols-rounded"
                  aria-hidden="true"
                >
                  arrow_forward
                </span>
              </NuxtLink>
            </div>
            <p
              v-else
              class="muted-copy"
            >
              {{ $t('deliveries.list.noDevelopments') }}
            </p>
          </section>
        </section>
      </TeachingWorkspaceShell>

      <p
        v-if="errorMessage"
        class="panel-message is-error course-page-message"
      >
        {{ errorMessage }}
      </p>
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
          :to="localePath('/teacher/plannings')"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            arrow_back
          </span>
          {{ $t('deliveries.planning.back') }}
        </NuxtLink>
      </div>
    </div>

    <AcademicCopyDialog
      :open="copyOpen"
      :busy="acting"
      :title="$t('deliveries.planning.copyTitle')"
      :description="$t('deliveries.planning.copyHelp', { name: copyName })"
      :confirm-label="$t('deliveries.planning.copy')"
      @close="copyOpen = false"
      @confirm="copyPlanning"
    />

    <AppDialog
      :open="publishOpen"
      variant="confirmation"
      size="small"
      icon="publish"
      :title="$t('deliveries.planning.publishTitle')"
      :description="$t('deliveries.planning.publishText')"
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
          {{ $t('deliveries.planning.publishConfirm') }}
        </button>
      </template>
    </AppDialog>

    <AppDialog
      :open="archiveOpen"
      variant="confirmation"
      size="small"
      tone="danger"
      icon="archive"
      :title="$t('deliveries.planning.archiveTitle')"
      :description="$t('deliveries.planning.archiveText', { name: displayName })"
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
          @click="archivePlanning"
        >
          {{ $t('deliveries.planning.archiveConfirm') }}
        </button>
      </template>
    </AppDialog>

    <DevelopmentRevisionDialog
      v-if="planning"
      v-model="selectedDevelopmentRevisionId"
      :open="developmentOpen"
      :planning-name="displayName"
      :revisions="planning.revisions"
      :pending="acting"
      @close="closeDevelopment"
      @confirm="createDevelopment"
    />

    <PublicationIssuesDialog
      :open="publicationIssuesOpen"
      :title="$t('deliveries.detail.cannotPublishTitle')"
      :description="$t('deliveries.detail.cannotPublishText')"
      :confirm-label="$t('deliveries.detail.understood')"
      :messages="publicationIssues.map(validationMessage)"
      @close="closePublicationIssues"
    />

    <ClientOnly>
      <FormExportPdfModal
        v-if="form && editRoot && planning"
        v-model:open="exportPdfOpen"
        :form="form"
        :submission="editRoot"
        :title="displayName"
        :subtitle="selectedStateLabel"
        :resource-id="exportResourceId"
        :status="planning.status"
        :author="planning.ownerEmail"
        :published-at="planning.publishedAt"
      />
    </ClientOnly>

    <CollaborationDialog
      v-if="planning"
      v-model:open="collaborationOpen"
      resource-type="plannings"
      :resource-id="planningId"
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
.planning-design {
  display: grid;
  gap: 14px;
}

.stale-content-notice {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 18px;
  padding: 14px 16px;
  border: 1px solid color-mix(in srgb, var(--warning) 35%, transparent);
  border-radius: 14px;
  background: color-mix(in srgb, var(--warning) 10%, transparent);
}

.stale-content-notice p {
  flex: 1;
  margin: 0;
}

.planning-state-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.planning-section {
  padding: 26px;
}

.planning-section-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 20px;
  margin-bottom: 24px;
}

.planning-section-head.compact-head {
  margin: 0;
}

.planning-section-head h2 {
  margin: 5px 0 6px;
}

.planning-section-head p,
.muted-copy {
  margin: 0;
  color: var(--muted);
}

.revision-number {
  display: grid;
  place-items: center;
  width: 58px;
  height: 58px;
  border-radius: 16px;
  background: var(--bg-secondary);
  border: 1px solid var(--line-soft);
  color: var(--brand-primary);
  font-size: 1.05rem;
  font-weight: 800;
}

.revision-number.compact {
  width: 46px;
  height: 46px;
  border-radius: 13px;
}

.revision-number.original .material-symbols-rounded {
  font-size: 1.25rem;
}

.planning-history-list,
.planning-development-list {
  display: grid;
  gap: 12px;
}

.planning-history-item {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr) auto;
  gap: 16px;
  align-items: start;
  padding: 18px;
  border: 1px solid var(--line-soft);
  border-radius: 16px;
  background: var(--bg-secondary);
}

.planning-history-item.current {
  border-color: var(--brand-primary);
}

.planning-history-title {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}

.planning-history-title h3 {
  margin: 0;
  font-size: 1rem;
}

.planning-history-copy p {
  margin: 5px 0 0;
  color: var(--muted);
}

.planning-history-copy .planning-rationale {
  color: var(--text);
}

.planning-developments {
  display: grid;
  gap: 16px;
  margin-top: 30px;
  padding-top: 26px;
  border-top: 1px solid var(--line-soft);
}

.planning-development-item {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto auto;
  align-items: center;
  gap: 12px;
  padding: 14px 16px;
  border: 1px solid var(--line-soft);
  border-radius: 14px;
  color: inherit;
  text-decoration: none;
}

.planning-development-item:hover {
  border-color: var(--brand-primary);
  text-decoration: none;
}

.planning-development-item > span:first-child {
  display: grid;
  gap: 3px;
}

.planning-development-item small {
  color: var(--muted);
}

@media (width <= 760px) {
  .planning-history-item {
    grid-template-columns: auto minmax(0, 1fr);
  }

  .planning-history-item > button {
    grid-column: 1 / -1;
    justify-content: center;
  }

  .planning-development-item {
    grid-template-columns: minmax(0, 1fr) auto;
  }

  .planning-development-item > .material-symbols-rounded {
    display: none;
  }
}
</style>

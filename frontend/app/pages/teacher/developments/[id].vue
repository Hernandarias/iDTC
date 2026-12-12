<script setup lang="ts">
import { useDevelopmentRevision } from '~/composables/academic/useDevelopmentRevision'
import type { Development, LogbookEntry } from '~/types/development'
import type { FormRendererHandle, FormRendererMode } from '~/types/forms'
import type { AcademicLineageNode } from '~/types/lineage'
import type { PlanningRevision } from '~/types/planning'
import type { SemanticValidationResult } from '~/types/program'
import { academicCopyName } from '~/utils/academic-copy'
import { lineageRevisionLabel } from '~/utils/academic-lineage'
import { apiErrorBody } from '~/utils/api-error'
import { contextualValidationMessage } from '~/utils/semantic-validation'

type DevelopmentTab = 'currentPlanning' | 'history' | 'logbook' | 'dashboard'

definePageMeta({ layout: 'teacher', middleware: ['auth', 'teacher'] })

const api = useApi()
const route = useRoute()
const localePath = useLocalePath()
const { locale, t, te } = useI18n()
const developmentId = String(route.params.id)
const development = ref<Development | null>(null)
const activeTab = ref<DevelopmentTab>('currentPlanning')
const loading = ref(true)
const acting = ref(false)
const errorMessage = ref('')
const successMessage = ref('')
const activateOpen = ref(false)
const archiveOpen = ref(false)
const copyOpen = ref(false)
const copyName = ref('')
const renameOpen = ref(false)
const renameName = ref('')
const renameError = ref('')
const exportPdfOpen = ref(false)
const collaborationOpen = ref(false)
const contentLocked = ref(false)
const formRenderer = ref<FormRendererHandle | null>(null)
const logbookDate = ref(localDateTime(new Date()))
const editingDate = ref('')
const logbookDescription = ref('')
const editingEntryId = ref('')
const editingDescription = ref('')
const logbookDeleteTarget = ref<LogbookEntry | null>(null)
const logbookPage = ref(1)
const LOGBOOK_PAGE_SIZE = 7
const teacherAssistant = useTeacherAssistant()
teacherAssistant.register({ academicContext: computed(() => ({ developmentId })) })
const canManage = computed(() => development.value?.accessRole === 'OWNER')
const canCopy = computed(
  () =>
    development.value?.status !== 'DRAFT' &&
    development.value?.planningStatus === 'PUBLISHED' &&
    Boolean(development.value?.accessRole) &&
    !contentLocked.value,
)
const {
  form,
  root: editRoot,
  editable,
  rationale: revisionRationale,
  confirmationOpen: rationaleOpen,
  issues: revisionIssues,
  issuesOpen: revisionIssuesOpen,
  runtimeIssues,
  closeIssues: closeRevisionIssues,
  load: loadWorkspace,
  openConfirmation: openRationale,
  create: createRevision,
} = useDevelopmentRevision({
  developmentId,
  development,
  acting,
  contentLocked,
  errorMessage,
  describeError: apiError,
  focusIssue: focusRevisionIssue,
  onConflict: lockContent,
  onCreated: () => showSuccess(t('deliveries.development.revisionCreated')),
})
const readOnly = computed(() => !editable.value)
const revisionHelpKey = computed(() => {
  if (development.value?.status === 'ACTIVE') {
    return 'deliveries.development.revisionHelpActive'
  }
  return 'deliveries.development.revisionHelp'
})
const formMode = computed<FormRendererMode>(() => {
  if (readOnly.value) {
    return 'read'
  }
  return 'edit'
})

const tabs = computed(() => {
  const locked = development.value?.status === 'DRAFT'
  let currentPlanningLabel = t('deliveries.detail.tabs.currentPlanning')
  if (development.value && !development.value.currentRevision) {
    currentPlanningLabel = t('deliveries.planning.original')
  }
  return [
    {
      key: 'currentPlanning',
      label: currentPlanningLabel,
      icon: 'edit_note',
    },
    {
      key: 'history',
      label: t('deliveries.detail.tabs.history'),
      icon: 'account_tree',
    },
    {
      key: 'logbook',
      label: t('deliveries.detail.tabs.logbook'),
      icon: 'history_edu',
      locked,
    },
    {
      key: 'dashboard',
      label: t('deliveries.detail.tabs.dashboard'),
      icon: 'dashboard',
      locked,
    },
  ]
})

const logbookTotalPages = computed(() => {
  if (!development.value) {
    return 1
  }
  return Math.max(1, Math.ceil(development.value.logbook.length / LOGBOOK_PAGE_SIZE))
})

const pagedLogbook = computed(() => {
  if (!development.value) {
    return []
  }
  const start = (logbookPage.value - 1) * LOGBOOK_PAGE_SIZE
  return development.value.logbook.slice(start, start + LOGBOOK_PAGE_SIZE)
})

const orderedRevisions = computed(() => {
  if (!development.value) {
    return []
  }
  return development.value.revisionHistory
})

const developmentTitle = computed(() => {
  if (!development.value?.name.trim()) {
    return t('deliveries.development.nameFallback')
  }
  return development.value.name
})

const exportSubtitle = computed(() => {
  if (development.value?.currentRevision) {
    return t('deliveries.planning.revision', { number: development.value.currentRevision.number })
  }
  return t('deliveries.planning.original')
})

const heroDescription = computed(() => {
  if (!development.value) {
    return ''
  }
  let planningName = t('deliveries.list.nameFallback')
  if (development.value.planningName?.trim()) {
    planningName = development.value.planningName
  }
  const current = development.value.currentRevision
  const initial = development.value.initialRevision
  if (!current) {
    return t('deliveries.development.sourceOriginal', { planning: planningName })
  }
  if (!initial) {
    return t('deliveries.development.sourceFromOriginal', {
      planning: planningName,
      current: current.number,
    })
  }
  return t('deliveries.development.source', {
    planning: planningName,
    initial: initial.number,
    current: current.number,
  })
})

useHead({
  title: computed(() => {
    if (development.value) {
      return `${developmentTitle.value} · iDTC`
    }
    return `${t('deliveries.navigation')} · iDTC`
  }),
})

useAcademicContentGuard({
  path: `/teacher/developments/${developmentId}/content-state`,
  enabled: computed(() => !readOnly.value),
  busy: computed(() => acting.value),
  baseline: () => {
    if (!development.value) {
      return null
    }
    let token: string | null = null
    if (development.value.currentRevision) {
      token = development.value.currentRevision.id
    }
    return {
      token,
      status: development.value.status,
      accessRole: development.value.accessRole,
    }
  },
  onConflict: lockContent,
})

async function load(): Promise<void> {
  loading.value = true
  errorMessage.value = ''
  try {
    const loaded = await api.request<Development>(`/teacher/developments/${developmentId}`)
    development.value = loaded
    await loadWorkspace(loaded)
    if (loaded.status === 'ACTIVE') {
      activeTab.value = 'logbook'
    }
    normalizeLogbookPage()
  } catch (error) {
    errorMessage.value = apiError(error)
  } finally {
    loading.value = false
  }
}

function openRename(): void {
  renameName.value = development.value?.name || ''
  renameError.value = ''
  renameOpen.value = true
}

async function renameDevelopment(): Promise<void> {
  if (!renameName.value.trim() || acting.value) {
    return
  }
  acting.value = true
  renameError.value = ''
  try {
    const renamed = await api.request<Development>(`/teacher/developments/${developmentId}/name`, {
      method: 'PUT',
      body: { name: renameName.value.trim() },
    })
    if (development.value) {
      development.value.name = renamed.name
      development.value.updatedAt = renamed.updatedAt
    }
    renameOpen.value = false
    showSuccess(t('deliveries.development.renamed'))
  } catch (error) {
    renameError.value = apiError(error)
  } finally {
    acting.value = false
  }
}

async function activateDevelopment(): Promise<void> {
  acting.value = true
  errorMessage.value = ''
  try {
    const loaded = await api.request<Development>(`/teacher/developments/${developmentId}/activate`, {
      method: 'POST',
    })
    development.value = loaded
    activateOpen.value = false
    activeTab.value = 'logbook'
    showSuccess(t('deliveries.development.activated'))
  } catch (error) {
    errorMessage.value = apiError(error)
  } finally {
    acting.value = false
  }
}

async function archiveDevelopment(): Promise<void> {
  acting.value = true
  errorMessage.value = ''
  try {
    const loaded = await api.request<Development>(`/teacher/developments/${developmentId}`, {
      method: 'DELETE',
    })
    development.value = loaded
    await loadWorkspace(loaded)
    archiveOpen.value = false
    showSuccess(t('deliveries.development.archived'))
  } catch (error) {
    errorMessage.value = apiError(error)
  } finally {
    acting.value = false
  }
}

async function addLogbookEntry(): Promise<void> {
  if (!development.value || !logbookDescription.value.trim()) {
    return
  }
  acting.value = true
  errorMessage.value = ''
  try {
    const entry = await api.request<LogbookEntry>(`/teacher/developments/${developmentId}/logbook`, {
      method: 'POST',
      body: { description: logbookDescription.value.trim(), date: new Date(logbookDate.value).toISOString() },
    })
    development.value.logbook.unshift(entry)
    sortLogbook()
    logbookDescription.value = ''
    logbookPage.value = 1
    showSuccess(t('deliveries.detail.logbookSaved'))
  } catch (error) {
    errorMessage.value = apiError(error)
  } finally {
    acting.value = false
  }
}

function startEditingEntry(entry: LogbookEntry): void {
  editingEntryId.value = entry.id
  editingDescription.value = entry.description
  editingDate.value = localDateTime(new Date(entry.date))
}

function cancelEditingEntry(): void {
  editingEntryId.value = ''
  editingDescription.value = ''
}

async function updateLogbookEntry(): Promise<void> {
  if (!development.value || !editingEntryId.value || !editingDescription.value.trim()) {
    return
  }
  acting.value = true
  errorMessage.value = ''
  try {
    const entry = await api.request<LogbookEntry>(
      `/teacher/developments/${developmentId}/logbook/${editingEntryId.value}`,
      {
        method: 'PUT',
        body: {
          description: editingDescription.value.trim(),
          date: new Date(editingDate.value).toISOString(),
        },
      },
    )
    const index = development.value.logbook.findIndex((item) => item.id === entry.id)
    if (index >= 0) {
      development.value.logbook[index] = entry
    }
    sortLogbook()
    cancelEditingEntry()
    showSuccess(t('deliveries.detail.logbookUpdated'))
  } catch (error) {
    errorMessage.value = apiError(error)
  } finally {
    acting.value = false
  }
}

async function deleteLogbookEntry(): Promise<void> {
  if (!development.value || !logbookDeleteTarget.value) {
    return
  }
  const entryId = logbookDeleteTarget.value.id
  acting.value = true
  errorMessage.value = ''
  try {
    await api.request(`/teacher/developments/${developmentId}/logbook/${entryId}`, { method: 'DELETE' })
    development.value.logbook = development.value.logbook.filter((item) => item.id !== entryId)
    if (editingEntryId.value === entryId) {
      cancelEditingEntry()
    }
    logbookDeleteTarget.value = null
    normalizeLogbookPage()
    showSuccess(t('deliveries.detail.logbookDeleted'))
  } catch (error) {
    errorMessage.value = apiError(error)
  } finally {
    acting.value = false
  }
}

function selectTab(key: string): void {
  if (!isDevelopmentTab(key)) {
    return
  }
  if (development.value?.status === 'DRAFT' && (key === 'logbook' || key === 'dashboard')) {
    return
  }
  activeTab.value = key
}

function parentNumber(revision: PlanningRevision): number | null {
  if (!revision.parentRevisionId || !development.value) {
    return null
  }
  const parent = development.value.revisionHistory.find((item) => item.id === revision.parentRevisionId)
  if (!parent) {
    return null
  }
  return parent.number
}

function isDevelopmentTab(value: string): value is DevelopmentTab {
  return ['currentPlanning', 'history', 'logbook', 'dashboard'].includes(value)
}

function statusLabel(): string {
  if (!development.value) {
    return t('deliveries.development.status.draft')
  }
  return t(`deliveries.development.status.${development.value.status.toLocaleLowerCase()}`)
}

function lockContent(): void {
  if (contentLocked.value) {
    return
  }
  contentLocked.value = true
  rationaleOpen.value = false
}

function reloadPage(): void {
  window.location.reload()
}

function authorLabel(entry: LogbookEntry): string {
  const names = [entry.author.firstName, entry.author.lastName].filter(Boolean).join(' ')
  if (names && entry.author.email) {
    return `${names} · ${entry.author.email}`
  }
  if (entry.author.email) {
    return entry.author.email
  }
  return t('common.notAvailable')
}

function localDateTime(date: Date): string {
  const local = new Date(date.getTime() - date.getTimezoneOffset() * 60000)
  return local.toISOString().slice(0, 16)
}

function sortLogbook(): void {
  development.value?.logbook.sort((first, second) => Date.parse(second.date) - Date.parse(first.date))
}

function formatDate(value: string | null): string {
  if (!value) {
    return t('deliveries.list.notDefined')
  }
  return new Intl.DateTimeFormat(locale.value, {
    dateStyle: 'medium',
    timeStyle: 'short',
  }).format(new Date(value))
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

function validationMessage(issue: SemanticValidationResult): string {
  return contextualValidationMessage(
    issue,
    form.value?.nodes || [],
    locale.value,
    t('deliveries.detail.invalidData'),
  )
}

function normalizeLogbookPage(): void {
  if (logbookPage.value > logbookTotalPages.value) {
    logbookPage.value = logbookTotalPages.value
  }
  if (logbookPage.value < 1) {
    logbookPage.value = 1
  }
}

function showSuccess(message: string): void {
  successMessage.value = message
  setTimeout(() => {
    if (successMessage.value === message) {
      successMessage.value = ''
    }
  }, 3200)
}

async function focusRevisionIssue(): Promise<void> {
  activeTab.value = 'currentPlanning'
  await nextTick()
  await formRenderer.value?.focusIssue(runtimeIssues.value.find((issue) => issue.severity === 'VIOLATION'))
}

function openCopy(): void {
  copyName.value = academicCopyName(developmentTitle.value, (name) =>
    t('deliveries.development.copyGeneratedName', { name }),
  )
  copyOpen.value = true
}

async function copyDevelopment(): Promise<void> {
  if (!development.value || acting.value) {
    return
  }
  acting.value = true
  errorMessage.value = ''
  try {
    const copied = await api.request<Development>(`/teacher/developments/${developmentId}/copy`, {
      method: 'POST',
      body: { name: copyName.value },
    })
    await navigateTo(localePath(`/teacher/developments/${copied.id}`))
  } catch (error) {
    copyOpen.value = false
    errorMessage.value = apiError(error)
  } finally {
    acting.value = false
  }
}

const lineageNodes = computed<AcademicLineageNode[]>(() => {
  const current = development.value
  if (!current) {
    return []
  }
  const planningRestricted = !current.planningAccessRole
  let planningTag: string | undefined
  if (current.currentRevision) {
    planningTag = t('deliveries.lineage.originalTag')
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
    {
      id: `planning-${current.planningId}`,
      kind: 'planning',
      eyebrow: t('deliveries.lineage.kinds.planning'),
      label: current.planningName?.trim() || t('deliveries.list.nameFallback'),
      tag: planningTag,
      to: localePath(`/teacher/plannings/${current.planningId}`),
      restricted: planningRestricted,
    },
  ]

  const currentRev =
    current.currentRevision || current.revisionHistory[current.revisionHistory.length - 1] || null
  if (currentRev) {
    const previousRevs = current.revisionHistory.filter((rev) => rev.id !== currentRev.id)
    if (previousRevs.length) {
      nodes.push({
        id: `development-revisions-${currentRev.id}`,
        kind: 'revision',
        eyebrow: t('deliveries.lineage.kinds.revision'),
        label: '',
        collapsedNodes: previousRevs.map((rev) => ({
          id: `revision-${rev.id}`,
          kind: 'revision',
          eyebrow: t('deliveries.planning.revision', { number: rev.number }),
          label: lineageRevisionLabel(
            rev,
            current.planningName,
            t('deliveries.planning.revision', { number: rev.number }),
          ),
          to: { path: localePath(`/teacher/plannings/${current.planningId}`), query: { revisionId: rev.id } },
          restricted: planningRestricted,
        })),
      })
    }

    nodes.push({
      id: `revision-${currentRev.id}`,
      kind: 'revision',
      eyebrow: t('deliveries.planning.revision', { number: currentRev.number }),
      label: lineageRevisionLabel(
        currentRev,
        current.planningName,
        t('deliveries.planning.revision', { number: currentRev.number }),
      ),
      tag: t('deliveries.lineage.currentTag'),
      to: {
        path: localePath(`/teacher/plannings/${current.planningId}`),
        query: { revisionId: currentRev.id },
      },
      restricted: planningRestricted,
    })
  }

  nodes.push({
    id: `development-${current.id}`,
    kind: 'development',
    eyebrow: t('deliveries.lineage.kinds.development'),
    label: developmentTitle.value,
    current: true,
  })

  return nodes
})

onMounted(load)
</script>

<template>
  <section class="academic-page">
    <div
      v-if="loading"
      class="courses-loading"
    >
      <span class="spinner brand" />
      {{ $t('deliveries.development.loading') }}
    </div>

    <template v-else-if="development">
      <TeachingWorkspaceShell
        :eyebrow="$t('deliveries.development.eyebrow')"
        :title="developmentTitle"
        :description="heroDescription"
        :status-label="statusLabel()"
        :back-to="localePath('/teacher/plannings')"
        :back-label="$t('deliveries.development.back')"
        :tabs="tabs"
        :active-tab="activeTab"
        :lineage="lineageNodes"
        @select-tab="selectTab"
      >
        <template #actions>
          <button
            v-if="form && editRoot && development"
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
          <button
            v-if="development.status === 'DRAFT' && canManage && !contentLocked"
            class="primary-btn"
            type="button"
            @click="activateOpen = true"
          >
            <span
              class="material-symbols-rounded"
              aria-hidden="true"
            >
              play_circle
            </span>
            {{ $t('deliveries.development.activate') }}
          </button>
          <button
            v-if="development.status !== 'ARCHIVED' && canManage && !contentLocked"
            class="secondary-btn"
            type="button"
            :disabled="acting"
            @click="openRename"
          >
            <span
              class="material-symbols-rounded"
              aria-hidden="true"
            >
              edit
            </span>
            {{ $t('deliveries.development.rename') }}
          </button>
          <div
            v-if="development.status !== 'ARCHIVED' && canManage && !contentLocked"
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
              {{ $t('deliveries.development.archive') }}
            </button>
            <ActionInfoButton
              embedded
              :title="$t('programs.teacher.detail.archiveHelpTitle')"
              :description="$t('deliveries.development.archiveText', { name: developmentTitle })"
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
              {{ $t('deliveries.development.copy') }}
            </button>
            <ActionInfoButton
              embedded
              :title="$t('programs.teacher.detail.copyHelpTitle')"
              :description="$t('deliveries.development.copyHelpInfo', { name: developmentTitle })"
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

        <FormRenderer
          v-if="activeTab === 'currentPlanning' && form && editRoot"
          ref="formRenderer"
          v-model="editRoot"
          :form="form"
          :mode="formMode"
          :disabled="readOnly"
          :busy="acting"
          :issues="runtimeIssues"
          :show-actions="!readOnly"
          :submit-label="$t('deliveries.development.createRevision')"
          @submit="openRationale"
        />

        <section
          v-else-if="activeTab === 'history'"
          class="academic-panel planning-history-panel"
        >
          <div class="academic-section-head compact-head">
            <div>
              <span class="eyebrow">{{ $t('deliveries.development.historyEyebrow') }}</span>
              <h2>{{ $t('deliveries.development.historyTitle') }}</h2>
              <p>{{ $t('deliveries.development.historyText') }}</p>
            </div>
          </div>
          <div class="version-resource-list version-branch-list">
            <article
              v-if="!development.initialRevision"
              class="version-resource-card original-planning-card"
              :class="{ selected: !development.currentRevision }"
            >
              <span class="version-dot published" />
              <div>
                <div class="version-title-row">
                  <h3>{{ $t('deliveries.planning.original') }}</h3>
                  <span class="version-state draft">
                    {{ $t('deliveries.development.initialRevision') }}
                  </span>
                  <span
                    v-if="!development.currentRevision"
                    class="version-state published"
                  >
                    {{ $t('deliveries.development.currentRevision') }}
                  </span>
                </div>
              </div>
            </article>
            <article
              v-for="revision in orderedRevisions"
              :key="revision.id"
              class="version-resource-card"
              :class="{ selected: revision.id === development.currentRevision?.id }"
            >
              <span class="version-dot published" />
              <div>
                <div class="version-title-row">
                  <h3>{{ $t('deliveries.planning.revision', { number: revision.number }) }}</h3>
                  <span
                    v-if="revision.id === development.initialRevision?.id"
                    class="version-state draft"
                  >
                    {{ $t('deliveries.development.initialRevision') }}
                  </span>
                  <span
                    v-if="revision.id === development.currentRevision?.id"
                    class="version-state published"
                  >
                    {{ $t('deliveries.development.currentRevision') }}
                  </span>
                </div>
                <p v-if="revision.rationale">{{ revision.rationale }}</p>
                <p v-else-if="revision.originDevelopmentName">
                  {{ $t('deliveries.planning.origin', { name: revision.originDevelopmentName }) }}
                </p>
                <p v-else>{{ $t('deliveries.planning.revisionWithoutComment') }}</p>
                <small>{{ formatDate(revision.createdAt) }}</small>
                <small v-if="parentNumber(revision)">
                  {{ $t('deliveries.planning.parent', { number: parentNumber(revision) }) }}
                </small>
              </div>
            </article>
          </div>
        </section>

        <section
          v-else-if="activeTab === 'logbook'"
          class="academic-panel logbook-panel"
        >
          <header class="logbook-head">
            <span class="eyebrow">{{ $t('deliveries.detail.tabs.logbook') }}</span>
            <h2>{{ $t('deliveries.detail.logbookTitle') }}</h2>
            <p v-if="development.status === 'ACTIVE'">{{ $t('deliveries.detail.logbookHelp') }}</p>
            <p v-else>{{ $t('deliveries.detail.logbookArchivedHelp') }}</p>
          </header>

          <form
            v-if="development.status === 'ACTIVE' && !contentLocked"
            class="logbook-composer"
            @submit.prevent="addLogbookEntry"
          >
            <div class="logbook-composer-title">
              <span
                class="material-symbols-rounded"
                aria-hidden="true"
              >
                add_notes
              </span>
              <div>
                <strong>{{ $t('deliveries.detail.logbookNewTitle') }}</strong>
                <small>{{ $t('deliveries.detail.logbookNewText') }}</small>
              </div>
            </div>
            <DevelopmentLogbookFields
              v-model:date="logbookDate"
              v-model:description="logbookDescription"
              :disabled="acting"
            />
            <footer class="logbook-composer-footer">
              <small>{{ $t('deliveries.detail.logbookHelp') }}</small>
              <button
                class="primary-btn"
                type="submit"
                :disabled="acting || !logbookDescription.trim()"
              >
                <span
                  v-if="acting"
                  class="spinner"
                />
                {{ $t('deliveries.detail.logbookAdd') }}
              </button>
            </footer>
          </form>

          <ol
            v-if="pagedLogbook.length"
            class="logbook-list"
          >
            <li
              v-for="entry in pagedLogbook"
              :key="entry.id"
            >
              <span
                class="logbook-timeline-mark material-symbols-rounded"
                aria-hidden="true"
              >
                notes
              </span>
              <article
                class="logbook-entry-content"
                :class="{ 'is-editing': editingEntryId === entry.id }"
              >
                <form
                  v-if="editingEntryId === entry.id"
                  class="logbook-editor"
                  @submit.prevent="updateLogbookEntry"
                >
                  <div class="logbook-composer-title">
                    <span
                      class="material-symbols-rounded"
                      aria-hidden="true"
                    >
                      edit_note
                    </span>
                    <strong>{{ $t('deliveries.detail.logbookEdit') }}</strong>
                  </div>
                  <DevelopmentLogbookFields
                    v-model:date="editingDate"
                    v-model:description="editingDescription"
                    :disabled="acting"
                  />
                  <div class="inline-actions logbook-editor-actions">
                    <button
                      class="secondary-btn"
                      type="button"
                      @click="cancelEditingEntry"
                    >
                      {{ $t('common.cancel') }}
                    </button>
                    <button
                      class="primary-btn"
                      type="submit"
                      :disabled="acting || !editingDescription.trim() || !editingDate"
                    >
                      {{ $t('deliveries.detail.logbookSaveEdit') }}
                    </button>
                  </div>
                </form>
                <template v-else>
                  <p>{{ entry.description }}</p>
                  <footer class="logbook-entry-footer">
                    <span class="logbook-entry-author">
                      <strong>{{ authorLabel(entry) }}</strong>
                      <time>{{ formatDate(entry.date) }}</time>
                    </span>
                    <div
                      v-if="development.status === 'ACTIVE' && entry.editable && !contentLocked"
                      class="logbook-entry-actions"
                    >
                      <button
                        class="icon-btn"
                        type="button"
                        :aria-label="$t('deliveries.detail.logbookEdit')"
                        @click="startEditingEntry(entry)"
                      >
                        <span
                          class="material-symbols-rounded"
                          aria-hidden="true"
                        >
                          edit
                        </span>
                      </button>
                      <button
                        class="icon-btn danger-text"
                        type="button"
                        :aria-label="$t('deliveries.detail.logbookDelete')"
                        @click="logbookDeleteTarget = entry"
                      >
                        <span
                          class="material-symbols-rounded"
                          aria-hidden="true"
                        >
                          delete
                        </span>
                      </button>
                    </div>
                  </footer>
                </template>
              </article>
            </li>
          </ol>
          <p
            v-else
            class="logbook-empty"
          >
            {{ $t('deliveries.detail.logbookEmpty') }}
          </p>

          <nav
            v-if="logbookTotalPages > 1"
            class="logbook-pagination"
          >
            <button
              class="secondary-btn compact"
              type="button"
              :disabled="logbookPage <= 1"
              @click="logbookPage--"
            >
              {{ $t('deliveries.list.previous') }}
            </button>
            <span>{{ logbookPage }} / {{ logbookTotalPages }}</span>
            <button
              class="secondary-btn compact"
              type="button"
              :disabled="logbookPage >= logbookTotalPages"
              @click="logbookPage++"
            >
              {{ $t('deliveries.list.next') }}
            </button>
          </nav>
        </section>

        <DevelopmentDashboard
          v-else-if="activeTab === 'dashboard'"
          :development-id="development.id"
          :can-manage-moodle="canManage && development.status === 'ACTIVE'"
        />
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
          {{ $t('deliveries.development.back') }}
        </NuxtLink>
      </div>
    </div>

    <AppDialog
      :open="rationaleOpen"
      class="revision-rationale-dialog"
      variant="confirmation"
      size="medium"
      icon="account_tree"
      :title="$t('deliveries.development.createRevision')"
      :description="$t(revisionHelpKey)"
      :close-disabled="acting"
      @close="rationaleOpen = false"
    >
      <label class="field">
        <span>{{ $t('deliveries.development.revisionRationale') }}</span>
        <textarea
          v-model="revisionRationale"
          class="textarea"
          rows="4"
          maxlength="2000"
        />
        <small>{{ $t('deliveries.development.revisionRationaleHelp') }}</small>
      </label>
      <template #footer>
        <button
          class="secondary-btn"
          type="button"
          :disabled="acting"
          @click="rationaleOpen = false"
        >
          {{ $t('common.cancel') }}
        </button>
        <button
          class="primary-btn"
          type="button"
          :disabled="acting || !revisionRationale.trim()"
          @click="createRevision"
        >
          <span
            v-if="acting"
            class="spinner"
          />
          {{ $t('deliveries.development.createRevision') }}
        </button>
      </template>
    </AppDialog>

    <PublicationIssuesDialog
      :open="revisionIssuesOpen"
      :title="$t('deliveries.detail.cannotPublishTitle')"
      :description="$t('deliveries.detail.cannotPublishText')"
      :confirm-label="$t('deliveries.detail.understood')"
      :messages="revisionIssues.map(validationMessage)"
      @close="closeRevisionIssues"
    />

    <AcademicCopyDialog
      :open="copyOpen"
      :busy="acting"
      :title="$t('deliveries.development.copyTitle')"
      :description="$t('deliveries.development.copyHelp', { name: copyName })"
      :confirm-label="$t('deliveries.development.copy')"
      @close="copyOpen = false"
      @confirm="copyDevelopment"
    />

    <AppDialog
      :open="renameOpen"
      size="small"
      icon="edit"
      :title="$t('deliveries.development.renameTitle')"
      :close-disabled="acting"
      form
      @close="renameOpen = false"
      @submit="renameDevelopment"
    >
      <label class="field">
        <span>{{ $t('deliveries.development.nameLabel') }}</span>
        <input
          v-model="renameName"
          class="input"
          type="text"
          maxlength="200"
          required
          :disabled="acting"
        />
      </label>
      <p
        v-if="renameError"
        class="panel-message is-error"
        role="alert"
      >
        {{ renameError }}
      </p>
      <template #footer>
        <button
          class="secondary-btn"
          type="button"
          :disabled="acting"
          @click="renameOpen = false"
        >
          {{ $t('common.cancel') }}
        </button>
        <button
          class="primary-btn"
          type="submit"
          :disabled="acting || !renameName.trim()"
        >
          {{ $t('common.save') }}
        </button>
      </template>
    </AppDialog>

    <AppDialog
      :open="activateOpen"
      variant="confirmation"
      size="small"
      icon="play_circle"
      :title="$t('deliveries.development.activateTitle')"
      :description="$t('deliveries.development.activateText')"
      :close-disabled="acting"
      @close="activateOpen = false"
    >
      <template #footer>
        <button
          class="secondary-btn"
          type="button"
          @click="activateOpen = false"
        >
          {{ $t('common.cancel') }}
        </button>
        <button
          class="primary-btn"
          type="button"
          :disabled="acting"
          @click="activateDevelopment"
        >
          {{ $t('deliveries.development.activateConfirm') }}
        </button>
      </template>
    </AppDialog>

    <AppDialog
      :open="archiveOpen"
      variant="confirmation"
      size="small"
      tone="danger"
      icon="archive"
      :title="$t('deliveries.development.archiveTitle')"
      :description="$t('deliveries.development.archiveText', { name: development?.name })"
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
          @click="archiveDevelopment"
        >
          {{ $t('deliveries.development.archiveConfirm') }}
        </button>
      </template>
    </AppDialog>

    <AppDialog
      :open="Boolean(logbookDeleteTarget)"
      variant="confirmation"
      size="small"
      tone="danger"
      icon="delete"
      :title="$t('deliveries.detail.logbookDeleteTitle')"
      :description="$t('deliveries.detail.logbookDeleteText')"
      :close-disabled="acting"
      @close="logbookDeleteTarget = null"
    >
      <template #footer>
        <button
          class="secondary-btn"
          type="button"
          @click="logbookDeleteTarget = null"
        >
          {{ $t('common.cancel') }}
        </button>
        <button
          class="danger-btn"
          type="button"
          :disabled="acting"
          @click="deleteLogbookEntry"
        >
          {{ $t('deliveries.detail.logbookDeleteConfirm') }}
        </button>
      </template>
    </AppDialog>

    <ClientOnly>
      <FormExportPdfModal
        v-if="form && editRoot && development"
        v-model:open="exportPdfOpen"
        :form="form"
        :submission="editRoot"
        :title="developmentTitle"
        :subtitle="exportSubtitle"
        :resource-id="developmentId"
        :status="development.status"
        :author="development.ownerEmail"
        :published-at="development.updatedAt"
        :version-info="`v${form.formVersionId}`"
      />
    </ClientOnly>

    <CollaborationDialog
      v-if="development"
      v-model:open="collaborationOpen"
      resource-type="developments"
      :resource-id="developmentId"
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
.version-resource-card.selected {
  border-color: var(--brand-primary);
  box-shadow: 0 0 0 2px color-mix(in srgb, var(--brand-primary) 8%, transparent);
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

.original-planning-card {
  border-style: dashed;
}

.dashboard-panel {
  display: grid;
  min-height: 360px;
  place-items: center;
  align-content: center;
  gap: 12px;
  padding: 48px;
  text-align: center;
}

.dashboard-panel h2,
.dashboard-panel p {
  max-width: 620px;
  margin: 0;
}

.dashboard-panel p {
  color: var(--muted);
  line-height: 1.55;
}

.operations-icon {
  display: grid;
  width: 58px;
  height: 58px;
  place-items: center;
  border-radius: 18px;
  background: color-mix(in srgb, var(--brand-primary) 11%, transparent);
  color: var(--brand-primary);
  font-size: 2rem;
}

.logbook-panel {
  display: block;
  width: 100%;
  min-height: 360px;
  padding: 28px 30px;
  text-align: left;
}

.logbook-head {
  display: block;
  width: 100%;
  margin: 0;
}

.logbook-head h2 {
  margin: 4px 0 5px;
}

.logbook-head p {
  max-width: none;
  margin: 0;
  color: var(--muted);
}

.logbook-composer {
  display: grid;
  gap: 16px;
  width: 100%;
  margin: 22px 0 28px;
  padding: 20px;
  border: 1px solid var(--line);
  border-radius: 18px;
  background: linear-gradient(135deg, var(--bg-secondary), var(--panel));
  box-shadow: 0 10px 30px color-mix(in srgb, var(--brand-primary-strong) 5%, transparent);
}

.logbook-composer-title {
  display: flex;
  align-items: center;
  gap: 10px;
}

.logbook-composer-title > span {
  display: grid;
  place-items: center;
  flex: 0 0 36px;
  width: 36px;
  height: 36px;
  border-radius: 12px;
  background: color-mix(in srgb, var(--brand-primary) 10%, transparent);
  color: var(--brand-primary);
}

.logbook-composer-title > div {
  min-width: 0;
}

.logbook-composer-title strong,
.logbook-composer-title small {
  display: block;
}

.logbook-composer-title small {
  margin-top: 2px;
  color: var(--muted);
}

.logbook-composer-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
}

.logbook-composer-footer small {
  color: var(--muted);
}

.logbook-list {
  position: relative;
  display: grid;
  width: 100%;
  gap: 14px;
  padding: 0;
  margin: 0;
  list-style: none;
}

.logbook-list::before {
  position: absolute;
  top: 20px;
  bottom: 20px;
  left: 19px;
  width: 2px;
  background: var(--line-soft);
  content: '';
}

.logbook-list li {
  position: relative;
  display: grid;
  grid-template-columns: 40px minmax(0, 1fr);
  gap: 12px;
  width: 100%;
}

.logbook-timeline-mark {
  z-index: 1;
  display: grid;
  width: 40px;
  height: 40px;
  place-items: center;
  border: 1px solid var(--line);
  border-radius: 13px;
  background: var(--panel);
  color: var(--brand-primary);
}

.logbook-entry-content {
  min-width: 0;
  padding: 17px 18px;
  border: 1px solid var(--line-soft);
  border-radius: 16px;
  background: var(--bg-secondary);
}

.logbook-list p {
  max-width: none;
  margin: 0 0 12px;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  line-height: 1.55;
}

.logbook-list time,
.logbook-empty {
  color: var(--muted);
  font-size: 0.78rem;
}

.logbook-entry-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
}

.logbook-entry-author {
  display: grid;
  gap: 3px;
  font-size: 0.78rem;
}

.logbook-entry-actions {
  display: flex;
  align-items: center;
  gap: 6px;
}

.logbook-entry-content.is-editing {
  background: var(--panel);
  border-color: color-mix(in srgb, var(--brand-primary) 24%, var(--line));
}

.logbook-editor {
  display: grid;
  min-width: 0;
  gap: 18px;
}

.logbook-editor-actions {
  justify-content: flex-end;
  padding-top: 14px;
  border-top: 1px solid var(--line-soft);
}

@media (width <= 640px) {
  .logbook-editor-actions {
    flex-wrap: wrap;
  }

  .logbook-editor-actions button {
    flex: 1;
  }
}

.logbook-pagination {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 14px;
  margin-top: 22px;
}

.revision-rationale-dialog .field {
  width: 100%;
  text-align: left;
}

.revision-rationale-dialog .field small {
  color: var(--muted);
  font-weight: 500;
}

.validation-summary-list {
  width: 100%;
  margin: 0;
  text-align: left;
}

@media (width <= 760px) {
  .logbook-panel {
    padding: 20px 16px;
  }

  .logbook-composer-footer,
  .logbook-entry-footer {
    align-items: stretch;
    flex-direction: column;
  }

  .logbook-list::before {
    display: none;
  }

  .logbook-list li {
    grid-template-columns: 1fr;
  }

  .logbook-timeline-mark {
    display: none;
  }
}
</style>

<script setup lang="ts">
import type { ApiErrorBody } from '~/types/auth'
import type { Development, DevelopmentStatus } from '~/types/development'
import type { Planning, PlanningDevelopmentSummary, PlanningPage, PlanningSummary } from '~/types/planning'
import type { PublicationStatus } from '~/types/program'

definePageMeta({ layout: 'teacher', middleware: ['auth', 'teacher'] })

const api = useApi()
const localePath = useLocalePath()
const { locale, t, te } = useI18n()
const STATUS_FILTER_STORAGE_KEY = 'idtc.filter.plannings.statuses'
const DEVELOPMENT_STATUS_FILTER_STORAGE_KEY = 'idtc.filter.plannings.developmentStatuses'
const DEFAULT_STATUSES: PublicationStatus[] = ['DRAFT', 'PUBLISHED']
const VALID_STATUSES: PublicationStatus[] = ['DRAFT', 'PUBLISHED', 'ARCHIVED']
const DEFAULT_DEVELOPMENT_STATUSES: DevelopmentStatus[] = ['DRAFT', 'ACTIVE']
const VALID_DEVELOPMENT_STATUSES: DevelopmentStatus[] = ['DRAFT', 'ACTIVE', 'ARCHIVED']

const plannings = ref<PlanningPage>({ items: [], page: 0, size: 6, totalItems: 0, totalPages: 0 })
const search = ref('')
const statuses = ref<PublicationStatus[]>([...DEFAULT_STATUSES])
const developmentStatuses = ref<DevelopmentStatus[]>([...DEFAULT_DEVELOPMENT_STATUSES])
const statusOptions = computed(() => [
  { value: 'DRAFT' as PublicationStatus, label: t('deliveries.list.draft') },
  { value: 'PUBLISHED' as PublicationStatus, label: t('deliveries.list.published') },
  { value: 'ARCHIVED' as PublicationStatus, label: t('deliveries.list.archived') },
])
const developmentStatusOptions = computed(() => [
  { value: 'DRAFT' as DevelopmentStatus, label: t('deliveries.list.developmentStatus.draft') },
  { value: 'ACTIVE' as DevelopmentStatus, label: t('deliveries.list.developmentStatus.active') },
  { value: 'ARCHIVED' as DevelopmentStatus, label: t('deliveries.list.developmentStatus.archived') },
])
const emptyMessagePrefix = computed(() => {
  if (search.value.trim() || statuses.value.length < VALID_STATUSES.length) {
    return 'deliveries.list.filteredEmpty'
  }
  return 'deliveries.list.empty'
})
const loading = ref(true)
const acting = ref(false)
const errorMessage = ref('')
const selectedPlanning = ref<PlanningSummary | null>(null)
const planningDetails = ref<Planning | null>(null)
const selectedRevisionId = ref<string | null>(null)
const loadingRevisions = ref(false)
const filtersReady = ref(false)
let debounce: ReturnType<typeof setTimeout> | undefined

useHead({ title: computed(() => `${t('deliveries.list.title')} · iDTC`) })

function readStoredList<T extends string>(storageKey: string, defaults: T[], valid: T[]): T[] {
  try {
    const raw = sessionStorage.getItem(storageKey)
    if (raw === null) {
      return [...defaults]
    }
    const parsed: unknown = JSON.parse(raw)
    if (!Array.isArray(parsed)) {
      return [...defaults]
    }
    const unique: T[] = []
    for (const item of parsed) {
      if (typeof item === 'string' && valid.includes(item as T) && !unique.includes(item as T)) {
        unique.push(item as T)
      }
    }
    return unique
  } catch {
    return [...defaults]
  }
}

function saveStoredList<T extends string>(storageKey: string, value: T[]): void {
  try {
    sessionStorage.setItem(storageKey, JSON.stringify(value))
  } catch {
    //el filtro sigue operativo si la sesión no puede guardarlo
  }
}

let loadSequence = 0

async function load(page = 0): Promise<void> {
  const sequence = ++loadSequence
  loading.value = true
  errorMessage.value = ''
  if (statuses.value.length === 0) {
    plannings.value = { items: [], page: 0, size: plannings.value.size, totalItems: 0, totalPages: 0 }
    loading.value = false
    return
  }
  try {
    const query = new URLSearchParams({ page: String(page), size: String(plannings.value.size) })
    if (search.value.trim()) {
      query.set('search', search.value.trim())
    }
    for (const value of statuses.value) {
      query.append('status', value)
    }
    const response = await api.request<PlanningPage>(`/teacher/plannings?${query}`)
    if (sequence !== loadSequence) {
      return
    }
    plannings.value = response
  } catch (error) {
    if (sequence !== loadSequence) {
      return
    }
    errorMessage.value = apiError(error)
  } finally {
    if (sequence === loadSequence) {
      loading.value = false
    }
  }
}

async function openDevelopment(planning: PlanningSummary): Promise<void> {
  selectedPlanning.value = planning
  planningDetails.value = null
  selectedRevisionId.value = null
  loadingRevisions.value = true
  errorMessage.value = ''
  try {
    planningDetails.value = await api.request<Planning>(`/teacher/plannings/${planning.id}`)
  } catch (error) {
    selectedPlanning.value = null
    errorMessage.value = apiError(error)
  } finally {
    loadingRevisions.value = false
  }
}

async function createDevelopment(): Promise<void> {
  if (!selectedPlanning.value) {
    return
  }
  acting.value = true
  errorMessage.value = ''
  try {
    const development = await api.request<Development>('/teacher/developments', {
      method: 'POST',
      body: {
        name: t('deliveries.development.generatedName', {
          planning: planningName(selectedPlanning.value),
        }),
        planningId: selectedPlanning.value.id,
        revisionId: selectedRevisionId.value,
      },
    })
    await navigateTo(localePath(`/teacher/developments/${development.id}`))
  } catch (error) {
    errorMessage.value = apiError(error)
  } finally {
    acting.value = false
  }
}

function closeDevelopment(): void {
  if (acting.value) {
    return
  }
  selectedPlanning.value = null
  planningDetails.value = null
  selectedRevisionId.value = null
}

function planningOpenLabelKey(planning: PlanningSummary): string {
  if (planning.status === 'DRAFT') {
    return 'deliveries.list.editInitialPlanning'
  }
  return 'deliveries.list.viewInitialPlanning'
}

function developmentTitle(development: PlanningDevelopmentSummary): string {
  if (development.name.trim()) {
    return development.name
  }
  return t('deliveries.development.nameFallback')
}

function developmentStateLabel(development: PlanningDevelopmentSummary): string {
  if (development.currentRevisionNumber === null) {
    return t('deliveries.planning.original')
  }
  return t('deliveries.list.currentRevision', { number: development.currentRevisionNumber })
}

function developmentCreatedLabel(value: string): string {
  const formatted = new Intl.DateTimeFormat(locale.value, { dateStyle: 'medium' }).format(new Date(value))
  return t('deliveries.list.createdAt', { date: formatted })
}

function developmentCreatedTitle(value: string): string {
  return new Intl.DateTimeFormat(locale.value, { dateStyle: 'medium', timeStyle: 'short' }).format(
    new Date(value),
  )
}

function developmentTimestamp(development: PlanningDevelopmentSummary): number {
  const raw = development.createdAt || development.updatedAt
  if (!raw) {
    return 0
  }
  const parsed = Date.parse(raw)
  if (Number.isNaN(parsed)) {
    return 0
  }
  return parsed
}

function visibleDevelopments(planning: PlanningSummary): PlanningDevelopmentSummary[] {
  if (developmentStatuses.value.length === 0) {
    return []
  }
  return planning.developments
    .filter((item) => developmentStatuses.value.includes(item.status))
    .slice()
    .sort((first, second) => developmentTimestamp(first) - developmentTimestamp(second))
}

function emptyDevelopmentsMessage(planning: PlanningSummary): string {
  if (planning.developments.length > 0) {
    return t('deliveries.list.noMatchingDevelopments')
  }
  return t('deliveries.list.noDevelopments')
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

function planningStatus(value: PublicationStatus): string {
  return t(`deliveries.list.${value.toLocaleLowerCase()}`)
}

function developmentStatus(value: PlanningDevelopmentSummary['status']): string {
  return t(`deliveries.list.developmentStatus.${value.toLocaleLowerCase()}`)
}

function planningName(planning: PlanningSummary): string {
  if (planning.name?.trim()) {
    return planning.name
  }
  return t('deliveries.list.nameFallback')
}

function programName(planning: PlanningSummary): string {
  if (planning.programName?.trim()) {
    return planning.programName
  }
  return t('deliveries.list.program')
}

function yearPeriod(planning: PlanningSummary): string {
  if (planning.year && planning.period) {
    return t('deliveries.list.yearPeriod', { year: planning.year, period: readableValue(planning.period) })
  }
  if (planning.year) {
    return String(planning.year)
  }
  if (planning.period) {
    return readableValue(planning.period)
  }
  return t('deliveries.list.notDefined')
}

function readableValue(value: string): string {
  const local = value.split(/[/#]/).pop() || value
  return local.replace(/([a-záéíóúñ])([A-ZÁÉÍÓÚÑ])/g, '$1 $2')
}

watch(search, () => {
  if (!filtersReady.value) {
    return
  }
  clearTimeout(debounce)
  debounce = setTimeout(() => {
    void load(0)
  }, 280)
})

watch(statuses, (next) => {
  if (!filtersReady.value) {
    return
  }
  saveStoredList(STATUS_FILTER_STORAGE_KEY, next)
  clearTimeout(debounce)
  void load(0)
})

watch(developmentStatuses, (next) => {
  if (!filtersReady.value) {
    return
  }
  saveStoredList(DEVELOPMENT_STATUS_FILTER_STORAGE_KEY, next)
})

onBeforeUnmount(() => clearTimeout(debounce))
onMounted(() => {
  statuses.value = readStoredList(STATUS_FILTER_STORAGE_KEY, DEFAULT_STATUSES, VALID_STATUSES)
  developmentStatuses.value = readStoredList(
    DEVELOPMENT_STATUS_FILTER_STORAGE_KEY,
    DEFAULT_DEVELOPMENT_STATUSES,
    VALID_DEVELOPMENT_STATUSES,
  )
  filtersReady.value = true
  void load(0)
})
</script>

<template>
  <section class="academic-page">
    <header class="academic-section-head">
      <div>
        <span class="eyebrow">{{ $t('deliveries.list.eyebrow') }}</span>
        <h1>{{ $t('deliveries.list.title') }}</h1>
        <p>{{ $t('deliveries.list.subtitle') }}</p>
      </div>
      <NuxtLink
        class="primary-btn"
        :to="localePath('/teacher/plannings/new')"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          add
        </span>
        {{ $t('deliveries.list.new') }}
      </NuxtLink>
    </header>

    <div class="academic-toolbar delivery-toolbar">
      <label class="academic-search">
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          search
        </span>
        <input
          v-model="search"
          class="input"
          :placeholder="$t('deliveries.list.search')"
          :aria-label="$t('deliveries.list.search')"
        />
      </label>
      <StatusMultiFilter
        v-model="statuses"
        :options="statusOptions"
        :label="$t('deliveries.list.planningFilterLabel')"
        :prefix="$t('deliveries.list.planningFilterPrefix')"
      />
      <StatusMultiFilter
        v-model="developmentStatuses"
        :options="developmentStatusOptions"
        :label="$t('deliveries.list.developmentFilterLabel')"
        :prefix="$t('deliveries.list.developmentFilterPrefix')"
      />
      <AppBadge variant="primary">
        {{ $t('deliveries.list.results', { count: plannings.totalItems }) }}
      </AppBadge>
    </div>

    <p
      v-if="errorMessage"
      class="panel-message is-error course-page-message"
    >
      {{ errorMessage }}
    </p>

    <div
      v-if="loading"
      class="courses-loading"
    >
      <span class="spinner brand" />
      {{ $t('deliveries.list.loading') }}
    </div>

    <div
      v-else-if="plannings.items.length"
      class="academic-course-grid delivery-grid"
    >
      <article
        v-for="planning in plannings.items"
        :key="planning.id"
        class="academic-course-card delivery-card"
        :data-publication-status="planning.status"
      >
        <div class="academic-course-cover entity-card-cover">
          <div class="academic-cover-badges">
            <AppBadge variant="surface">
              {{ planningStatus(planning.status) }}
            </AppBadge>
            <AcademicAccessBadge :role="planning.accessRole" />
          </div>
        </div>
        <div class="academic-course-body">
          <div>
            <NuxtLink
              v-if="planning.programAccessRole"
              class="course-area delivery-course-link"
              :to="localePath(`/teacher/programs/${planning.programId}`)"
            >
              {{ programName(planning) }}
            </NuxtLink>
            <span
              v-else
              class="course-area"
            >
              {{ programName(planning) }}
            </span>
            <h2>{{ planningName(planning) }}</h2>
            <p>{{ yearPeriod(planning) }}</p>
          </div>

          <section
            class="teaching-developments"
            :aria-label="$t('deliveries.list.availableDevelopments')"
          >
            <header>
              <strong>{{ $t('deliveries.list.availableDevelopments') }}</strong>
            </header>
            <div
              v-if="visibleDevelopments(planning).length"
              class="teaching-development-list"
            >
              <NuxtLink
                v-for="development in visibleDevelopments(planning)"
                :key="development.id"
                class="teaching-development"
                :to="localePath(`/teacher/developments/${development.id}`)"
              >
                <span>
                  <strong>{{ developmentTitle(development) }}</strong>
                  <small>{{ developmentStateLabel(development) }}</small>
                  <small
                    v-if="development.createdAt"
                    class="teaching-development-date"
                    :title="developmentCreatedTitle(development.createdAt)"
                  >
                    {{ developmentCreatedLabel(development.createdAt) }}
                  </small>
                </span>
                <AppBadge :class="development.status.toLocaleLowerCase()">
                  {{ developmentStatus(development.status) }}
                </AppBadge>
                <span
                  class="material-symbols-rounded"
                  aria-hidden="true"
                >
                  arrow_forward
                </span>
              </NuxtLink>
            </div>
            <p v-else>{{ emptyDevelopmentsMessage(planning) }}</p>
          </section>

          <div class="delivery-card-footer">
            <NuxtLink
              v-if="planning.accessRole"
              class="secondary-btn"
              :to="localePath(`/teacher/plannings/${planning.id}`)"
            >
              {{ $t(planningOpenLabelKey(planning)) }}
            </NuxtLink>
            <span
              v-else
              class="context-note"
            >
              {{ $t('collaboration.contextOnly') }}
            </span>
            <button
              v-if="planning.status === 'PUBLISHED' && Boolean(planning.accessRole)"
              class="primary-btn"
              type="button"
              @click="openDevelopment(planning)"
            >
              {{ $t('deliveries.planning.createDevelopment') }}
            </button>
          </div>
        </div>
      </article>
    </div>

    <div
      v-else
      class="academic-empty"
    >
      <span
        class="material-symbols-rounded"
        aria-hidden="true"
      >
        event_note
      </span>
      <h2>{{ $t(emptyMessagePrefix + 'Title') }}</h2>
      <p>{{ $t(emptyMessagePrefix + 'Text') }}</p>
      <NuxtLink
        class="primary-btn"
        :to="localePath('/teacher/plannings/new')"
      >
        {{ $t('deliveries.list.new') }}
      </NuxtLink>
    </div>

    <nav
      v-if="plannings.totalPages > 1"
      class="course-pagination"
    >
      <button
        class="secondary-btn"
        :disabled="plannings.page === 0"
        @click="load(plannings.page - 1)"
      >
        {{ $t('deliveries.list.previous') }}
      </button>
      <span>{{ plannings.page + 1 }} / {{ plannings.totalPages }}</span>
      <button
        class="secondary-btn"
        :disabled="plannings.page + 1 >= plannings.totalPages"
        @click="load(plannings.page + 1)"
      >
        {{ $t('deliveries.list.next') }}
      </button>
    </nav>

    <DevelopmentRevisionDialog
      v-if="selectedPlanning"
      v-model="selectedRevisionId"
      :open="true"
      :planning-name="planningName(selectedPlanning)"
      :revisions="planningDetails?.revisions || []"
      :loading="loadingRevisions"
      :pending="acting"
      @close="closeDevelopment"
      @confirm="createDevelopment"
    />
  </section>
</template>

<style scoped>
.delivery-toolbar {
  flex-wrap: wrap;
}

.delivery-card {
  overflow: hidden;
}

.delivery-course-link {
  display: inline-block;
  text-decoration: none;
}

.delivery-course-link:hover {
  color: var(--brand-primary);
  text-decoration: none;
}

.delivery-card-footer {
  display: flex;
  align-items: center;
  justify-content: flex-start;
  gap: 10px;
  flex-wrap: wrap;
}

.context-note {
  color: var(--muted);
  font-size: 0.82rem;
  font-weight: 750;
}

.teaching-developments {
  display: grid;
  gap: 9px;
  padding-top: 2px;
}

.teaching-developments > header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 0.82rem;
}

.teaching-developments > p {
  margin: 0;
  color: var(--muted);
  font-size: 0.84rem;
}

.teaching-development-list {
  display: grid;
  gap: 8px;
}

.teaching-development {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto auto;
  align-items: center;
  gap: 10px;
  padding: 10px 11px;
  border: 1px solid var(--line-soft);
  border-radius: 12px;
  background: var(--bg-secondary);
  color: inherit;
  text-decoration: none;
}

.teaching-development:hover {
  border-color: var(--brand-primary);
  text-decoration: none;
}

.teaching-development > span:first-child {
  display: grid;
  min-width: 0;
  gap: 2px;
}

.teaching-development strong {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 0.84rem;
}

.teaching-development small {
  color: var(--muted);
  font-size: 0.72rem;
}

.teaching-development .material-symbols-rounded {
  color: var(--muted);
  font-size: 1.05rem;
}

.teaching-development .teaching-development-date {
  font-size: 0.69rem;
  opacity: 0.88;
}
</style>

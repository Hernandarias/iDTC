<script setup lang="ts">
import type { ApiErrorBody } from '~/types/auth'
import type { CompiledFormNode } from '~/types/forms'
import type { Program, ProgramPage, PublicationStatus } from '~/types/program'

definePageMeta({ layout: 'teacher', middleware: ['auth', 'teacher'] })

const api = useApi()
const localePath = useLocalePath()
const { locale, t, te } = useI18n()
const STATUS_FILTER_STORAGE_KEY = 'idtc.filter.programs.statuses'
const DEFAULT_STATUSES: PublicationStatus[] = ['DRAFT', 'PUBLISHED']
const VALID_STATUSES: PublicationStatus[] = ['DRAFT', 'PUBLISHED', 'ARCHIVED']

const semanticForm = useSemanticForm('program-create')
const programs = ref<ProgramPage>({ items: [], page: 0, size: 6, totalItems: 0, totalPages: 0 })
const search = ref('')
const statuses = ref<PublicationStatus[]>([...DEFAULT_STATUSES])
const statusOptions = computed(() => [
  { value: 'DRAFT' as PublicationStatus, label: t('programs.teacher.list.draft') },
  { value: 'PUBLISHED' as PublicationStatus, label: t('programs.teacher.list.published') },
  { value: 'ARCHIVED' as PublicationStatus, label: t('programs.teacher.list.archived') },
])
const emptyMessagePrefix = computed(() => {
  if (search.value.trim() || statuses.value.length < VALID_STATUSES.length) {
    return 'programs.teacher.list.filteredEmpty'
  }
  return 'programs.teacher.list.empty'
})
const loading = ref(true)
const createOpen = ref(false)
const creating = ref(false)
const createError = ref('')
const errorMessage = ref('')
const filtersReady = ref(false)
let debounce: ReturnType<typeof setTimeout> | undefined

useHead({ title: computed(() => `${t('programs.teacher.list.title')} · iDTC`) })

function readStoredStatuses(): PublicationStatus[] {
  try {
    const raw = sessionStorage.getItem(STATUS_FILTER_STORAGE_KEY)
    if (raw === null) {
      return [...DEFAULT_STATUSES]
    }
    const parsed: unknown = JSON.parse(raw)
    if (!Array.isArray(parsed)) {
      return [...DEFAULT_STATUSES]
    }
    const unique: PublicationStatus[] = []
    for (const item of parsed) {
      if (
        typeof item === 'string' &&
        VALID_STATUSES.includes(item as PublicationStatus) &&
        !unique.includes(item as PublicationStatus)
      ) {
        unique.push(item as PublicationStatus)
      }
    }
    return unique
  } catch {
    return [...DEFAULT_STATUSES]
  }
}

function saveStoredStatuses(value: PublicationStatus[]): void {
  try {
    sessionStorage.setItem(STATUS_FILTER_STORAGE_KEY, JSON.stringify(value))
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
    programs.value = { items: [], page: 0, size: programs.value.size, totalItems: 0, totalPages: 0 }
    loading.value = false
    return
  }
  try {
    const query = new URLSearchParams({ page: String(page), size: String(programs.value.size) })
    if (search.value.trim()) {
      query.set('search', search.value.trim())
    }
    for (const value of statuses.value) {
      query.append('status', value)
    }
    const response = await api.request<ProgramPage>(`/teacher/programs?${query}`)
    if (sequence !== loadSequence) {
      return
    }
    programs.value = response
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

async function openCreate(): Promise<void> {
  createOpen.value = true
  createError.value = ''
  if (semanticForm.form.value) {
    return
  }
  try {
    await semanticForm.load()
  } catch (error) {
    createError.value = apiError(error)
  }
}

function closeCreate(): void {
  if (creating.value) {
    return
  }
  createOpen.value = false
}

async function createProgram(): Promise<void> {
  const nameNode = findNode(semanticForm.form.value?.nodes || [], 'program-name')
  if (!semanticForm.root.value || !nameNode?.propertyIri) {
    return
  }
  semanticForm.root.value.properties[nameNode.propertyIri] = [
    {
      kind: 'LITERAL',
      literal: t('programs.teacher.create.draftName'),
    },
  ]
  const submission = semanticForm.submission()
  if (!submission) {
    return
  }
  creating.value = true
  createError.value = ''
  try {
    const program = await api.request<Program>('/teacher/programs', { method: 'POST', body: submission })
    await navigateTo(localePath(`/teacher/programs/${program.id}`))
  } catch (error) {
    createError.value = apiError(error)
  } finally {
    creating.value = false
  }
}

function findNode(nodes: CompiledFormNode[], key: string): CompiledFormNode | null {
  for (const node of nodes) {
    if (node.key === key) {
      return node
    }
    const found = findNode(node.children, key)
    if (found) {
      return found
    }
  }
  return null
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

function statusLabel(value: PublicationStatus): string {
  return t(`programs.teacher.list.${value.toLocaleLowerCase()}`)
}

function programName(value: string | null): string {
  if (value?.trim()) {
    return value
  }
  return t('programs.teacher.list.nameFallback')
}

function knowledgeArea(value: string | null): string {
  if (value?.trim()) {
    return value
  }
  return t('programs.teacher.list.notDefined')
}

function credits(value: number | null): string {
  if (value === null) {
    return t('programs.teacher.list.notDefined')
  }
  return t('programs.teacher.list.credits', { count: value })
}

function formatDate(value: string): string {
  return new Intl.DateTimeFormat(locale.value, { dateStyle: 'medium' }).format(new Date(value))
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
  saveStoredStatuses(next)
  clearTimeout(debounce)
  void load(0)
})

onBeforeUnmount(() => clearTimeout(debounce))
onMounted(() => {
  statuses.value = readStoredStatuses()
  filtersReady.value = true
  void load(0)
})
</script>

<template>
  <section class="academic-page">
    <header class="academic-section-head">
      <div>
        <span class="eyebrow">{{ $t('programs.teacher.list.eyebrow') }}</span>
        <h1>{{ $t('programs.teacher.list.title') }}</h1>
        <p>{{ $t('programs.teacher.list.subtitle') }}</p>
      </div>
      <button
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
        {{ $t('programs.teacher.list.newProgram') }}
      </button>
    </header>

    <div class="academic-toolbar">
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
          :placeholder="$t('programs.teacher.list.search')"
          :aria-label="$t('programs.teacher.list.search')"
        />
      </label>
      <StatusMultiFilter
        v-model="statuses"
        :options="statusOptions"
        :label="$t('programs.teacher.list.filter')"
      />
      <AppBadge variant="primary">
        {{ $t('programs.teacher.list.results', { count: programs.totalItems }) }}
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
      {{ $t('programs.teacher.list.loading') }}
    </div>

    <div
      v-else-if="programs.items.length"
      class="academic-course-grid"
    >
      <article
        v-for="program in programs.items"
        :key="program.id"
        class="academic-course-card"
        :data-publication-status="program.status"
      >
        <div class="academic-course-cover entity-card-cover">
          <div class="academic-cover-badges">
            <AppBadge variant="surface">
              {{ statusLabel(program.status) }}
            </AppBadge>
            <AcademicAccessBadge :role="program.accessRole" />
          </div>
        </div>
        <div class="academic-course-body">
          <div>
            <span class="course-area">{{ knowledgeArea(program.knowledgeArea) }}</span>
            <h2>{{ programName(program.name) }}</h2>
          </div>
          <dl class="course-card-facts">
            <div>
              <dt>{{ $t('programs.teacher.list.creditsLabel') }}</dt>
              <dd>{{ credits(program.credits) }}</dd>
            </div>
            <div>
              <dt>{{ $t('programs.teacher.list.updatedAt') }}</dt>
              <dd>{{ formatDate(program.updatedAt) }}</dd>
            </div>
          </dl>
          <div class="academic-card-actions">
            <NuxtLink
              class="primary-btn"
              :to="localePath(`/teacher/programs/${program.id}`)"
            >
              {{ $t('programs.teacher.list.open') }}
            </NuxtLink>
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
        library_books
      </span>
      <h2>{{ $t(emptyMessagePrefix + 'Title') }}</h2>
      <p>{{ $t(emptyMessagePrefix + 'Text') }}</p>
      <button
        class="primary-btn"
        type="button"
        @click="openCreate"
      >
        {{ $t('programs.teacher.list.newProgram') }}
      </button>
    </div>

    <nav
      v-if="programs.totalPages > 1"
      class="course-pagination"
    >
      <button
        class="secondary-btn"
        :disabled="programs.page === 0"
        @click="load(programs.page - 1)"
      >
        {{ $t('programs.teacher.list.previous') }}
      </button>
      <span>{{ programs.page + 1 }} / {{ programs.totalPages }}</span>
      <button
        class="secondary-btn"
        :disabled="programs.page + 1 >= programs.totalPages"
        @click="load(programs.page + 1)"
      >
        {{ $t('programs.teacher.list.next') }}
      </button>
    </nav>

    <AppDialog
      :open="createOpen"
      variant="confirmation"
      size="small"
      icon="draft"
      :title="$t('programs.teacher.create.warningTitle')"
      :description="$t('programs.teacher.create.warningText')"
      :close-disabled="creating"
      @close="closeCreate"
    >
      <p
        v-if="createError"
        class="form-error"
        role="alert"
      >
        {{ createError }}
      </p>
      <template #footer>
        <button
          class="secondary-btn"
          type="button"
          :disabled="creating"
          @click="closeCreate"
        >
          {{ $t('common.cancel') }}
        </button>
        <button
          class="primary-btn"
          type="button"
          :disabled="creating || semanticForm.loading.value || !semanticForm.form.value"
          @click="createProgram"
        >
          <span
            v-if="creating || semanticForm.loading.value"
            class="spinner"
          />
          {{ $t('programs.teacher.create.confirm') }}
        </button>
      </template>
    </AppDialog>
  </section>
</template>

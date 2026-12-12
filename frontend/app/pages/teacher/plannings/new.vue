<script setup lang="ts">
import type { ApiErrorBody } from '~/types/auth'
import type { CompiledForm } from '~/types/forms'
import type { Planning, PlanningTemplate } from '~/types/planning'
import type { Program, ProgramPage, ProgramSummary } from '~/types/program'
import { clonePlain } from '~/utils/clone'
import { applyFormDefaults, projectSemanticResource } from '~/utils/semantic-form'

definePageMeta({ layout: 'teacher', middleware: ['auth', 'teacher'] })

const api = useApi()
const route = useRoute()
const localePath = useLocalePath()
const { locale, t, te } = useI18n()
const programs = ref<ProgramPage>({ items: [], page: 0, size: 6, totalItems: 0, totalPages: 0 })
const search = ref('')
const selectedProgram = ref<ProgramSummary | null>(null)
const loading = ref(true)
const creating = ref(false)
const errorMessage = ref('')
const createError = ref('')
let debounce: ReturnType<typeof setTimeout> | undefined
const warningDescription = computed(() => {
  if (!selectedProgram.value) {
    return ''
  }
  return t('deliveries.planning.warningText', { program: programName(selectedProgram.value.name) })
})

useHead({ title: computed(() => `${t('deliveries.planning.newTitle')} · iDTC`) })

async function loadPrograms(page = 0): Promise<void> {
  loading.value = true
  errorMessage.value = ''
  try {
    const query = new URLSearchParams({
      status: 'PUBLISHED',

      page: String(page),
      size: String(programs.value.size),
    })
    if (search.value.trim()) {
      query.set('search', search.value.trim())
    }
    programs.value = await api.request<ProgramPage>(`/teacher/programs?${query}`)
  } catch (error) {
    errorMessage.value = apiError(error)
  } finally {
    loading.value = false
  }
}

async function loadInitialPrograms(): Promise<void> {
  await loadPrograms()
  const requested = route.query.programId
  if (typeof requested !== 'string' || !requested) {
    return
  }
  try {
    const program = await api.request<Program>(`/teacher/programs/${encodeURIComponent(requested)}`)
    if (program.status !== 'PUBLISHED') {
      return
    }
    if (!program.accessRole) {
      return
    }
    selectedProgram.value = {
      id: program.id,
      name: program.name,
      status: program.status,
      accessRole: program.accessRole,
      credits: null,
      knowledgeArea: null,
      updatedAt: program.updatedAt,
    }
  } catch (error) {
    errorMessage.value = apiError(error)
  }
}

function openPlanningForm(program: ProgramSummary): void {
  selectedProgram.value = program
  createError.value = ''
}

function closePlanningForm(): void {
  if (creating.value) {
    return
  }
  selectedProgram.value = null
  createError.value = ''
}

async function createPlanning(): Promise<void> {
  if (!selectedProgram.value) {
    return
  }
  creating.value = true
  createError.value = ''
  try {
    const template = await api.request<PlanningTemplate>(
      `/teacher/plannings/template?programId=${encodeURIComponent(selectedProgram.value.id)}`,
    )
    const compiled = await api.request<CompiledForm>(
      `/teacher/runtime-forms/planning/versions/${template.formVersionId}`,
    )
    const root = applyFormDefaults(clonePlain(template.root), compiled.nodes)
    const planning = await api.request<Planning>('/teacher/plannings', {
      method: 'POST',
      body: {
        programId: selectedProgram.value.id,
        formVersionId: compiled.formVersionId,
        root: projectSemanticResource(root, compiled.nodes),
      },
    })
    await navigateTo(localePath(`/teacher/plannings/${planning.id}`))
  } catch (error) {
    createError.value = apiError(error)
  } finally {
    creating.value = false
  }
}

function programName(name: string | null): string {
  if (name?.trim()) {
    return name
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

watch(search, () => {
  clearTimeout(debounce)
  debounce = setTimeout(() => {
    void loadPrograms(0)
  }, 280)
})

onBeforeUnmount(() => clearTimeout(debounce))
onMounted(loadInitialPrograms)
</script>

<template>
  <section class="academic-page">
    <header class="academic-section-head course-create-header">
      <div>
        <span class="eyebrow">{{ $t('deliveries.planning.eyebrow') }}</span>
        <h1>{{ $t('deliveries.planning.newTitle') }}</h1>
        <p>{{ $t('deliveries.planning.newText') }}</p>
      </div>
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
    </header>

    <div class="academic-toolbar planning-course-toolbar">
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
          :placeholder="$t('deliveries.planning.searchProgram')"
          :aria-label="$t('deliveries.planning.searchProgram')"
        />
      </label>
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
      class="courses-loading panel"
    >
      <span class="spinner brand" />
      {{ $t('common.loading') }}
    </div>

    <div
      v-else-if="programs.items.length"
      class="planning-course-list"
    >
      <article
        v-for="program in programs.items"
        :key="program.id"
        class="academic-panel planning-course-option"
      >
        <div>
          <span class="course-area">{{ knowledgeArea(program.knowledgeArea) }}</span>
          <h2>{{ programName(program.name) }}</h2>
          <p>
            {{ credits(program.credits) }} · {{ $t('programs.teacher.list.updatedAt') }}
            {{ formatDate(program.updatedAt) }}
          </p>
        </div>
        <button
          class="primary-btn"
          type="button"
          @click="openPlanningForm(program)"
        >
          {{ $t('deliveries.planning.selectProgramAction') }}
        </button>
      </article>
    </div>

    <div
      v-else
      class="academic-empty compact-empty"
    >
      <span
        class="material-symbols-rounded"
        aria-hidden="true"
      >
        menu_book
      </span>
      <h2>{{ $t('deliveries.planning.noProgramsTitle') }}</h2>
      <p>{{ $t('deliveries.planning.noProgramsText') }}</p>
    </div>

    <nav
      v-if="programs.totalPages > 1"
      class="course-pagination"
    >
      <button
        class="secondary-btn"
        :disabled="programs.page === 0"
        @click="loadPrograms(programs.page - 1)"
      >
        {{ $t('deliveries.list.previous') }}
      </button>
      <span>{{ programs.page + 1 }} / {{ programs.totalPages }}</span>
      <button
        class="secondary-btn"
        :disabled="programs.page + 1 >= programs.totalPages"
        @click="loadPrograms(programs.page + 1)"
      >
        {{ $t('deliveries.list.next') }}
      </button>
    </nav>

    <AppDialog
      :open="Boolean(selectedProgram)"
      variant="confirmation"
      size="small"
      icon="draft"
      :title="$t('deliveries.planning.warningTitle')"
      :description="warningDescription"
      :close-disabled="creating"
      @close="closePlanningForm"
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
          @click="closePlanningForm"
        >
          {{ $t('common.cancel') }}
        </button>
        <button
          class="primary-btn"
          type="button"
          :disabled="creating"
          @click="createPlanning"
        >
          <span
            v-if="creating"
            class="spinner"
          />
          {{ $t('deliveries.planning.createDraft') }}
        </button>
      </template>
    </AppDialog>
  </section>
</template>

<style scoped>
.planning-course-toolbar {
  grid-template-columns: minmax(240px, 1fr) auto;
}

.planning-course-list {
  display: grid;
  gap: 14px;
}

.planning-course-option {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 24px;
  padding: 22px 24px;
}

.planning-course-option h2 {
  margin: 5px 0 4px;
  font-size: 1.1rem;
}

.planning-course-option p {
  margin: 0;
  color: var(--muted);
}

@media (width <= 680px) {
  .planning-course-toolbar {
    grid-template-columns: 1fr;
  }

  .planning-course-option {
    align-items: stretch;
    flex-direction: column;
  }

  .planning-course-option > button {
    justify-content: center;
  }
}
</style>

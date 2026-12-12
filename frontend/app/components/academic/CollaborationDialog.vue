<script setup lang="ts">
import type {
  AcademicCollaborationRole,
  AcademicResourcePath,
  Collaborator,
  CollaboratorCandidate,
  CollaboratorCandidatePage,
} from '~/types/collaboration'

interface SelectedCandidate extends CollaboratorCandidate {
  role: AcademicCollaborationRole
}

const props = defineProps<{
  open: boolean
  resourceType: AcademicResourcePath
  resourceId: string
}>()

const emit = defineEmits<{ 'update:open': [value: boolean] }>()
const api = useApi()
const { t } = useI18n()
const collaborators = ref<Collaborator[]>([])
const candidates = ref<CollaboratorCandidate[]>([])
const selected = ref<SelectedCandidate[]>([])
const search = ref('')
const page = ref(0)
const totalPages = ref(0)
const loading = ref(false)
const saving = ref(false)
const errorMessage = ref('')
let debounce: ReturnType<typeof setTimeout> | undefined
let searchSequence = 0

const CANDIDATE_PAGE_SIZE = 3

const basePath = computed(() => `/teacher/${props.resourceType}/${props.resourceId}`)

async function loadCollaborators(): Promise<void> {
  collaborators.value = await api.request<Collaborator[]>(`${basePath.value}/collaborators`)
}

async function loadCandidates(requestedPage = 0): Promise<void> {
  const sequence = ++searchSequence
  loading.value = true
  try {
    const query = new URLSearchParams({
      search: search.value,
      page: String(requestedPage),
      size: String(CANDIDATE_PAGE_SIZE),
    })
    const result = await api.request<CollaboratorCandidatePage>(
      `${basePath.value}/collaborator-candidates?${query.toString()}`,
    )
    if (sequence !== searchSequence) {
      return
    }
    if (requestedPage > 0 && requestedPage >= result.totalPages) {
      void loadCandidates(Math.max(0, result.totalPages - 1))
      return
    }
    candidates.value = result.items.filter(
      (candidate) => !selected.value.some((item) => item.userId === candidate.userId),
    )
    page.value = result.page
    totalPages.value = result.totalPages
  } catch {
    if (sequence === searchSequence) {
      errorMessage.value = t('collaboration.loadError')
    }
  } finally {
    if (sequence === searchSequence) {
      loading.value = false
    }
  }
}

function scheduleSearch(): void {
  clearTimeout(debounce)
  debounce = setTimeout(() => {
    void loadCandidates(0)
  }, 250)
}

function selectCandidate(candidate: CollaboratorCandidate): void {
  if (selected.value.some((item) => item.userId === candidate.userId)) {
    return
  }
  selected.value.push({ ...candidate, role: 'READER' })
  candidates.value = candidates.value.filter((item) => item.userId !== candidate.userId)
}

function removeSelected(userId: number): void {
  selected.value = selected.value.filter((item) => item.userId !== userId)
  void loadCandidates(page.value)
}

async function share(): Promise<void> {
  if (!selected.value.length) {
    return
  }
  saving.value = true
  errorMessage.value = ''
  try {
    await api.request<Collaborator[]>(`${basePath.value}/collaborators`, {
      method: 'POST',
      body: { items: selected.value.map((item) => ({ userId: item.userId, role: item.role })) },
    })
    selected.value = []
    await Promise.all([loadCollaborators(), loadCandidates(0)])
  } catch {
    errorMessage.value = t('collaboration.saveError')
  } finally {
    saving.value = false
  }
}

async function updateRole(collaborator: Collaborator, role: AcademicCollaborationRole): Promise<void> {
  saving.value = true
  errorMessage.value = ''
  try {
    const updated = await api.request<Collaborator>(
      `${basePath.value}/collaborators/${collaborator.userId}`,
      { method: 'PUT', body: { role } },
    )
    const index = collaborators.value.findIndex((item) => item.userId === updated.userId)
    if (index >= 0) {
      collaborators.value[index] = updated
    }
  } catch {
    errorMessage.value = t('collaboration.saveError')
  } finally {
    saving.value = false
  }
}

async function removeCollaborator(collaborator: Collaborator): Promise<void> {
  saving.value = true
  errorMessage.value = ''
  try {
    await api.request(`${basePath.value}/collaborators/${collaborator.userId}`, { method: 'DELETE' })
    collaborators.value = collaborators.value.filter((item) => item.userId !== collaborator.userId)
    await loadCandidates(page.value)
  } catch {
    errorMessage.value = t('collaboration.saveError')
  } finally {
    saving.value = false
  }
}

function close(): void {
  emit('update:open', false)
}

watch(search, scheduleSearch)
watch(
  () => props.open,
  async (open) => {
    if (!open) {
      return
    }
    errorMessage.value = ''
    search.value = ''
    selected.value = []
    await Promise.all([loadCollaborators(), loadCandidates(0)])
  },
)

onBeforeUnmount(() => {
  clearTimeout(debounce)
  searchSequence += 1
})
</script>

<template>
  <AppDialog
    :open="open"
    size="medium"
    :eyebrow="$t('collaboration.eyebrow')"
    :title="$t('collaboration.title')"
    :description="$t('collaboration.help')"
    :close-disabled="saving"
    @close="close"
  >
    <label class="field">
      <span>{{ $t('collaboration.searchLabel') }}</span>
      <input
        v-model="search"
        class="input"
        type="search"
        :placeholder="$t('collaboration.searchPlaceholder')"
      />
    </label>

    <div
      v-if="selected.length"
      class="selected-list"
    >
      <article
        v-for="candidate in selected"
        :key="candidate.userId"
        class="selected-chip"
      >
        <span>
          <strong>{{ candidate.firstName }} {{ candidate.lastName }}</strong>
          <small>{{ candidate.email }}</small>
        </span>
        <select
          v-model="candidate.role"
          class="input role-select"
          :aria-label="$t('collaboration.role')"
        >
          <option value="READER">{{ $t('collaboration.reader') }}</option>
          <option value="EDITOR">{{ $t('collaboration.editor') }}</option>
        </select>
        <button
          class="icon-btn"
          type="button"
          :aria-label="$t('common.remove')"
          @click="removeSelected(candidate.userId)"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            close
          </span>
        </button>
      </article>
      <button
        class="primary-btn share-button"
        type="button"
        :disabled="saving"
        @click="share"
      >
        {{ $t('collaboration.shareSelected') }}
      </button>
    </div>

    <div class="candidate-list">
      <span
        v-if="loading"
        class="spinner brand"
      />
      <button
        v-for="candidate in candidates"
        :key="candidate.userId"
        class="candidate-row"
        type="button"
        @click="selectCandidate(candidate)"
      >
        <span>
          <strong>{{ candidate.firstName }} {{ candidate.lastName }}</strong>
          <small>{{ candidate.email }}</small>
        </span>
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          add
        </span>
      </button>
      <p
        v-if="!loading && !candidates.length"
        class="muted-copy"
      >
        {{ $t('collaboration.noCandidates') }}
      </p>
    </div>

    <nav
      v-if="totalPages > 1"
      class="candidate-pages"
    >
      <button
        class="secondary-btn compact"
        type="button"
        :disabled="page === 0"
        @click="loadCandidates(page - 1)"
      >
        {{ $t('common.previous') }}
      </button>
      <span>{{ page + 1 }} / {{ totalPages }}</span>
      <button
        class="secondary-btn compact"
        type="button"
        :disabled="page + 1 >= totalPages"
        @click="loadCandidates(page + 1)"
      >
        {{ $t('common.next') }}
      </button>
    </nav>

    <section class="current-list">
      <h3>{{ $t('collaboration.current') }}</h3>
      <article
        v-for="collaborator in collaborators"
        :key="collaborator.userId"
        class="collaborator-row"
      >
        <span>
          <strong>{{ collaborator.firstName }} {{ collaborator.lastName }}</strong>
          <small>{{ collaborator.email }}</small>
        </span>
        <select
          class="input role-select"
          :value="collaborator.role"
          :disabled="saving"
          :aria-label="$t('collaboration.role')"
          @change="
            updateRole(collaborator, ($event.target as HTMLSelectElement).value as AcademicCollaborationRole)
          "
        >
          <option value="READER">{{ $t('collaboration.reader') }}</option>
          <option value="EDITOR">{{ $t('collaboration.editor') }}</option>
        </select>
        <button
          class="icon-btn danger-text"
          type="button"
          :disabled="saving"
          :aria-label="$t('common.remove')"
          @click="removeCollaborator(collaborator)"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            person_remove
          </span>
        </button>
      </article>
      <p
        v-if="!collaborators.length"
        class="muted-copy"
      >
        {{ $t('collaboration.none') }}
      </p>
    </section>

    <p
      v-if="errorMessage"
      class="panel-message is-error"
    >
      {{ errorMessage }}
    </p>
  </AppDialog>
</template>

<style scoped>
.muted-copy {
  margin: 0;
  color: var(--muted);
}

.selected-list,
.candidate-list,
.current-list {
  display: grid;
  gap: 9px;
}

.selected-chip,
.collaborator-row {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto auto;
  align-items: center;
  gap: 10px;
  padding: 10px 12px;
  border: 1px solid var(--line-soft);
  border-radius: 13px;
  background: var(--bg-secondary);
}

.selected-chip > span,
.collaborator-row > span,
.candidate-row > span:first-child {
  display: grid;
  gap: 2px;
  text-align: left;
}

small {
  color: var(--muted);
}

.role-select {
  width: 132px;
  min-height: 40px;
}

.candidate-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 11px 13px;
  border: 1px solid var(--line-soft);
  border-radius: 12px;
  background: var(--panel);
  color: inherit;
  cursor: pointer;
}

.candidate-row:hover {
  border-color: var(--brand-primary);
}

.share-button {
  justify-self: end;
}

.candidate-pages {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 12px;
}

.current-list {
  padding-top: 16px;
  border-top: 1px solid var(--line-soft);
}

@media (width <= 620px) {
  .selected-chip,
  .collaborator-row {
    grid-template-columns: minmax(0, 1fr) auto;
  }

  .selected-chip > span,
  .collaborator-row > span {
    grid-column: 1 / -1;
  }
}
</style>

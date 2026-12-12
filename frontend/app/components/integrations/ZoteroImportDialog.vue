<script setup lang="ts">
import type { SemanticResourceSubmission } from '~/types/semantic'
import type {
  ZoteroCollection,
  ZoteroImportRequest,
  ZoteroItem,
  ZoteroItemPage,
  ZoteroLibrary,
  ZoteroPreparedItem,
  ZoteroSelection,
  ZoteroStatus,
} from '~/types/zotero'
import { apiErrorCode } from '~/utils/api-error'
import { firstSemanticLiteral } from '~/utils/semantic-form'

interface SelectedRow extends ZoteroSelection {
  item: ZoteroItem
  includeDuplicate: boolean
  verifiedDuplicate: boolean
}
interface ReferenceIdentity {
  title: string
  link: string
  comment?: string
}

const props = defineProps<{ request: ZoteroImportRequest | null }>()
const emit = defineEmits<{ finish: [resources: SemanticResourceSubmission[] | null] }>()
const api = useApi()
const oauth = useZoteroConnection()
const { locale } = useI18n()
const rt = useFormRuntimeTranslation(computed(() => props.request?.context.language || locale.value))
const busy = ref(false)
const error = ref('')
const notice = ref('')
const status = ref<ZoteroStatus | null>(null)
const libraries = ref<ZoteroLibrary[]>([])
const libraryValue = ref('')
const collections = ref<ZoteroCollection[]>([])
const collectionKey = ref('')
const query = ref('')
const page = ref<ZoteroItemPage>({ items: [], total: 0, start: 0, limit: 18 })
const selected = ref<SelectedRow[]>([])
const selectedOnly = ref(false)
const batchType = ref('')
let generation = 0

const connected = computed(() => Boolean(status.value?.connected))
const dialogSize = computed(() => {
  if (connected.value) {
    return 'large'
  }
  return 'small'
})
const dialogVariant = computed(() => {
  if (connected.value) {
    return 'standard'
  }
  return 'confirmation'
})
const dialogTitle = computed(() => {
  if (connected.value) {
    return rt('zotero.import')
  }
  return rt('zotero.connectTitle')
})
const dialogDescription = computed(() => {
  if (connected.value) {
    return rt('zotero.description')
  }
  return rt('zotero.connectDescription')
})
const library = computed(() => libraries.value.find((item) => libraryKey(item) === libraryValue.value))
const bibliographyTypes = computed(() => props.request?.target.options.bibliographyType || [])
const selectedByKey = computed(() => new Map(selected.value.map((row) => [row.itemKey, row])))
const duplicateKeys = computed(() => {
  const keys = new Set<string>()
  const candidates = (props.request?.context.resources() || []).map(resourceIdentity)
  for (const row of selected.value) {
    if (row.verifiedDuplicate || candidates.some((candidate) => possibleDuplicate(row.item, candidate))) {
      keys.add(row.itemKey)
    }
    if (!keys.has(row.itemKey) || row.includeDuplicate) {
      candidates.push(row.item)
    }
  }
  for (const item of page.value.items) {
    if (
      !selectedByKey.value.has(item.key) &&
      candidates.some((candidate) => possibleDuplicate(item, candidate))
    ) {
      keys.add(item.key)
    }
  }
  return keys
})
const included = computed(() =>
  selected.value.filter((row) => !duplicateKeys.value.has(row.itemKey) || row.includeDuplicate),
)
const importCount = computed(() => included.value.length)
const excludedCount = computed(() => selected.value.length - importCount.value)
const canImport = computed(
  () =>
    importCount.value > 0 &&
    included.value.every((row) => row.title.trim() && bibliographyTypes.value.includes(row.bibliographyType)),
)
const cards = computed(() => {
  let items = page.value.items
  if (selectedOnly.value) {
    items = selected.value.map((row) => row.item)
  }
  return items.map((item) => ({
    item,
    selection: selectedByKey.value.get(item.key),
    duplicate: duplicateKeys.value.has(item.key),
  }))
})
const pageCount = computed(() => Math.max(1, Math.ceil(page.value.total / page.value.limit)))
const pageNumber = computed(() => Math.floor(page.value.start / page.value.limit) + 1)

function libraryKey(item: ZoteroLibrary): string {
  return `${item.type}:${item.id}`
}

function field(resource: SemanticResourceSubmission, role: string): string {
  const iri = props.request?.target.fields[role]
  if (!iri) {
    return ''
  }
  return String(firstSemanticLiteral(resource, iri) || '')
}

function resourceIdentity(resource: SemanticResourceSubmission): ReferenceIdentity {
  return {
    title: field(resource, 'title'),
    link: field(resource, 'link'),
    comment: field(resource, 'comment'),
  }
}

function normalized(value: string): string {
  return value.trim().replace(/\s+/g, ' ').toLocaleLowerCase()
}

function possibleDuplicate(reference: ReferenceIdentity, candidate: ReferenceIdentity): boolean {
  const link = normalized(reference.link)
    .replace(/^http:/, 'https:')
    .replace(/\/$/, '')
  const candidateLink = normalized(candidate.link)
    .replace(/^http:/, 'https:')
    .replace(/\/$/, '')
  if (link && link === candidateLink) {
    return true
  }
  const title = normalized(reference.title)
  if (!title || title !== normalized(candidate.title)) {
    return false
  }
  if (reference.comment && candidate.comment) {
    return normalized(reference.comment) === normalized(candidate.comment)
  }
  return true
}

function errorText(caught: unknown): string {
  let code = apiErrorCode(caught)
  if (!code && caught instanceof Error && caught.message.startsWith('ZOTERO_')) {
    code = caught.message
  }
  if (code) {
    const message = rt(`zotero.errors.${code}`)
    if (message !== `zotero.errors.${code}`) {
      return message
    }
  }
  return rt('zotero.errors.generic')
}

async function run(task: (current: () => boolean) => Promise<void>): Promise<void> {
  const version = generation
  const current = () => version === generation && Boolean(props.request)
  busy.value = true
  error.value = ''
  try {
    await task(current)
  } catch (caught) {
    if (current()) {
      error.value = errorText(caught)
    }
  } finally {
    if (current()) {
      busy.value = false
    }
  }
}

watch(
  () => props.request,
  (request) => {
    generation++
    oauth.cancel()
    busy.value = false
    error.value = ''
    notice.value = ''
    status.value = null
    selected.value = []
    selectedOnly.value = false
    libraries.value = []
    collections.value = []
    libraryValue.value = ''
    collectionKey.value = ''
    query.value = ''
    page.value = { items: [], total: 0, start: 0, limit: 18 }
    batchType.value = request?.target.options.bibliographyType?.[0] || ''
    if (request?.target.options.bibliographyType?.includes('Recomendada')) {
      batchType.value = 'Recomendada'
    }
    if (!request) {
      return
    }
    void run(async (current) => {
      const connection = await api.request<ZoteroStatus>('/teacher/integrations/zotero/status')
      if (!current()) {
        return
      }
      status.value = connection
      if (connection.connected) {
        await loadLibraries(current)
      }
    })
  },
  { immediate: true },
)

async function loadLibraries(current: () => boolean): Promise<void> {
  const result = await api.request<ZoteroLibrary[]>('/teacher/integrations/zotero/libraries')
  if (!current()) {
    return
  }
  libraries.value = result
  const first = result[0]
  if (!first) {
    return
  }
  libraryValue.value = libraryKey(first)
  await loadLibrary(current)
}

async function connect(): Promise<void> {
  await run(async (current) => {
    const connection = await oauth.connect()
    if (!current()) {
      return
    }
    status.value = connection
    await loadLibraries(current)
  })
}

async function disconnect(): Promise<void> {
  await run(async (current) => {
    const response = await api.request<{ revoked: boolean }>('/teacher/integrations/zotero/connection', {
      method: 'DELETE',
    })
    if (!current()) {
      return
    }
    status.value = { available: true, connected: false, username: null }
    selected.value = []
    if (!response.revoked) {
      notice.value = rt('zotero.revokeWarning')
    }
  })
}

async function loadLibrary(current: () => boolean): Promise<void> {
  const chosen = library.value
  if (!chosen) {
    return
  }
  selected.value = []
  selectedOnly.value = false
  collectionKey.value = ''
  collections.value = []
  const result = await api.request<ZoteroCollection[]>('/teacher/integrations/zotero/collections', {
    query: { libraryType: chosen.type, libraryId: chosen.id },
  })
  if (!current()) {
    return
  }
  collections.value = result
  await loadPage(0, current)
}

async function loadPage(start: number, current: () => boolean): Promise<void> {
  const chosen = library.value
  if (!chosen) {
    return
  }
  const result = await api.request<ZoteroItemPage>('/teacher/integrations/zotero/items', {
    query: {
      libraryType: chosen.type,
      libraryId: chosen.id,
      collectionKey: collectionKey.value,
      q: query.value,
      start,
    },
  })
  if (current()) {
    page.value = result
  }
}

function changeLibrary(): void {
  void run((current) => loadLibrary(current))
}

function search(start = 0): void {
  selectedOnly.value = false
  void run((current) => loadPage(start, current))
}

function toggleItem(item: ZoteroItem): void {
  const existing = selectedByKey.value.get(item.key)
  if (existing) {
    selected.value = selected.value.filter((row) => row !== existing)
    return
  }
  if (selected.value.length >= 50) {
    return
  }
  selected.value.push({
    itemKey: item.key,
    title: item.title,
    item,
    bibliographyType: batchType.value,
    includeDuplicate: false,
    verifiedDuplicate: false,
  })
}

function applyBatch(): void {
  for (const row of selected.value) {
    row.bibliographyType = batchType.value
  }
}

async function importReferences(): Promise<void> {
  const request = props.request
  const chosen = library.value
  if (!request || !chosen || !canImport.value) {
    return
  }
  if (!request.context.isCurrent()) {
    error.value = rt('forms.runtime.importTargetChanged')
    return
  }
  await run(async (current) => {
    const result = await api.request<ZoteroPreparedItem[]>('/teacher/integrations/zotero/prepare', {
      method: 'POST',
      headers: { 'Accept-Language': request.context.language },
      body: {
        formKey: request.context.form.formKey,
        formVersionId: request.context.form.formVersionId,
        nodeKey: request.target.nodeKey,
        libraryType: chosen.type,
        libraryId: chosen.id,
        selections: included.value.map(({ itemKey, title, bibliographyType }) => ({
          itemKey,
          title,
          bibliographyType,
        })),
      },
    })
    if (!current()) {
      return
    }
    if (!request.context.isCurrent()) {
      error.value = rt('forms.runtime.importTargetChanged')
      return
    }
    const candidates = request.context.resources().map(resourceIdentity)
    const resources: SemanticResourceSubmission[] = []
    let newDuplicates = 0
    for (const item of result) {
      const row = selectedByKey.value.get(item.itemKey)
      const identity = resourceIdentity(item.resource)
      if (
        row &&
        !row.includeDuplicate &&
        candidates.some((candidate) => possibleDuplicate(identity, candidate))
      ) {
        row.verifiedDuplicate = true
        newDuplicates++
        continue
      }
      candidates.push(identity)
      resources.push(item.resource)
    }
    if (newDuplicates) {
      selectedOnly.value = true
      notice.value = rt('zotero.newDuplicates', { count: newDuplicates })
      return
    }
    emit('finish', resources)
  })
}

function cancel(): void {
  oauth.cancel()
  emit('finish', null)
}
</script>

<template>
  <AppDialog
    :open="Boolean(request)"
    :title="dialogTitle"
    :description="dialogDescription"
    :size="dialogSize"
    :variant="dialogVariant"
    icon="local_library"
    @close="cancel"
  >
    <p
      v-if="error"
      class="form-error"
      role="alert"
    >
      {{ error }}
    </p>
    <p
      v-if="notice"
      class="zotero-notice"
      role="status"
    >
      {{ notice }}
    </p>
    <p
      v-if="busy"
      class="zotero-loading"
      role="status"
    >
      <span class="spinner" />
      {{ rt('zotero.loading') }}
    </p>
    <template v-if="status && !connected">
      <p
        v-if="status.available"
        class="zotero-connect-help"
      >
        {{ rt('zotero.sessionHelp') }}
      </p>
      <p
        v-else
        class="zotero-connect-help"
      >
        {{ rt('zotero.disabled') }}
      </p>
    </template>
    <div
      v-if="connected"
      class="zotero-import"
    >
      <div class="zotero-account">
        <span
          class="zotero-account-icon material-symbols-rounded"
          aria-hidden="true"
        >
          local_library
        </span>
        <div class="zotero-account-copy">
          <small>{{ rt('zotero.connectedAccount') }}</small>
          <strong>{{ status?.username }}</strong>
        </div>
        <AppBadge class="active">
          <span
            class="status-dot"
            aria-hidden="true"
          />
          {{ rt('zotero.connectionActive') }}
        </AppBadge>
        <button
          class="secondary-btn"
          type="button"
          :disabled="busy"
          @click="disconnect"
        >
          {{ rt('zotero.disconnect') }}
        </button>
      </div>
      <div class="zotero-controls">
        <label class="field">
          {{ rt('zotero.library') }}
          <select
            v-model="libraryValue"
            class="select"
            :disabled="busy"
            @change="changeLibrary"
          >
            <option
              v-for="item in libraries"
              :key="libraryKey(item)"
              :value="libraryKey(item)"
            >
              {{ item.name }}
            </option>
          </select>
        </label>
        <label class="field">
          {{ rt('zotero.collection') }}
          <select
            v-model="collectionKey"
            class="select"
            :disabled="busy"
            @change="search()"
          >
            <option value="">{{ rt('zotero.allCollections') }}</option>
            <option
              v-for="item in collections"
              :key="item.key"
              :value="item.key"
            >
              {{ item.name }}
            </option>
          </select>
        </label>
        <label class="field">
          {{ rt('zotero.search') }}
          <span class="zotero-search">
            <input
              v-model="query"
              class="input"
              :disabled="busy"
              :placeholder="rt('zotero.searchPlaceholder')"
              maxlength="500"
              @keydown.enter.prevent="search()"
            />
            <button
              class="secondary-btn"
              type="button"
              :disabled="busy"
              :aria-label="rt('zotero.search')"
              @click="search()"
            >
              <span
                class="material-symbols-rounded"
                aria-hidden="true"
              >
                search
              </span>
            </button>
          </span>
        </label>
      </div>
      <div class="zotero-toolbar">
        <button
          class="secondary-btn"
          type="button"
          :aria-pressed="selectedOnly"
          :disabled="busy"
          @click="selectedOnly = !selectedOnly"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            checklist
          </span>
          {{ rt('zotero.selectedOnly', { count: selected.length }) }}
        </button>
        <label class="zotero-default-type">
          {{ rt('zotero.defaultType') }}
          <select
            v-model="batchType"
            class="select"
            :disabled="busy"
          >
            <option
              v-for="type in bibliographyTypes"
              :key="type"
              :value="type"
            >
              {{ type }}
            </option>
          </select>
        </label>
        <button
          v-if="selected.length"
          class="secondary-btn"
          type="button"
          :disabled="busy"
          @click="applyBatch"
        >
          {{ rt('zotero.applyBatch') }}
        </button>
      </div>
      <p class="zotero-selection-help">{{ rt('zotero.selectionHelp') }}</p>
      <div
        v-if="cards.length"
        class="zotero-grid"
      >
        <article
          v-for="card in cards"
          :key="card.item.key"
          class="zotero-card"
          :class="{ 'is-selected': card.selection }"
        >
          <label class="zotero-card-heading">
            <input
              type="checkbox"
              :checked="Boolean(card.selection)"
              :disabled="busy || (selected.length >= 50 && !card.selection)"
              @change="toggleItem(card.item)"
            />
            <span
              class="zotero-book-icon material-symbols-rounded"
              aria-hidden="true"
            >
              menu_book
            </span>
            <span class="zotero-card-copy">
              <strong>{{ card.item.title || rt('zotero.missingTitle') }}</strong>
              <small v-if="card.item.creators">{{ card.item.creators }}</small>
              <small v-if="card.item.date">{{ card.item.date }}</small>
            </span>
          </label>
          <AppBadge
            v-if="card.duplicate"
            class="zotero-duplicate"
          >
            <span
              class="material-symbols-rounded"
              aria-hidden="true"
            >
              content_copy
            </span>
            {{ rt('zotero.duplicate') }}
          </AppBadge>
          <div
            v-if="card.selection"
            class="zotero-card-fields"
          >
            <label
              class="field"
              :class="{ 'is-invalid': !card.selection.title.trim() }"
            >
              {{ rt('zotero.title') }}
              <input
                v-model="card.selection.title"
                class="input"
                :disabled="busy"
                required
                maxlength="10000"
                :aria-invalid="!card.selection.title.trim()"
              />
            </label>
            <label class="field">
              {{ rt('zotero.type') }}
              <select
                v-model="card.selection.bibliographyType"
                class="select"
                :disabled="busy"
              >
                <option
                  v-for="type in bibliographyTypes"
                  :key="type"
                  :value="type"
                >
                  {{ type }}
                </option>
              </select>
            </label>
            <div
              v-if="card.duplicate"
              class="zotero-duplicate-choice"
            >
              <small>{{ rt('zotero.duplicateHelp') }}</small>
              <label>
                <input
                  v-model="card.selection.includeDuplicate"
                  type="checkbox"
                  :disabled="busy"
                />
                {{ rt('zotero.includeDuplicate') }}
              </label>
            </div>
          </div>
        </article>
      </div>
      <div
        v-else-if="!busy"
        class="zotero-empty"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          library_books
        </span>
        <p v-if="!libraries.length">{{ rt('zotero.noLibraries') }}</p>
        <p v-else-if="selectedOnly">{{ rt('zotero.noSelection') }}</p>
        <p v-else>{{ rt('zotero.noItems') }}</p>
      </div>
      <p
        v-if="selected.length"
        class="zotero-selection-help"
      >
        {{ rt('zotero.associationsLater') }}
      </p>
    </div>
    <template #footer>
      <div
        v-if="connected"
        class="zotero-footer-summary"
      >
        <strong>{{ rt('zotero.selected', { count: selected.length }) }}</strong>
        <small v-if="excludedCount">{{ rt('zotero.duplicatesSkipped', { count: excludedCount }) }}</small>
      </div>
      <nav
        v-if="connected && !selectedOnly && pageCount > 1"
        class="zotero-pagination"
        :aria-label="rt('zotero.pagination')"
      >
        <button
          class="icon-btn"
          type="button"
          :disabled="busy || page.start === 0"
          :aria-label="rt('zotero.previous')"
          @click="search(Math.max(0, page.start - page.limit))"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            chevron_left
          </span>
        </button>
        <span>{{ pageNumber }} / {{ pageCount }}</span>
        <button
          class="icon-btn"
          type="button"
          :disabled="busy || page.start + page.limit >= page.total"
          :aria-label="rt('zotero.next')"
          @click="search(page.start + page.limit)"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            chevron_right
          </span>
        </button>
      </nav>
      <button
        class="secondary-btn"
        type="button"
        @click="cancel"
      >
        {{ rt('zotero.cancel') }}
      </button>
      <button
        v-if="status?.available && !connected"
        class="primary-btn"
        type="button"
        :disabled="busy"
        @click="connect"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          open_in_new
        </span>
        {{ rt('zotero.connect') }}
      </button>
      <button
        v-if="connected"
        class="primary-btn"
        type="button"
        :disabled="busy || !canImport"
        @click="importReferences"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          add
        </span>
        {{ rt('zotero.confirm', { count: importCount }) }}
      </button>
    </template>
  </AppDialog>
</template>

<style scoped>
.zotero-import {
  display: grid;
  min-width: 0;
  gap: 14px;
}

.zotero-connect-help {
  margin: 0;
  color: var(--muted);
  font-size: 0.82rem;
  line-height: 1.5;
}

.zotero-loading {
  display: flex;
  justify-content: center;
  align-items: center;
  gap: 8px;
  margin: 0;
  color: var(--muted);
  font-size: 0.82rem;
}

.zotero-notice {
  margin: 0;
  padding: 10px 12px;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: var(--bg-secondary);
  color: var(--muted);
  font-size: 0.82rem;
  line-height: 1.5;
}

.zotero-account {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px;
  border: 1px solid var(--line);
  border-radius: 16px;
  background: color-mix(in srgb, var(--brand-primary) 5%, var(--panel));
}

.zotero-account-icon {
  display: grid;
  place-items: center;
  flex: 0 0 42px;
  height: 42px;
  border-radius: 12px;
  background: color-mix(in srgb, var(--brand-primary) 12%, var(--panel));
  color: var(--brand-primary);
  font-size: 25px;
}

.zotero-account-copy {
  display: grid;
  gap: 2px;
  flex: 1;
  min-width: 0;
  overflow-wrap: anywhere;
}

.zotero-account-copy small {
  color: var(--muted);
  font-size: 0.73rem;
}

.zotero-account-copy strong {
  font-size: 1rem;
}

.zotero-controls {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
  align-items: end;
}

.zotero-search {
  display: flex;
  gap: 6px;
}

.zotero-search .input {
  flex: 1;
  min-width: 0;
}

.zotero-search button {
  padding: 0 10px;
  flex: 0 0 auto;
}

.zotero-toolbar {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: center;
}

.zotero-toolbar button {
  min-height: 38px;
  padding: 8px 12px;
  font-size: 0.76rem;
}

.zotero-toolbar button[aria-pressed='true'] {
  border-color: var(--brand-primary);
  color: var(--brand-primary);
  background: color-mix(in srgb, var(--brand-primary) 8%, var(--panel));
}

.zotero-default-type {
  display: flex;
  gap: 8px;
  align-items: center;
  margin-left: auto;
  color: var(--muted);
  font-size: 0.76rem;
  white-space: nowrap;
}

.zotero-import .zotero-default-type .select {
  min-height: 38px;
  width: 150px;
  max-width: 180px;
  padding: 7px 10px;
}

.zotero-selection-help {
  margin: 0;
  color: var(--muted);
  font-size: 0.78rem;
  line-height: 1.5;
}

.zotero-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
  align-items: start;
}

.zotero-card {
  display: grid;
  min-width: 0;
  gap: 10px;
  padding: 14px;
  border: 1px solid var(--line);
  border-radius: 16px;
  background: var(--panel);
  transition:
    border-color 0.15s,
    background 0.15s;
}

.zotero-card.is-selected {
  border-color: color-mix(in srgb, var(--brand-primary) 65%, var(--line));
  background: color-mix(in srgb, var(--brand-primary) 3%, var(--panel));
}

.zotero-card-heading {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  cursor: pointer;
}

.zotero-card input[type='checkbox'] {
  flex: 0 0 17px;
  width: 17px;
  height: 17px;
  margin: 3px 0 0;
  accent-color: var(--brand-primary);
}

.zotero-book-icon {
  flex: 0 0 30px;
  color: var(--brand-primary);
  font-size: 27px;
}

.zotero-card-copy {
  display: grid;
  min-width: 0;
  gap: 3px;
  overflow-wrap: anywhere;
}

.zotero-card-copy strong {
  font-size: 0.88rem;
  line-height: 1.4;
}

.zotero-card-copy small {
  color: var(--muted);
  font-size: 0.74rem;
  line-height: 1.4;
}

.zotero-card-fields {
  display: grid;
  gap: 10px;
  padding-top: 12px;
  border-top: 1px solid var(--line);
}

.zotero-card-fields .field {
  font-size: 0.78rem;
  gap: 6px;
}

.zotero-card-fields .input,
.zotero-card-fields .select {
  min-height: 40px;
  padding: 9px 11px;
  font-size: 0.82rem;
}

.zotero-import .input,
.zotero-import .select {
  min-width: 0;
  width: 100%;
}

.zotero-duplicate {
  justify-self: start;
  max-width: 100%;
}

.zotero-duplicate .material-symbols-rounded {
  font-size: 16px;
}

.zotero-duplicate-choice {
  display: grid;
  gap: 8px;
}

.zotero-duplicate-choice small {
  color: var(--muted);
  font-size: 0.74rem;
  line-height: 1.5;
}

.zotero-duplicate-choice label {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  font-size: 0.78rem;
  font-weight: 800;
}

.zotero-empty {
  display: grid;
  justify-items: center;
  gap: 8px;
  padding: 30px 12px;
  color: var(--muted);
  text-align: center;
}

.zotero-empty .material-symbols-rounded {
  font-size: 32px;
}

.zotero-empty p {
  margin: 0;
  font-size: 0.84rem;
}

.zotero-footer-summary {
  display: grid;
  gap: 3px;
  flex: 1;
  min-width: 140px;
  color: var(--muted);
  font-size: 0.76rem;
}

.zotero-footer-summary small {
  font-size: 0.7rem;
}

.zotero-pagination {
  display: flex;
  align-items: center;
  gap: 4px;
  color: var(--muted);
  font-size: 0.76rem;
}

@media (width <= 640px) {
  .zotero-controls,
  .zotero-grid {
    grid-template-columns: minmax(0, 1fr);
  }

  .zotero-account {
    flex-wrap: wrap;
    gap: 10px;
  }

  .zotero-account-copy {
    flex: 1 1 calc(100% - 64px);
  }

  .zotero-account > .app-badge {
    margin-left: 52px;
    margin-right: auto;
  }

  .zotero-account button {
    min-height: 36px;
    padding: 7px 10px;
    font-size: 0.76rem;
  }

  .zotero-default-type {
    margin-left: 0;
  }

  .zotero-footer-summary {
    flex: 1 1 100%;
  }

  .zotero-pagination {
    justify-content: center;
  }
}
</style>

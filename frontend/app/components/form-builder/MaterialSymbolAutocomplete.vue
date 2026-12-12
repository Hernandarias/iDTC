<script setup lang="ts">
import { shallowRef } from 'vue'

const props = defineProps<{
  modelValue: string
}>()

const emit = defineEmits<{
  'update:modelValue': [value: string]
}>()

const MATERIAL_SYMBOLS_CODEPOINTS_URL =
  'https://raw.githubusercontent.com/google/material-design-icons/master/variablefont/MaterialSymbolsOutlined%5BFILL%2CGRAD%2Copsz%2Cwght%5D.codepoints'
const CACHE_KEY = 'idtc:material-symbols-outlined:v1'
const MAX_CATALOG_BYTES = 750_000
const MAX_SUGGESTIONS = 8
const FETCH_TIMEOUT_MS = 7_000

const catalog = shallowRef<string[] | null>(null)
let catalogRequest: Promise<string[]> | null = null

const inputValue = ref(props.modelValue)
const loading = ref(false)
const unavailable = ref(false)
const selectedIndex = ref(-1)
const focused = ref(false)
const menuOpen = ref(false)
const ariaAutocomplete = computed(() => {
  if (shouldSuggest.value) {
    return 'list'
  }
  return 'none'
})

const normalizedQuery = computed(() => inputValue.value.trim().toLocaleLowerCase())
const shouldSuggest = computed(() => focused.value && menuOpen.value && normalizedQuery.value.length >= 3)
const suggestions = computed(() => {
  if (!shouldSuggest.value || !catalog.value) {
    return []
  }
  const query = normalizedQuery.value
  const startsWith = catalog.value.filter((name) => name.startsWith(query))
  if (startsWith.length >= MAX_SUGGESTIONS) {
    return startsWith.slice(0, MAX_SUGGESTIONS)
  }
  return [
    ...startsWith,
    ...catalog.value.filter((name) => !name.startsWith(query) && name.includes(query)),
  ].slice(0, MAX_SUGGESTIONS)
})

watch(
  () => props.modelValue,
  (value) => {
    if (value !== inputValue.value) {
      inputValue.value = value
    }
  },
)

watch(normalizedQuery, (query) => {
  selectedIndex.value = -1
  if (query.length < 3 || catalog.value || catalogRequest || unavailable.value) {
    return
  }
  void loadCatalog()
})

function updateValue(event: Event): void {
  const value = (event.target as HTMLInputElement).value
  inputValue.value = value
  menuOpen.value = true
  emit('update:modelValue', value)
}

function focusInput(): void {
  focused.value = true
  menuOpen.value = true
}

function blurInput(): void {
  window.setTimeout(() => {
    focused.value = false
    menuOpen.value = false
    selectedIndex.value = -1
  }, 0)
}

function selectSuggestion(value: string): void {
  inputValue.value = value
  emit('update:modelValue', value)
  selectedIndex.value = -1
  menuOpen.value = false
}

function handleKeydown(event: KeyboardEvent): void {
  if (!suggestions.value.length) {
    return
  }
  if (event.key === 'ArrowDown') {
    event.preventDefault()
    selectedIndex.value = Math.min(selectedIndex.value + 1, suggestions.value.length - 1)
  } else if (event.key === 'ArrowUp') {
    event.preventDefault()
    selectedIndex.value = Math.max(selectedIndex.value - 1, 0)
  } else if (event.key === 'Enter' && selectedIndex.value >= 0) {
    event.preventDefault()
    const selected = suggestions.value[selectedIndex.value]
    if (selected) {
      selectSuggestion(selected)
    }
  } else if (event.key === 'Escape') {
    selectedIndex.value = -1
    menuOpen.value = false
  }
}

async function loadCatalog(): Promise<void> {
  loading.value = true
  try {
    catalog.value = await materialSymbolCatalog()
  } catch {
    unavailable.value = true
  } finally {
    loading.value = false
  }
}

function materialSymbolCatalog(): Promise<string[]> {
  if (catalog.value) {
    return Promise.resolve(catalog.value)
  }
  if (catalogRequest) {
    return catalogRequest
  }

  const cached = readCachedCatalog()
  if (cached.length) {
    catalog.value = cached
    return Promise.resolve(cached)
  }

  catalogRequest = fetchCatalog()
    .then(async (response) => {
      if (!response.ok) {
        throw new Error('Material Symbols catalog unavailable')
      }
      const contentLength = Number(response.headers.get('content-length') || 0)
      if (contentLength > MAX_CATALOG_BYTES) {
        throw new Error('Material Symbols catalog too large')
      }
      const source = await response.text()
      if (source.length > MAX_CATALOG_BYTES) {
        throw new Error('Material Symbols catalog too large')
      }
      const parsed = parseCatalog(source)
      if (!parsed.length) {
        throw new Error('Material Symbols catalog invalid')
      }
      catalog.value = parsed
      writeCachedCatalog(parsed)
      return parsed
    })
    .finally(() => {
      catalogRequest = null
    })
  return catalogRequest
}

async function fetchCatalog(): Promise<Response> {
  const controller = new AbortController()
  const timeout = setTimeout(() => controller.abort(), FETCH_TIMEOUT_MS)
  try {
    return await fetch(MATERIAL_SYMBOLS_CODEPOINTS_URL, {
      cache: 'force-cache',
      signal: controller.signal,
    })
  } finally {
    clearTimeout(timeout)
  }
}

function parseCatalog(source: string): string[] {
  return [
    ...new Set(
      source
        .split(/\r?\n/)
        .map((line) => line.trim().split(/\s+/)[0] || '')
        .filter((name) => /^[a-z0-9_]+$/i.test(name)),
    ),
  ].sort((left, right) => left.localeCompare(right))
}

function readCachedCatalog(): string[] {
  if (typeof sessionStorage === 'undefined') {
    return []
  }
  try {
    const parsed = JSON.parse(sessionStorage.getItem(CACHE_KEY) || '[]') as unknown
    if (Array.isArray(parsed)) {
      return parsed.filter(
        (value): value is string => typeof value === 'string' && /^[a-z0-9_]+$/i.test(value),
      )
    }
    return []
  } catch {
    return []
  }
}

function writeCachedCatalog(values: string[]): void {
  if (typeof sessionStorage === 'undefined') {
    return
  }
  try {
    sessionStorage.setItem(CACHE_KEY, JSON.stringify(values))
  } catch {
    //el control sigue disponible si el navegador no permite usar este almacenamiento
  }
}
</script>

<template>
  <div class="material-symbol-autocomplete">
    <input
      class="input"
      :value="inputValue"
      maxlength="100"
      autocomplete="off"
      :aria-autocomplete="ariaAutocomplete"
      :aria-expanded="shouldSuggest && (loading || unavailable || suggestions.length > 0)"
      @focus="focusInput"
      @blur="blurInput"
      @input="updateValue"
      @keydown="handleKeydown"
    />
    <div
      v-if="shouldSuggest && (loading || unavailable || suggestions.length)"
      class="material-symbol-suggestions"
      role="status"
    >
      <p
        v-if="loading"
        class="material-symbol-suggestion-state"
      >
        <span class="spinner brand" />
        {{ $t('forms.builder.inspector.iconSuggestionsLoading') }}
      </p>
      <p
        v-else-if="unavailable"
        class="material-symbol-suggestion-state"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          cloud_off
        </span>
        {{ $t('forms.builder.inspector.iconSuggestionsUnavailable') }}
      </p>
      <ul
        v-else
        role="listbox"
        :aria-label="$t('forms.builder.inspector.iconSuggestions')"
      >
        <li
          v-for="(suggestion, index) in suggestions"
          :key="suggestion"
          role="option"
          :aria-selected="index === selectedIndex"
        >
          <button
            type="button"
            :class="{ selected: index === selectedIndex }"
            @mousedown.prevent="selectSuggestion(suggestion)"
          >
            <span
              class="material-symbols-rounded"
              aria-hidden="true"
            >
              {{ suggestion }}
            </span>
            {{ suggestion }}
          </button>
        </li>
      </ul>
    </div>
  </div>
</template>

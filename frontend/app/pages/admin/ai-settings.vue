<script setup lang="ts">
import type {
  AiChatModel,
  AiChatProvider,
  AiChatRoute,
  AiKeyInfo,
  AiPromptMode,
  AiPromptVersion,
} from '~/types/ai'
import { apiErrorCode } from '~/utils/api-error'

type SettingsSection = 'models' | 'keys' | 'behavior' | 'prompts'

definePageMeta({ layout: 'admin', middleware: ['auth', 'admin'] })
const api = useApi()
const { t, te, locale } = useI18n()
useHead({ title: computed(() => `${t('ai.settings.title')} · ${t('common.appName')}`) })

const activeSection = ref<SettingsSection>('models')
const sections: { id: SettingsSection; icon: string }[] = [
  { id: 'models', icon: 'hub' },
  { id: 'keys', icon: 'key' },
  { id: 'behavior', icon: 'tune' },
  { id: 'prompts', icon: 'edit_note' },
]

const config = ref<Record<string, string>>({})
const providers = ref<AiChatProvider[]>([])
const chatModels = ref<AiChatModel[]>([])
const selectedModelId = ref('')
const routeDraft = ref<{ providerId: string; providerModel: string }[]>([])
const selectedModel = computed(() => chatModels.value.find((item) => item.id === selectedModelId.value))
const activeChatModel = computed(() => chatModels.value.find((item) => item.active) || null)
const providerDialog = ref(false)
const editedProviderId = ref<string | null>(null)
const providerName = ref('')
const connectionType = ref<AiChatProvider['connectionType']>('OPENAI_COMPATIBLE')
const providerBaseUrl = ref('')
const newModelName = ref('')
const deleteProviderTarget = ref<AiChatProvider | null>(null)
const deleteModelTarget = ref<AiChatModel | null>(null)
const providerDialogTitle = computed(() => {
  if (editedProviderId.value) {
    return t('ai.settings.editProvider')
  }
  return t('ai.settings.addProvider')
})
const keys = ref<AiKeyInfo[]>([])
const enabledKeysCount = computed(() => keys.value.filter((item) => item.enabled).length)
const usageRevision = ref(0)
const prompts = ref<AiPromptVersion[]>([])
const embedding = ref<{
  profile: string
  provider: string
  model: string
  dimensions: number
  enabled: boolean
  activeSources: number
  pendingSources: number
  outdatedSources: number
} | null>(null)
const selectedEmbeddingProfile = ref('ONNX_E5')
const canChangeEmbedding = computed(() =>
  Boolean(
    embedding.value?.enabled &&
    !saving.value &&
    embedding.value.pendingSources === 0 &&
    selectedEmbeddingProfile.value !== embedding.value.profile,
  ),
)
const confirmEmbedding = ref(false)
const confirmReindex = ref(false)
const activeMode = ref<AiPromptMode>('COMMON')
const promptPage = ref(0)
const promptPageSize = 2
const expandedPrompts = ref<Record<string, boolean>>({})
const maxAttachmentFiles = ref(3)
const maxAttachmentTotalMib = ref(3)
const threshold = ref(20)
const summaryEnabled = ref(true)
const errorMessage = ref('')
const successMessage = ref('')
const loading = ref(false)
const saving = ref(false)
const keyDialog = ref(false)
const keyLabel = ref('')
const keyValue = ref('')
const keyProvider = ref('')
const keyTestModel = ref('')
const keyTesting = ref(false)
const keyDialogError = ref('')
const keyDialogSuccess = ref('')
const deleteKey = ref<AiKeyInfo | null>(null)
const draftDialog = ref(false)
const draftLanguage = ref('es-UY')
const draftContent = ref('')
const publishPrompt = ref<AiPromptVersion | null>(null)
const modes: AiPromptMode[] = ['COMMON', 'APPLICATION', 'GENERAL', 'PROGRAM', 'PLANNING', 'DEVELOPMENT']

const modePrompts = computed(() => {
  return prompts.value
    .filter((item) => item.mode === activeMode.value)
    .sort((first, second) => {
      if (second.versionNumber !== first.versionNumber) {
        return second.versionNumber - first.versionNumber
      }
      return Date.parse(second.createdAt || '') - Date.parse(first.createdAt || '')
    })
})

const pagedModePrompts = computed(() => {
  const start = promptPage.value * promptPageSize
  return modePrompts.value.slice(start, start + promptPageSize)
})

const promptRange = computed(() => {
  const total = modePrompts.value.length
  if (!total) {
    return { from: 0, to: 0, total: 0 }
  }
  const from = promptPage.value * promptPageSize + 1
  const to = Math.min(total, from + promptPageSize - 1)
  return { from, to, total }
})

const selectedKeyProviderIsCompatible = computed(() => {
  return providers.value.find((item) => item.id === keyProvider.value)?.connectionType === 'OPENAI_COMPATIBLE'
})

watch(selectedModelId, loadRoutes)
watch(keyProvider, (value) => {
  keyTestModel.value = routeDraft.value.find((item) => item.providerId === value)?.providerModel || ''
})
watch(activeMode, () => {
  promptPage.value = 0
  expandedPrompts.value = {}
})
watch(modePrompts, (list) => {
  const maxPage = Math.max(0, Math.ceil(list.length / promptPageSize) - 1)
  if (promptPage.value > maxPage) {
    promptPage.value = maxPage
  }
})

onMounted(load)

function translatedError(error: unknown): string {
  const code = apiErrorCode(error)
  if (code && te(`errors.${code}`)) {
    return t(`errors.${code}`)
  }
  return t('ai.settings.error')
}
function showSuccess(key: string): void {
  successMessage.value = t(`ai.settings.messages.${key}`)
  errorMessage.value = ''
}
function clearMessages(): void {
  errorMessage.value = ''
  successMessage.value = ''
}
function keyActionLabel(item: AiKeyInfo): string {
  if (item.enabled) {
    return t('ai.settings.disable')
  }
  return t('ai.settings.enable')
}
function keyStatusLabel(item: AiKeyInfo): string {
  if (item.enabled) {
    return t('ai.settings.keyStatus.enabled')
  }
  return t('ai.settings.keyStatus.disabled')
}
function modeCount(mode: AiPromptMode): number {
  return prompts.value.filter((item) => item.mode === mode).length
}
function formatShortDate(value: string | null): string {
  if (!value) {
    return ''
  }
  const parsed = new Date(value)
  if (Number.isNaN(parsed.getTime())) {
    return ''
  }
  return new Intl.DateTimeFormat(locale.value, { dateStyle: 'medium', timeStyle: 'short' }).format(parsed)
}
function isLongPrompt(content: string): boolean {
  return content.length > 360 || content.split('\n').length > 6
}
function isPromptExpanded(id: string): boolean {
  return Boolean(expandedPrompts.value[id])
}
function togglePromptExpanded(id: string): void {
  expandedPrompts.value = {
    ...expandedPrompts.value,
    [id]: !expandedPrompts.value[id],
  }
}
function promptToggleLabel(id: string): string {
  if (isPromptExpanded(id)) {
    return t('ai.settings.promptCollapse')
  }
  return t('ai.settings.promptExpand')
}
function promptDateLabel(item: AiPromptVersion): string {
  if (item.publishedAt) {
    return t('ai.settings.publishedAt', { date: formatShortDate(item.publishedAt) })
  }
  const created = formatShortDate(item.createdAt)
  if (created) {
    return t('ai.settings.createdAt', { date: created })
  }
  return ''
}
function promptStatusTone(status: AiPromptVersion['status']): string {
  if (status === 'PUBLISHED') {
    return 'is-published'
  }
  if (status === 'DRAFT') {
    return 'is-draft'
  }
  return 'is-archived'
}
function sectionBadge(section: SettingsSection): string {
  if (section === 'models') {
    return String(chatModels.value.length)
  }
  if (section === 'keys') {
    return `${enabledKeysCount.value}/${keys.value.length}`
  }
  if (section === 'prompts') {
    return String(prompts.value.length)
  }
  return ''
}
function openKeyDialog(): void {
  keyDialogError.value = ''
  keyDialogSuccess.value = ''
  keyDialog.value = true
}
function closeKeyDialog(): void {
  keyDialog.value = false
  keyValue.value = ''
  keyLabel.value = ''
  keyDialogError.value = ''
  keyDialogSuccess.value = ''
}
async function load(): Promise<void> {
  loading.value = true
  try {
    const [values, allowed, availableModels, storedKeys, versions, currentEmbedding] = await Promise.all([
      api.request<Record<string, string>>('/admin/ai/config'),
      api.request<AiChatProvider[]>('/admin/ai/chat/providers'),
      api.request<AiChatModel[]>('/admin/ai/chat/models'),
      api.request<AiKeyInfo[]>('/admin/ai/keys'),
      api.request<AiPromptVersion[]>('/admin/ai/prompts'),
      api.request<NonNullable<typeof embedding.value>>('/admin/ai/embedding'),
    ])
    config.value = values
    providers.value = allowed
    chatModels.value = availableModels
    selectedModelId.value = availableModels.find((item) => item.active)?.id || availableModels[0]?.id || ''
    keyProvider.value = allowed[0]?.id || ''
    keys.value = storedKeys
    prompts.value = versions
    embedding.value = currentEmbedding
    selectedEmbeddingProfile.value = 'ONNX_E5'
    if (currentEmbedding.profile === 'GEMINI_2') {
      selectedEmbeddingProfile.value = 'GEMINI_2'
    }
    await loadRoutes()
    threshold.value = Number(values['summary.threshold'] || 20)
    summaryEnabled.value = values['summary.enabled'] !== 'false'
    maxAttachmentFiles.value = Number(values['attachment.max-files'] || 3)
    maxAttachmentTotalMib.value = Number(values['attachment.max-total-mib'] || 3)
  } catch (error) {
    errorMessage.value = translatedError(error)
  } finally {
    loading.value = false
  }
}
function providerLabel(id: string): string {
  return providers.value.find((item) => item.id === id)?.name || t('ai.settings.unknownProvider')
}
function modelOptionLabel(item: AiChatModel): string {
  if (item.active) {
    return `${item.name} · ${t('ai.settings.activeModel')}`
  }
  return item.name
}
async function loadRoutes(): Promise<void> {
  if (!selectedModelId.value) {
    routeDraft.value = []
    return
  }
  try {
    const routes = await api.request<AiChatRoute[]>(`/admin/ai/chat/models/${selectedModelId.value}/routes`)
    routeDraft.value = routes.map((item) => ({
      providerId: item.providerId,
      providerModel: item.providerModel,
    }))
  } catch (error) {
    errorMessage.value = translatedError(error)
  }
}
function openProviderDialog(item?: AiChatProvider): void {
  editedProviderId.value = item?.id || null
  providerName.value = item?.name || ''
  connectionType.value = item?.connectionType || 'OPENAI_COMPATIBLE'
  providerBaseUrl.value = item?.baseUrl || ''
  providerDialog.value = true
}
async function saveProvider(): Promise<void> {
  saving.value = true
  try {
    let path = '/admin/ai/chat/providers'
    let method: 'POST' | 'PATCH' = 'POST'
    if (editedProviderId.value) {
      path = `/admin/ai/chat/providers/${editedProviderId.value}`
      method = 'PATCH'
    }
    await api.request(path, {
      method,
      body: {
        name: providerName.value,
        connectionType: connectionType.value,
        baseUrl: providerBaseUrl.value,
      },
    })
    if (editedProviderId.value) {
      usageRevision.value++
    }
    providers.value = await api.request<AiChatProvider[]>('/admin/ai/chat/providers')
    providerDialog.value = false
    showSuccess('settingsSaved')
  } catch (error) {
    errorMessage.value = translatedError(error)
  } finally {
    saving.value = false
  }
}
async function removeProvider(): Promise<void> {
  if (!deleteProviderTarget.value) {
    return
  }
  try {
    await api.request(`/admin/ai/chat/providers/${deleteProviderTarget.value.id}`, { method: 'DELETE' })
    providers.value = await api.request<AiChatProvider[]>('/admin/ai/chat/providers')
    deleteProviderTarget.value = null
  } catch (error) {
    errorMessage.value = translatedError(error)
  }
}
async function addModel(): Promise<void> {
  if (!newModelName.value.trim()) {
    return
  }
  try {
    const created = await api.request<AiChatModel>('/admin/ai/chat/models', {
      method: 'POST',
      body: { name: newModelName.value.trim() },
    })
    chatModels.value = await api.request<AiChatModel[]>('/admin/ai/chat/models')
    selectedModelId.value = created.id
    newModelName.value = ''
    showSuccess('settingsSaved')
  } catch (error) {
    errorMessage.value = translatedError(error)
  }
}
async function activateModel(): Promise<void> {
  try {
    await api.request(`/admin/ai/chat/models/${selectedModelId.value}/activate`, { method: 'POST' })
    chatModels.value = await api.request<AiChatModel[]>('/admin/ai/chat/models')
    showSuccess('settingsSaved')
  } catch (error) {
    errorMessage.value = translatedError(error)
  }
}
async function removeModel(): Promise<void> {
  if (!deleteModelTarget.value) {
    return
  }
  try {
    await api.request(`/admin/ai/chat/models/${deleteModelTarget.value.id}`, { method: 'DELETE' })
    chatModels.value = await api.request<AiChatModel[]>('/admin/ai/chat/models')
    selectedModelId.value = chatModels.value.find((item) => item.active)?.id || chatModels.value[0]?.id || ''
    deleteModelTarget.value = null
  } catch (error) {
    errorMessage.value = translatedError(error)
  }
}
function addRoute(): void {
  const nextProvider = providers.value.find(
    (item) => !routeDraft.value.some((route) => route.providerId === item.id),
  )
  routeDraft.value.push({ providerId: nextProvider?.id || '', providerModel: '' })
}
function moveRoute(index: number, offset: number): void {
  const next = index + offset
  if (next < 0 || next >= routeDraft.value.length) {
    return
  }
  const entries = [...routeDraft.value]
  const current = entries[index]
  const neighbor = entries[next]
  if (!current || !neighbor) {
    return
  }
  entries[index] = neighbor
  entries[next] = current
  routeDraft.value = entries
}
async function saveRoutes(): Promise<void> {
  saving.value = true
  try {
    const routes = await api.request<AiChatRoute[]>(`/admin/ai/chat/models/${selectedModelId.value}/routes`, {
      method: 'PUT',
      body: routeDraft.value,
    })
    routeDraft.value = routes.map((item) => ({
      providerId: item.providerId,
      providerModel: item.providerModel,
    }))
    showSuccess('settingsSaved')
  } catch (error) {
    errorMessage.value = translatedError(error)
  } finally {
    saving.value = false
  }
}
async function reindex(): Promise<void> {
  saving.value = true
  try {
    const result = await api.request<{ queued: number; skipped: number }>('/admin/ai/embedding/reindex', {
      method: 'POST',
    })
    embedding.value = await api.request<NonNullable<typeof embedding.value>>('/admin/ai/embedding')
    confirmReindex.value = false
    errorMessage.value = ''
    successMessage.value = t('ai.settings.reindexQueued', { count: result.queued })
  } catch (error) {
    errorMessage.value = translatedError(error)
  } finally {
    saving.value = false
  }
}
async function selectEmbedding(): Promise<void> {
  saving.value = true
  try {
    const result = await api.request<{ queued: number }>('/admin/ai/embedding/select', {
      method: 'POST',
      body: { profile: selectedEmbeddingProfile.value },
    })
    embedding.value = await api.request<NonNullable<typeof embedding.value>>('/admin/ai/embedding')
    confirmEmbedding.value = false
    errorMessage.value = ''
    successMessage.value = t('ai.settings.embeddingChangeQueued', { count: result.queued })
  } catch (error) {
    errorMessage.value = translatedError(error)
  } finally {
    saving.value = false
  }
}
async function saveSettings(): Promise<void> {
  saving.value = true
  try {
    config.value = await api.request<Record<string, string>>('/admin/ai/config', {
      method: 'PATCH',
      body: {
        'summary.threshold': String(threshold.value),
        'summary.enabled': String(summaryEnabled.value),
        'attachment.max-files': String(maxAttachmentFiles.value),
        'attachment.max-total-mib': String(maxAttachmentTotalMib.value),
      },
    })
    showSuccess('settingsSaved')
  } catch (error) {
    errorMessage.value = translatedError(error)
  } finally {
    saving.value = false
  }
}
async function testModel(): Promise<void> {
  saving.value = true
  try {
    await api.request('/admin/ai/chat/test-model', { method: 'POST' })
    showSuccess('modelAvailable')
  } catch (error) {
    errorMessage.value = translatedError(error)
  } finally {
    saving.value = false
  }
}
async function testKey(): Promise<void> {
  keyTesting.value = true
  keyDialogError.value = ''
  keyDialogSuccess.value = ''
  try {
    await api.request('/admin/ai/keys/test', {
      method: 'POST',
      body: { providerId: keyProvider.value, apiKey: keyValue.value, model: keyTestModel.value },
    })
    keyDialogSuccess.value = t('ai.settings.messages.keyAvailable')
  } catch (error) {
    keyDialogError.value = translatedError(error)
  } finally {
    keyTesting.value = false
  }
}
async function addKey(): Promise<void> {
  keyDialogError.value = ''
  keyDialogSuccess.value = ''
  try {
    await api.request('/admin/ai/keys', {
      method: 'POST',
      body: { label: keyLabel.value, providerId: keyProvider.value, apiKey: keyValue.value },
    })
    closeKeyDialog()
    keys.value = await api.request<AiKeyInfo[]>('/admin/ai/keys')
    showSuccess('keyAdded')
  } catch (error) {
    keyDialogError.value = translatedError(error)
  }
}
async function toggleKey(item: AiKeyInfo): Promise<void> {
  try {
    await api.request(`/admin/ai/keys/${item.id}`, { method: 'PATCH', body: { enabled: !item.enabled } })
    keys.value = await api.request<AiKeyInfo[]>('/admin/ai/keys')
  } catch (error) {
    errorMessage.value = translatedError(error)
  }
}
async function removeKey(): Promise<void> {
  if (!deleteKey.value) {
    return
  }
  try {
    await api.request(`/admin/ai/keys/${deleteKey.value.id}`, { method: 'DELETE' })
    usageRevision.value++
    deleteKey.value = null
    keys.value = await api.request<AiKeyInfo[]>('/admin/ai/keys')
    showSuccess('keyDeleted')
  } catch (error) {
    errorMessage.value = translatedError(error)
  }
}
function beginDraft(): void {
  const latest = modePrompts.value.find((item) => item.status === 'PUBLISHED') || modePrompts.value[0]
  draftContent.value = latest?.content || ''
  draftLanguage.value = latest?.language || 'es-UY'
  draftDialog.value = true
}
async function createDraft(): Promise<void> {
  try {
    await api.request(`/admin/ai/prompts/${activeMode.value}/versions`, {
      method: 'POST',
      body: { content: draftContent.value, language: draftLanguage.value },
    })
    draftDialog.value = false
    prompts.value = await api.request<AiPromptVersion[]>('/admin/ai/prompts')
    promptPage.value = 0
    showSuccess('draftCreated')
  } catch (error) {
    errorMessage.value = translatedError(error)
  }
}
async function publish(): Promise<void> {
  if (!publishPrompt.value) {
    return
  }
  try {
    await api.request(
      `/admin/ai/prompts/${publishPrompt.value.mode}/versions/${publishPrompt.value.id}/publish`,
      { method: 'POST' },
    )
    publishPrompt.value = null
    prompts.value = await api.request<AiPromptVersion[]>('/admin/ai/prompts')
    promptPage.value = 0
    showSuccess('promptPublished')
  } catch (error) {
    errorMessage.value = translatedError(error)
  }
}
</script>

<template>
  <section class="ai-settings-page">
    <header class="admin-topbar">
      <div>
        <span class="eyebrow">{{ $t('ai.sources.eyebrow') }}</span>
        <h1>{{ $t('ai.settings.title') }}</h1>
        <p>{{ $t('ai.settings.description') }}</p>
      </div>
    </header>

    <div
      v-if="errorMessage"
      class="ai-banner is-error"
      role="alert"
    >
      <span
        class="material-symbols-rounded"
        aria-hidden="true"
      >
        error
      </span>
      <p>{{ errorMessage }}</p>
      <button
        class="icon-btn"
        type="button"
        :aria-label="$t('common.close')"
        @click="clearMessages"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          close
        </span>
      </button>
    </div>

    <div
      v-if="successMessage"
      class="ai-banner is-success"
      role="status"
    >
      <span
        class="material-symbols-rounded"
        aria-hidden="true"
      >
        check_circle
      </span>
      <p>{{ successMessage }}</p>
      <button
        class="icon-btn"
        type="button"
        :aria-label="$t('common.close')"
        @click="clearMessages"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          close
        </span>
      </button>
    </div>

    <div
      v-if="loading"
      class="ai-settings-loading"
    >
      <span
        class="spinner brand"
        aria-hidden="true"
      />
      <p>{{ $t('common.loading') }}</p>
    </div>

    <template v-else>
      <section
        class="ai-summary-strip"
        :aria-label="$t('ai.settings.title')"
      >
        <button
          class="ai-summary-tile"
          type="button"
          @click="activeSection = 'models'"
        >
          <span
            class="ai-summary-icon material-symbols-rounded"
            aria-hidden="true"
          >
            smart_toy
          </span>
          <span class="ai-summary-copy">
            <small>{{ $t('ai.settings.summary.activeModel') }}</small>
            <strong>{{ activeChatModel?.name || $t('ai.settings.summary.noActiveModel') }}</strong>
            <span>{{ $t('ai.settings.summary.routesCount', { count: routeDraft.length }) }}</span>
          </span>
        </button>

        <button
          class="ai-summary-tile"
          type="button"
          @click="activeSection = 'models'"
        >
          <span
            class="ai-summary-icon material-symbols-rounded"
            aria-hidden="true"
          >
            cloud
          </span>
          <span class="ai-summary-copy">
            <small>{{ $t('ai.settings.summary.providers') }}</small>
            <strong>{{ providers.length }}</strong>
            <span>{{ $t('ai.settings.providersTitle') }}</span>
          </span>
        </button>

        <button
          class="ai-summary-tile"
          :class="{ 'is-warning': enabledKeysCount === 0 }"
          type="button"
          @click="activeSection = 'keys'"
        >
          <span
            class="ai-summary-icon material-symbols-rounded"
            aria-hidden="true"
          >
            key
          </span>
          <span class="ai-summary-copy">
            <small>{{ $t('ai.settings.summary.enabledKeys') }}</small>
            <strong>
              {{ $t('ai.settings.summary.keysRatio', { enabled: enabledKeysCount, total: keys.length }) }}
            </strong>
            <span>{{ $t('ai.settings.keysTitle') }}</span>
          </span>
        </button>

        <button
          v-if="embedding"
          class="ai-summary-tile"
          type="button"
          @click="activeSection = 'behavior'"
        >
          <span
            class="ai-summary-icon material-symbols-rounded"
            aria-hidden="true"
          >
            manage_search
          </span>
          <span class="ai-summary-copy">
            <small>{{ $t('ai.settings.summary.searchEngine') }}</small>
            <strong>{{ embedding.provider }}</strong>
            <span>{{ embedding.activeSources }} · {{ $t('ai.settings.indexedSources') }}</span>
          </span>
        </button>
      </section>

      <nav
        class="ai-section-nav"
        role="tablist"
        :aria-label="$t('ai.settings.title')"
      >
        <button
          v-for="section in sections"
          :key="section.id"
          type="button"
          role="tab"
          :aria-selected="activeSection === section.id"
          :class="{ active: activeSection === section.id }"
          @click="activeSection = section.id"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            {{ section.icon }}
          </span>
          <span>{{ $t(`ai.settings.sections.${section.id}`) }}</span>
          <span
            v-if="sectionBadge(section.id)"
            class="ai-section-count"
          >
            {{ sectionBadge(section.id) }}
          </span>
        </button>
      </nav>

      <div
        v-show="activeSection === 'models'"
        class="ai-section-panel ai-models-layout"
        role="tabpanel"
      >
        <section class="ai-settings-card">
          <div class="ai-settings-card-head">
            <div class="ai-card-title-group">
              <span
                class="ai-card-icon material-symbols-rounded"
                aria-hidden="true"
              >
                smart_toy
              </span>
              <div>
                <h2>{{ $t('ai.settings.modelTitle') }}</h2>
                <p>{{ $t('ai.settings.modelHelp') }}</p>
              </div>
            </div>
            <AppBadge
              v-if="selectedModel?.active"
              class="ai-status-pill is-published"
            >
              {{ $t('ai.settings.activeModel') }}
            </AppBadge>
          </div>

          <div class="ai-subpanel">
            <div class="ai-settings-inline">
              <label class="field">
                <span>{{ $t('ai.settings.chatModel') }}</span>
                <select
                  v-model="selectedModelId"
                  class="select"
                >
                  <option
                    v-for="item in chatModels"
                    :key="item.id"
                    :value="item.id"
                  >
                    {{ modelOptionLabel(item) }}
                  </option>
                </select>
              </label>
              <button
                class="primary-btn"
                type="button"
                :disabled="!selectedModel || selectedModel.active"
                @click="activateModel"
              >
                <span
                  class="material-symbols-rounded"
                  aria-hidden="true"
                >
                  check_circle
                </span>
                {{ $t('ai.settings.activateModel') }}
              </button>
              <button
                v-if="selectedModel && !selectedModel.active"
                class="danger-btn"
                type="button"
                @click="deleteModelTarget = selectedModel"
              >
                {{ $t('ai.settings.delete') }}
              </button>
            </div>
            <p
              v-if="!chatModels.length"
              class="ai-settings-empty"
            >
              {{ $t('ai.settings.noModels') }}
            </p>
            <div class="ai-settings-inline ai-add-model-row">
              <label class="field">
                <span>{{ $t('ai.settings.newModel') }}</span>
                <input
                  v-model.trim="newModelName"
                  class="input"
                  maxlength="100"
                  :placeholder="$t('ai.settings.newModelPlaceholder')"
                />
              </label>
              <button
                class="secondary-btn"
                type="button"
                :disabled="!newModelName.trim()"
                @click="addModel"
              >
                <span
                  class="material-symbols-rounded"
                  aria-hidden="true"
                >
                  add
                </span>
                {{ $t('ai.settings.addModel') }}
              </button>
            </div>
          </div>

          <template v-if="selectedModel">
            <div class="ai-routes-header">
              <div>
                <h3>{{ $t('ai.settings.routesTitle') }}</h3>
                <p>{{ $t('ai.settings.routesHelp') }}</p>
              </div>
              <button
                class="secondary-btn compact"
                type="button"
                :disabled="routeDraft.length >= providers.length"
                @click="addRoute"
              >
                <span
                  class="material-symbols-rounded"
                  aria-hidden="true"
                >
                  add
                </span>
                {{ $t('ai.settings.addRoute') }}
              </button>
            </div>

            <div class="ai-route-list">
              <div
                v-for="(route, index) in routeDraft"
                :key="`${route.providerId}-${index}`"
                class="ai-route-row"
              >
                <span class="ai-route-step">{{ index + 1 }}</span>
                <label class="field">
                  <span>{{ $t('ai.settings.chatProvider') }}</span>
                  <select
                    v-model="route.providerId"
                    class="select"
                  >
                    <option
                      v-for="item in providers"
                      :key="item.id"
                      :value="item.id"
                      :disabled="
                        routeDraft.some(
                          (other, otherIndex) => otherIndex !== index && other.providerId === item.id,
                        )
                      "
                    >
                      {{ item.name }}
                    </option>
                  </select>
                </label>
                <label class="field">
                  <span>{{ $t('ai.settings.providerModelId') }}</span>
                  <input
                    v-model.trim="route.providerModel"
                    class="input"
                    maxlength="128"
                    :placeholder="$t('ai.settings.compatibleModelPlaceholder')"
                  />
                </label>
                <div class="ai-route-actions">
                  <button
                    class="icon-btn"
                    type="button"
                    :disabled="index === 0"
                    :aria-label="$t('ai.settings.moveUp')"
                    :title="$t('ai.settings.moveUp')"
                    @click="moveRoute(index, -1)"
                  >
                    <span
                      class="material-symbols-rounded"
                      aria-hidden="true"
                    >
                      arrow_upward
                    </span>
                  </button>
                  <button
                    class="icon-btn"
                    type="button"
                    :disabled="index === routeDraft.length - 1"
                    :aria-label="$t('ai.settings.moveDown')"
                    :title="$t('ai.settings.moveDown')"
                    @click="moveRoute(index, 1)"
                  >
                    <span
                      class="material-symbols-rounded"
                      aria-hidden="true"
                    >
                      arrow_downward
                    </span>
                  </button>
                  <button
                    class="icon-btn danger-text"
                    type="button"
                    :disabled="routeDraft.length === 1"
                    :aria-label="$t('ai.settings.removeRoute')"
                    :title="$t('ai.settings.removeRoute')"
                    @click="routeDraft.splice(index, 1)"
                  >
                    <span
                      class="material-symbols-rounded"
                      aria-hidden="true"
                    >
                      delete
                    </span>
                  </button>
                </div>
              </div>
            </div>

            <div class="ai-settings-actions ai-card-footer">
              <button
                class="primary-btn"
                type="button"
                :disabled="saving || !routeDraft.length"
                @click="saveRoutes"
              >
                <span
                  class="material-symbols-rounded"
                  aria-hidden="true"
                >
                  save
                </span>
                {{ $t('ai.settings.saveRoutes') }}
              </button>
              <button
                class="secondary-btn"
                type="button"
                :disabled="saving || !selectedModel.active"
                @click="testModel"
              >
                <span
                  class="material-symbols-rounded"
                  aria-hidden="true"
                >
                  bolt
                </span>
                {{ $t('ai.settings.testModel') }}
              </button>
            </div>
          </template>
        </section>

        <section class="ai-settings-card">
          <div class="ai-settings-card-head">
            <div class="ai-card-title-group">
              <span
                class="ai-card-icon material-symbols-rounded"
                aria-hidden="true"
              >
                cloud
              </span>
              <div>
                <h2>{{ $t('ai.settings.providersTitle') }}</h2>
                <p>{{ $t('ai.settings.providersHelp') }}</p>
              </div>
            </div>
            <button
              class="primary-btn compact"
              type="button"
              @click="openProviderDialog()"
            >
              <span
                class="material-symbols-rounded"
                aria-hidden="true"
              >
                add
              </span>
              {{ $t('ai.settings.addProvider') }}
            </button>
          </div>

          <p
            v-if="!providers.length"
            class="ai-settings-empty"
          >
            {{ $t('ai.settings.noProviders') }}
          </p>
          <div
            v-else
            class="ai-item-list"
          >
            <article
              v-for="item in providers"
              :key="item.id"
              class="ai-entity-row"
            >
              <div class="ai-entity-copy">
                <div class="ai-entity-title">
                  <strong>{{ item.name }}</strong>
                  <span class="ai-mini-tag">
                    {{ $t(`ai.settings.connectionTypes.${item.connectionType}`) }}
                  </span>
                </div>
                <small
                  v-if="item.baseUrl"
                  class="ai-settings-provider-url"
                >
                  {{ item.baseUrl }}
                </small>
              </div>
              <div class="ai-settings-item-actions">
                <button
                  class="secondary-btn compact"
                  type="button"
                  @click="openProviderDialog(item)"
                >
                  {{ $t('ai.settings.editProvider') }}
                </button>
                <button
                  v-if="item.connectionType !== 'GEMINI'"
                  class="icon-btn danger-text"
                  type="button"
                  :aria-label="$t('ai.settings.delete')"
                  :title="$t('ai.settings.delete')"
                  @click="deleteProviderTarget = item"
                >
                  <span
                    class="material-symbols-rounded"
                    aria-hidden="true"
                  >
                    delete
                  </span>
                </button>
              </div>
            </article>
          </div>
        </section>
      </div>

      <div
        v-show="activeSection === 'keys'"
        class="ai-section-panel ai-keys-layout"
        role="tabpanel"
      >
        <section class="ai-settings-card">
          <div class="ai-settings-card-head">
            <div class="ai-card-title-group">
              <span
                class="ai-card-icon material-symbols-rounded"
                aria-hidden="true"
              >
                key
              </span>
              <div>
                <h2>{{ $t('ai.settings.keysTitle') }}</h2>
                <p>{{ $t('ai.settings.keysHelp') }}</p>
              </div>
            </div>
            <button
              class="primary-btn"
              type="button"
              @click="openKeyDialog"
            >
              <span
                class="material-symbols-rounded"
                aria-hidden="true"
              >
                add
              </span>
              {{ $t('ai.settings.addKey') }}
            </button>
          </div>

          <p
            v-if="!keys.length"
            class="ai-settings-empty"
          >
            {{ $t('ai.settings.noKeys') }}
          </p>
          <div
            v-else
            class="ai-item-list"
          >
            <article
              v-for="item in keys"
              :key="item.id"
              class="ai-entity-row"
              :class="{ 'is-muted': !item.enabled }"
            >
              <div class="ai-entity-copy">
                <div class="ai-entity-title">
                  <strong>{{ item.label }}</strong>
                  <span
                    class="ai-status-pill"
                    :class="{ 'is-published': item.enabled, 'is-archived': !item.enabled }"
                  >
                    {{ keyStatusLabel(item) }}
                  </span>
                  <span class="ai-mini-tag">{{ providerLabel(item.providerId) }}</span>
                </div>
                <div class="ai-key-meta">
                  <code class="ai-masked-key">{{ item.maskedKey }}</code>
                  <span>{{ $t('ai.settings.uses', { count: item.usageCount }) }}</span>
                  <span v-if="item.lastUsedAt">
                    {{ $t('ai.settings.lastUsed', { date: formatShortDate(item.lastUsedAt) }) }}
                  </span>
                  <span v-else>{{ $t('ai.settings.neverUsed') }}</span>
                </div>
              </div>
              <div class="ai-settings-item-actions">
                <button
                  class="secondary-btn compact"
                  type="button"
                  @click="toggleKey(item)"
                >
                  {{ keyActionLabel(item) }}
                </button>
                <button
                  class="icon-btn danger-text"
                  type="button"
                  :aria-label="$t('ai.settings.delete')"
                  :title="$t('ai.settings.delete')"
                  @click="deleteKey = item"
                >
                  <span
                    class="material-symbols-rounded"
                    aria-hidden="true"
                  >
                    delete
                  </span>
                </button>
              </div>
            </article>
          </div>
        </section>

        <AiKeyUsagePanel
          class="ai-settings-card"
          :revision="usageRevision"
        />
      </div>

      <div
        v-show="activeSection === 'behavior'"
        class="ai-section-panel ai-behavior-layout"
        role="tabpanel"
      >
        <section class="ai-settings-card">
          <div class="ai-card-title-group">
            <span
              class="ai-card-icon material-symbols-rounded"
              aria-hidden="true"
            >
              forum
            </span>
            <div>
              <h2>{{ $t('ai.settings.conversationTitle') }}</h2>
            </div>
          </div>

          <div class="ai-form-two-col">
            <label class="field">
              <span>{{ $t('ai.settings.maxAttachmentFiles') }}</span>
              <input
                v-model.number="maxAttachmentFiles"
                class="input"
                type="number"
                min="1"
                max="10"
              />
            </label>
            <label class="field">
              <span>{{ $t('ai.settings.maxAttachmentTotalMib') }}</span>
              <input
                v-model.number="maxAttachmentTotalMib"
                class="input"
                type="number"
                min="1"
                max="25"
              />
            </label>
          </div>
          <small class="field-hint">{{ $t('ai.settings.attachmentLimitHelp') }}</small>

          <div class="ai-subpanel">
            <label class="ai-settings-check">
              <input
                v-model="summaryEnabled"
                type="checkbox"
              />
              <span>{{ $t('ai.settings.summaryEnabled') }}</span>
            </label>
            <label class="field">
              <span>{{ $t('ai.settings.summaryThreshold') }}</span>
              <input
                v-model.number="threshold"
                class="input"
                type="number"
                min="4"
                max="200"
                :disabled="!summaryEnabled"
              />
            </label>
          </div>

          <div class="ai-settings-actions ai-card-footer">
            <button
              class="primary-btn"
              type="button"
              :disabled="saving"
              @click="saveSettings"
            >
              <span
                class="material-symbols-rounded"
                aria-hidden="true"
              >
                save
              </span>
              {{ $t('common.save') }}
            </button>
          </div>
        </section>

        <section
          v-if="embedding"
          class="ai-settings-card"
        >
          <div class="ai-card-title-group">
            <span
              class="ai-card-icon material-symbols-rounded"
              aria-hidden="true"
            >
              manage_search
            </span>
            <div>
              <h2>{{ $t('ai.settings.embeddingTitle') }}</h2>
              <p>{{ $t('ai.settings.embeddingHelp') }}</p>
            </div>
          </div>

          <div class="ai-embedding-metrics">
            <div class="ai-metric-chip">
              <small>{{ $t('ai.settings.indexedSources') }}</small>
              <strong>{{ embedding.activeSources }}</strong>
            </div>
            <div class="ai-metric-chip">
              <small>{{ $t('ai.settings.pendingSources') }}</small>
              <strong>{{ embedding.pendingSources }}</strong>
            </div>
            <div class="ai-metric-chip">
              <small>{{ $t('ai.settings.outdatedSources') }}</small>
              <strong>{{ embedding.outdatedSources }}</strong>
            </div>
          </div>

          <dl class="ai-settings-facts">
            <div>
              <dt>{{ $t('ai.settings.embeddingProvider') }}</dt>
              <dd>{{ embedding.provider }}</dd>
            </div>
            <div>
              <dt>{{ $t('ai.settings.embeddingModel') }}</dt>
              <dd>
                {{ embedding.model }} ·
                {{ $t('ai.settings.dimensionCount', { count: embedding.dimensions }) }}
              </dd>
            </div>
          </dl>

          <label class="field">
            <span>{{ $t('ai.settings.embeddingChoice') }}</span>
            <select
              v-model="selectedEmbeddingProfile"
              class="select"
              :disabled="!embedding.enabled || saving"
            >
              <option value="ONNX_E5">{{ $t('ai.settings.embeddingOnnx') }}</option>
              <option value="GEMINI_2">{{ $t('ai.settings.embeddingGemini') }}</option>
            </select>
          </label>

          <div class="ai-settings-actions ai-card-footer">
            <button
              class="primary-btn"
              type="button"
              :disabled="!canChangeEmbedding"
              @click="confirmEmbedding = true"
            >
              {{ $t('ai.settings.changeEmbedding') }}
            </button>
            <button
              class="secondary-btn"
              type="button"
              :disabled="!embedding.enabled || saving"
              @click="confirmReindex = true"
            >
              <span
                class="material-symbols-rounded"
                aria-hidden="true"
              >
                refresh
              </span>
              {{ $t('ai.settings.reindex') }}
            </button>
          </div>
        </section>
      </div>

      <div
        v-show="activeSection === 'prompts'"
        class="ai-section-panel"
        role="tabpanel"
      >
        <section class="ai-settings-card">
          <div class="ai-settings-card-head">
            <div class="ai-card-title-group">
              <span
                class="ai-card-icon material-symbols-rounded"
                aria-hidden="true"
              >
                edit_note
              </span>
              <div>
                <h2>{{ $t('ai.settings.promptsTitle') }}</h2>
                <p>{{ $t('ai.settings.promptsHelp') }}</p>
              </div>
            </div>
            <button
              class="primary-btn"
              type="button"
              @click="beginDraft"
            >
              <span
                class="material-symbols-rounded"
                aria-hidden="true"
              >
                add
              </span>
              {{ $t('ai.settings.newVersion') }}
            </button>
          </div>

          <div class="ai-prompts-toolbar">
            <div
              class="ai-settings-tabs"
              role="tablist"
              :aria-label="$t('ai.settings.promptsTitle')"
            >
              <button
                v-for="item in modes"
                :key="item"
                type="button"
                role="tab"
                :aria-selected="activeMode === item"
                :class="{ active: activeMode === item }"
                @click="activeMode = item"
              >
                <span>{{ $t(`ai.settings.modes.${item.toLowerCase()}`) }}</span>
                <span class="ai-mode-count">{{ modeCount(item) }}</span>
              </button>
            </div>
            <span
              v-if="modePrompts.length"
              class="ai-prompts-range"
            >
              {{ $t('ai.settings.promptsRange', promptRange) }}
            </span>
          </div>

          <p
            v-if="!modePrompts.length"
            class="ai-settings-empty"
          >
            {{ $t('ai.settings.noPrompts') }}
          </p>

          <div
            v-else
            class="ai-prompt-list"
          >
            <article
              v-for="item in pagedModePrompts"
              :key="item.id"
              class="ai-settings-prompt"
              :class="{ 'is-active-prompt': item.status === 'PUBLISHED' }"
            >
              <header class="ai-prompt-header">
                <div class="ai-settings-prompt-meta">
                  <strong>{{ $t('ai.settings.version', { number: item.versionNumber }) }}</strong>
                  <span
                    class="ai-status-pill"
                    :class="promptStatusTone(item.status)"
                  >
                    {{ $t(`ai.settings.status.${item.status.toLowerCase()}`) }}
                  </span>
                  <span class="ai-mini-tag">{{ item.language }}</span>
                  <small v-if="promptDateLabel(item)">{{ promptDateLabel(item) }}</small>
                </div>
                <button
                  v-if="item.status === 'DRAFT'"
                  class="primary-btn compact"
                  type="button"
                  @click="publishPrompt = item"
                >
                  <span
                    class="material-symbols-rounded"
                    aria-hidden="true"
                  >
                    publish
                  </span>
                  {{ $t('ai.settings.publish') }}
                </button>
              </header>

              <div
                class="ai-prompt-body"
                :class="{ 'is-clamped': isLongPrompt(item.content) && !isPromptExpanded(item.id) }"
              >
                <p>{{ item.content }}</p>
              </div>

              <div
                v-if="isLongPrompt(item.content)"
                class="ai-prompt-footer"
              >
                <button
                  class="ai-text-btn"
                  type="button"
                  @click="togglePromptExpanded(item.id)"
                >
                  {{ promptToggleLabel(item.id) }}
                </button>
              </div>
            </article>
          </div>

          <AppPagination
            v-model:page="promptPage"
            :page-size="promptPageSize"
            :total="modePrompts.length"
          />
        </section>
      </div>
    </template>

    <AppDialog
      :open="providerDialog"
      form
      size="small"
      :title="providerDialogTitle"
      @close="providerDialog = false"
      @submit="saveProvider"
    >
      <div class="ai-settings-form">
        <label class="field">
          <span>{{ $t('ai.settings.providerName') }}</span>
          <input
            v-model.trim="providerName"
            class="input"
            maxlength="100"
            required
          />
        </label>
        <label class="field">
          <span>{{ $t('ai.settings.connectionType') }}</span>
          <select
            v-model="connectionType"
            class="select"
          >
            <option value="GEMINI">{{ $t('ai.settings.connectionTypes.GEMINI') }}</option>
            <option value="OPENAI_COMPATIBLE">
              {{ $t('ai.settings.connectionTypes.OPENAI_COMPATIBLE') }}
            </option>
          </select>
        </label>
        <label
          v-if="connectionType === 'OPENAI_COMPATIBLE'"
          class="field"
        >
          <span>{{ $t('ai.settings.compatibleBaseUrl') }}</span>
          <input
            v-model.trim="providerBaseUrl"
            class="input"
            type="url"
            maxlength="2048"
            :placeholder="$t('ai.settings.compatibleBaseUrlPlaceholder')"
            required
          />
          <small class="field-hint">{{ $t('ai.settings.compatibleBaseUrlHelp') }}</small>
        </label>
      </div>
      <template #footer>
        <button
          class="secondary-btn"
          type="button"
          @click="providerDialog = false"
        >
          {{ $t('common.cancel') }}
        </button>
        <button
          class="primary-btn"
          type="submit"
          :disabled="saving"
        >
          {{ $t('common.save') }}
        </button>
      </template>
    </AppDialog>

    <AppDialog
      :open="Boolean(deleteProviderTarget)"
      size="small"
      :title="$t('ai.settings.deleteProviderTitle')"
      @close="deleteProviderTarget = null"
    >
      <p>{{ $t('ai.settings.deleteProviderText', { name: deleteProviderTarget?.name }) }}</p>
      <template #footer>
        <button
          class="secondary-btn"
          type="button"
          @click="deleteProviderTarget = null"
        >
          {{ $t('common.cancel') }}
        </button>
        <button
          class="danger-btn"
          type="button"
          @click="removeProvider"
        >
          {{ $t('ai.settings.delete') }}
        </button>
      </template>
    </AppDialog>

    <AppDialog
      :open="Boolean(deleteModelTarget)"
      size="small"
      :title="$t('ai.settings.deleteModelTitle')"
      @close="deleteModelTarget = null"
    >
      <p>{{ $t('ai.settings.deleteModelText', { name: deleteModelTarget?.name }) }}</p>
      <template #footer>
        <button
          class="secondary-btn"
          type="button"
          @click="deleteModelTarget = null"
        >
          {{ $t('common.cancel') }}
        </button>
        <button
          class="danger-btn"
          type="button"
          @click="removeModel"
        >
          {{ $t('ai.settings.delete') }}
        </button>
      </template>
    </AppDialog>

    <AppDialog
      :open="keyDialog"
      form
      size="small"
      :title="$t('ai.settings.addKey')"
      @close="closeKeyDialog"
      @submit="addKey"
    >
      <div class="ai-settings-form">
        <p
          v-if="keyDialogError"
          class="ai-settings-error"
          role="alert"
        >
          {{ keyDialogError }}
        </p>
        <p
          v-if="keyDialogSuccess"
          class="ai-settings-success"
          role="status"
        >
          {{ keyDialogSuccess }}
        </p>
        <label class="field">
          <span>{{ $t('ai.settings.chatProvider') }}</span>
          <select
            v-model="keyProvider"
            class="select"
          >
            <option
              v-for="item in providers"
              :key="item.id"
              :value="item.id"
            >
              {{ item.name }}
            </option>
          </select>
        </label>
        <label class="field">
          <span>{{ $t('ai.settings.keyLabel') }}</span>
          <input
            v-model="keyLabel"
            class="input"
            maxlength="100"
            required
          />
        </label>
        <label class="field">
          <span>{{ $t('ai.settings.keyValue') }}</span>
          <input
            v-model="keyValue"
            class="input"
            type="password"
            autocomplete="off"
            required
          />
        </label>
        <label
          v-if="selectedKeyProviderIsCompatible"
          class="field"
        >
          <span>{{ $t('ai.settings.providerModelId') }}</span>
          <input
            v-model.trim="keyTestModel"
            class="input"
            maxlength="128"
            :placeholder="$t('ai.settings.compatibleModelPlaceholder')"
          />
          <small class="field-hint">{{ $t('ai.settings.keyTestModelHelp') }}</small>
        </label>
        <p>{{ $t('ai.settings.keyPrivacy') }}</p>
      </div>
      <template #footer>
        <button
          class="secondary-btn"
          type="button"
          :disabled="keyTesting"
          @click="testKey"
        >
          {{ $t('ai.settings.testKey') }}
        </button>
        <button
          class="primary-btn"
          type="submit"
        >
          {{ $t('common.save') }}
        </button>
      </template>
    </AppDialog>

    <AppDialog
      :open="Boolean(deleteKey)"
      size="small"
      :title="$t('ai.settings.deleteKeyTitle')"
      @close="deleteKey = null"
    >
      <p>{{ $t('ai.settings.deleteKeyText', { label: deleteKey?.label }) }}</p>
      <template #footer>
        <button
          class="secondary-btn"
          type="button"
          @click="deleteKey = null"
        >
          {{ $t('common.cancel') }}
        </button>
        <button
          class="danger-btn"
          type="button"
          @click="removeKey"
        >
          {{ $t('ai.settings.delete') }}
        </button>
      </template>
    </AppDialog>

    <AppDialog
      :open="draftDialog"
      form
      size="large"
      :title="$t('ai.settings.newVersion')"
      @close="draftDialog = false"
      @submit="createDraft"
    >
      <div class="ai-settings-form">
        <label class="field">
          <span>{{ $t('ai.settings.language') }}</span>
          <input
            v-model="draftLanguage"
            class="input"
            maxlength="10"
            required
          />
        </label>
        <label class="field">
          <span>{{ $t('ai.settings.promptText') }}</span>
          <textarea
            v-model="draftContent"
            class="textarea"
            rows="12"
            maxlength="20000"
            required
          />
        </label>
      </div>
      <template #footer>
        <button
          class="secondary-btn"
          type="button"
          @click="draftDialog = false"
        >
          {{ $t('common.cancel') }}
        </button>
        <button
          class="primary-btn"
          type="submit"
        >
          {{ $t('ai.settings.saveDraft') }}
        </button>
      </template>
    </AppDialog>

    <AppDialog
      :open="Boolean(publishPrompt)"
      size="small"
      :title="$t('ai.settings.publish')"
      @close="publishPrompt = null"
    >
      <p>{{ $t('ai.settings.publishText') }}</p>
      <template #footer>
        <button
          class="secondary-btn"
          type="button"
          @click="publishPrompt = null"
        >
          {{ $t('common.cancel') }}
        </button>
        <button
          class="primary-btn"
          type="button"
          @click="publish"
        >
          {{ $t('ai.settings.publish') }}
        </button>
      </template>
    </AppDialog>

    <AppDialog
      :open="confirmReindex"
      size="small"
      :title="$t('ai.settings.reindex')"
      @close="confirmReindex = false"
    >
      <p>{{ $t('ai.settings.reindexConfirm') }}</p>
      <template #footer>
        <button
          class="secondary-btn"
          type="button"
          @click="confirmReindex = false"
        >
          {{ $t('common.cancel') }}
        </button>
        <button
          class="primary-btn"
          type="button"
          :disabled="saving"
          @click="reindex"
        >
          {{ $t('ai.settings.reindex') }}
        </button>
      </template>
    </AppDialog>

    <AppDialog
      :open="confirmEmbedding"
      size="small"
      :title="$t('ai.settings.changeEmbedding')"
      @close="confirmEmbedding = false"
    >
      <p>{{ $t('ai.settings.changeEmbeddingConfirm') }}</p>
      <template #footer>
        <button
          class="secondary-btn"
          type="button"
          @click="confirmEmbedding = false"
        >
          {{ $t('common.cancel') }}
        </button>
        <button
          class="primary-btn"
          type="button"
          :disabled="saving"
          @click="selectEmbedding"
        >
          {{ $t('ai.settings.changeEmbedding') }}
        </button>
      </template>
    </AppDialog>
  </section>
</template>

<style scoped>
.ai-settings-page {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 20px;
}

.ai-settings-loading {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 12px;
  min-height: 200px;
  border: 1px dashed var(--line);
  border-radius: 18px;
  background: var(--panel);
  color: var(--muted);
}

.ai-banner {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px 14px;
  border: 1px solid transparent;
  border-radius: 14px;
  font-size: 0.88rem;
  font-weight: 700;
}

.ai-banner p {
  flex: 1;
  margin: 0;
}

.ai-banner.is-error {
  border-color: color-mix(in srgb, var(--danger) 26%, transparent);
  background: color-mix(in srgb, var(--danger) 9%, transparent);
  color: var(--danger);
}

.ai-banner.is-success {
  border-color: color-mix(in srgb, var(--success) 26%, transparent);
  background: color-mix(in srgb, var(--success) 10%, transparent);
  color: var(--success);
}

.ai-summary-strip {
  display: grid;
  gap: 12px;
  grid-template-columns: repeat(4, minmax(0, 1fr));
}

.ai-summary-tile {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  min-width: 0;
  padding: 15px 16px;
  border: 1px solid var(--line);
  border-radius: 18px;
  background: var(--panel);
  box-shadow: var(--shadow);
  text-align: left;
  transition:
    border-color 0.18s ease,
    transform 0.18s ease;
}

.ai-summary-tile:hover {
  border-color: color-mix(in srgb, var(--brand-primary) 38%, transparent);
  transform: translateY(-1px);
}

.ai-summary-tile.is-warning {
  border-color: color-mix(in srgb, var(--warning) 38%, transparent);
  background: linear-gradient(145deg, var(--panel), color-mix(in srgb, var(--warning) 7%, transparent));
}

.ai-summary-icon {
  display: grid;
  width: 40px;
  height: 40px;
  flex: 0 0 40px;
  border-radius: 13px;
  background: color-mix(in srgb, var(--brand-primary) 10%, transparent);
  color: var(--brand-primary);
  place-items: center;
}

.ai-summary-tile.is-warning .ai-summary-icon {
  background: color-mix(in srgb, var(--warning) 14%, transparent);
  color: var(--warning);
}

.ai-summary-copy {
  display: grid;
  gap: 3px;
  min-width: 0;
}

.ai-summary-copy small {
  color: var(--muted);
  font-size: 0.72rem;
  font-weight: 800;
}

.ai-summary-copy strong {
  color: var(--text);
  font-size: 1.05rem;
  font-weight: 900;
  line-height: 1.2;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ai-summary-copy span {
  color: var(--muted);
  font-size: 0.75rem;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ai-section-nav {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  padding: 6px;
  border: 1px solid var(--line);
  border-radius: 16px;
  background: var(--panel);
}

.ai-section-nav button {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  min-height: 42px;
  padding: 0 14px;
  border: 1px solid transparent;
  border-radius: 12px;
  color: var(--muted);
  font-size: 0.86rem;
  font-weight: 800;
  transition:
    background 0.16s ease,
    color 0.16s ease,
    border-color 0.16s ease;
}

.ai-section-nav button:hover {
  background: var(--bg-secondary);
  color: var(--text);
}

.ai-section-nav button.active {
  border-color: color-mix(in srgb, var(--brand-primary) 26%, transparent);
  background: color-mix(in srgb, var(--brand-primary) 12%, var(--panel));
  color: var(--brand-primary);
}

.ai-section-nav .material-symbols-rounded {
  font-size: 19px;
}

.ai-section-count {
  padding: 2px 7px;
  border-radius: 999px;
  background: color-mix(in srgb, var(--muted) 12%, transparent);
  color: inherit;
  font-size: 0.72rem;
  font-weight: 850;
}

.ai-section-nav button.active .ai-section-count {
  background: color-mix(in srgb, var(--brand-primary) 14%, transparent);
}

.ai-section-panel {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 18px;
  align-items: start;
}

.ai-models-layout {
  grid-template-columns: minmax(0, 1.4fr) minmax(0, 1fr);
}

.ai-behavior-layout {
  grid-template-columns: repeat(2, minmax(0, 1fr));
}

.ai-keys-layout {
  grid-template-columns: minmax(0, 1fr);
}

.ai-settings-card {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 16px;
  min-width: 0;
  padding: 22px;
  border: 1px solid var(--line);
  border-radius: 20px;
  background: var(--panel);
  box-shadow: var(--shadow);
}

.ai-settings-card h2,
.ai-settings-card h3,
.ai-settings-card p {
  margin: 0;
}

.ai-settings-card h2 {
  font-size: 1.12rem;
  font-weight: 900;
  letter-spacing: -0.02em;
}

.ai-settings-card h3 {
  font-size: 0.96rem;
  font-weight: 850;
}

.ai-settings-card p {
  color: var(--muted);
  font-size: 0.84rem;
  line-height: 1.5;
}

.ai-settings-card-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
}

.ai-card-title-group {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  min-width: 0;
}

.ai-card-title-group > div {
  display: grid;
  gap: 4px;
  min-width: 0;
}

.ai-card-icon {
  display: grid;
  width: 38px;
  height: 38px;
  flex: 0 0 38px;
  border-radius: 12px;
  background: color-mix(in srgb, var(--brand-primary) 10%, transparent);
  color: var(--brand-primary);
  font-size: 20px;
  place-items: center;
}

.ai-subpanel {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 12px;
  padding: 15px;
  border: 1px solid var(--line-soft);
  border-radius: 15px;
  background: var(--bg-secondary);
}

.ai-add-model-row {
  padding-top: 12px;
  border-top: 1px solid var(--line-soft);
}

.ai-settings-inline {
  display: flex;
  align-items: end;
  flex-wrap: wrap;
  gap: 10px;
}

.ai-settings-inline .field {
  flex: 1 1 200px;
  min-width: 0;
}

.ai-routes-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}

.ai-routes-header > div {
  display: grid;
  gap: 4px;
}

.ai-route-list,
.ai-item-list,
.ai-prompt-list {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 10px;
}

.ai-route-row {
  display: grid;
  grid-template-columns: 32px minmax(150px, 1fr) minmax(170px, 1fr) auto;
  align-items: end;
  gap: 10px;
  padding: 12px;
  border: 1px solid var(--line-soft);
  border-radius: 14px;
  background: var(--bg-secondary);
}

.ai-route-step {
  display: grid;
  width: 32px;
  height: 32px;
  align-self: center;
  border-radius: 10px;
  background: color-mix(in srgb, var(--brand-primary) 12%, transparent);
  color: var(--brand-primary);
  font-size: 0.82rem;
  font-weight: 900;
  place-items: center;
}

.ai-route-actions {
  display: flex;
  align-items: center;
  gap: 2px;
}

.ai-route-actions .icon-btn {
  width: 34px;
  height: 34px;
}

.ai-route-actions .material-symbols-rounded {
  font-size: 18px;
}

.ai-entity-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  padding: 13px 15px;
  border: 1px solid var(--line-soft);
  border-radius: 15px;
  background: var(--bg-secondary);
}

.ai-entity-row.is-muted {
  opacity: 0.72;
}

.ai-entity-copy {
  display: grid;
  gap: 5px;
  min-width: 0;
  flex: 1;
}

.ai-entity-title {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.ai-entity-title strong {
  color: var(--text);
  font-size: 0.92rem;
}

.ai-key-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px 12px;
  color: var(--muted);
  font-size: 0.78rem;
}

.ai-masked-key {
  padding: 2px 7px;
  border-radius: 7px;
  background: var(--panel);
  border: 1px solid var(--line-soft);
  color: var(--text);
  font-size: 0.76rem;
}

.ai-mini-tag {
  display: inline-flex;
  align-items: center;
  padding: 2px 8px;
  border-radius: 999px;
  background: var(--panel);
  border: 1px solid var(--line);
  color: var(--muted);
  font-size: 0.72rem;
  font-weight: 800;
}

.ai-status-pill {
  display: inline-flex;
  align-items: center;
  padding: 3px 9px;
  border-radius: 999px;
  font-size: 0.72rem;
  font-weight: 850;
}

.ai-status-pill.is-published {
  background: color-mix(in srgb, var(--success) 12%, transparent);
  color: var(--success);
}

.ai-status-pill.is-draft {
  background: color-mix(in srgb, var(--brand-primary) 12%, transparent);
  color: var(--brand-primary);
}

.ai-status-pill.is-archived {
  background: color-mix(in srgb, var(--muted) 12%, transparent);
  color: var(--muted);
}

.ai-settings-provider-url {
  color: var(--muted);
  font-size: 0.78rem;
  overflow-wrap: anywhere;
  word-break: break-all;
}

.ai-settings-item-actions {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-shrink: 0;
}

.ai-settings-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.ai-card-footer {
  padding-top: 12px;
  border-top: 1px solid var(--line-soft);
}

.ai-form-two-col {
  display: grid;
  gap: 12px;
  grid-template-columns: repeat(2, minmax(0, 1fr));
}

.ai-settings-check {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 0.88rem;
  font-weight: 800;
  cursor: pointer;
}

.ai-settings-check input {
  width: 18px;
  height: 18px;
  margin: 0;
  accent-color: var(--brand-primary);
}

.ai-embedding-metrics {
  display: grid;
  gap: 10px;
  grid-template-columns: repeat(3, minmax(0, 1fr));
}

.ai-metric-chip {
  display: grid;
  gap: 4px;
  padding: 12px;
  border: 1px solid var(--line-soft);
  border-radius: 14px;
  background: var(--bg-secondary);
}

.ai-metric-chip small {
  color: var(--muted);
  font-size: 0.72rem;
  font-weight: 800;
  line-height: 1.3;
}

.ai-metric-chip strong {
  color: var(--text);
  font-size: 1.3rem;
  font-weight: 900;
}

.ai-settings-facts {
  display: grid;
  gap: 4px;
  margin: 0;
}

.ai-settings-facts > div {
  display: flex;
  justify-content: space-between;
  gap: 12px;
  padding: 9px 0;
  border-bottom: 1px solid var(--line-soft);
  font-size: 0.84rem;
}

.ai-settings-facts dt {
  color: var(--muted);
}

.ai-settings-facts dd {
  margin: 0;
  font-weight: 800;
  text-align: right;
  overflow-wrap: anywhere;
}

.ai-settings-empty {
  padding: 16px;
  border: 1px dashed var(--line);
  border-radius: 14px;
  background: var(--bg-secondary);
  text-align: center;
}

.ai-prompts-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.ai-settings-tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.ai-settings-tabs button {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 8px 12px;
  border: 1px solid var(--line);
  border-radius: 11px;
  background: var(--panel);
  color: var(--text);
  font-size: 0.83rem;
  font-weight: 750;
}

.ai-settings-tabs button.active {
  border-color: var(--brand-primary);
  background: color-mix(in srgb, var(--brand-primary) 12%, var(--panel));
  color: var(--brand-primary);
  font-weight: 850;
}

.ai-mode-count {
  padding: 1px 6px;
  border-radius: 999px;
  background: color-mix(in srgb, var(--muted) 12%, transparent);
  font-size: 0.7rem;
  font-weight: 850;
}

.ai-settings-tabs button.active .ai-mode-count {
  background: color-mix(in srgb, var(--brand-primary) 14%, transparent);
}

.ai-prompts-range {
  color: var(--muted);
  font-size: 0.8rem;
  font-weight: 750;
}

.ai-settings-prompt {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 12px;
  padding: 16px;
  border: 1px solid var(--line);
  border-radius: 16px;
  background: var(--panel);
}

.ai-settings-prompt.is-active-prompt {
  border-color: color-mix(in srgb, var(--success) 32%, transparent);
  background: linear-gradient(180deg, color-mix(in srgb, var(--success) 5%, var(--panel)), var(--panel) 48%);
}

.ai-prompt-header {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.ai-settings-prompt-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.ai-settings-prompt-meta strong {
  color: var(--text);
  font-size: 0.94rem;
}

.ai-settings-prompt-meta small {
  color: var(--muted);
  font-size: 0.76rem;
}

.ai-prompt-body {
  padding: 14px;
  border: 1px solid var(--line-soft);
  border-radius: 12px;
  background: var(--bg-secondary);
}

.ai-prompt-body > p {
  margin: 0;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  color: var(--text);
  font-size: 0.85rem;
  line-height: 1.6;
}

.ai-prompt-body.is-clamped > p {
  display: -webkit-box;
  -webkit-line-clamp: 6;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.ai-prompt-footer {
  display: flex;
  justify-content: flex-end;
}

.ai-text-btn {
  padding: 4px 8px;
  border-radius: 8px;
  color: var(--brand-primary);
  font-size: 0.8rem;
  font-weight: 850;
}

.ai-text-btn:hover {
  background: color-mix(in srgb, var(--brand-primary) 9%, transparent);
}

.ai-settings-form {
  display: grid;
  gap: 14px;
}

.ai-settings-form > p {
  margin: 0;
  color: var(--muted);
}

.ai-settings-error,
.ai-settings-success {
  margin: 0;
  padding: 10px 14px;
  border-radius: 10px;
}

.ai-settings-error {
  color: var(--danger);
  background: color-mix(in srgb, var(--danger) 10%, transparent);
}

.ai-settings-success {
  color: var(--success);
  background: color-mix(in srgb, var(--success) 10%, transparent);
}

@media (width <= 1120px) {
  .ai-summary-strip {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .ai-models-layout,
  .ai-behavior-layout {
    grid-template-columns: minmax(0, 1fr);
  }
}

@media (width <= 700px) {
  .ai-route-row {
    grid-template-columns: 32px minmax(0, 1fr);
  }

  .ai-route-row > .field {
    grid-column: 2;
  }

  .ai-route-actions {
    grid-column: 2;
  }

  .ai-form-two-col,
  .ai-embedding-metrics {
    grid-template-columns: minmax(0, 1fr);
  }
}

@media (width <= 560px) {
  .ai-summary-strip {
    grid-template-columns: minmax(0, 1fr);
  }

  .ai-settings-card {
    padding: 16px;
  }

  .ai-settings-card-head,
  .ai-routes-header,
  .ai-entity-row {
    align-items: stretch;
    flex-direction: column;
  }

  .ai-settings-item-actions {
    align-self: flex-start;
  }
}
</style>

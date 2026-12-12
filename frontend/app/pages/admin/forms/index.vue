<script setup lang="ts">
import type { ApiErrorBody } from '~/types/auth'
import type {
  CompiledForm,
  FormDefinitionCreateRequest,
  FormDefinitionDetail,
  FormDefinitionSummary,
  FormPreviewResponse,
  SemanticRootResponse,
} from '~/types/forms'
import type { SemanticResourceSubmission } from '~/types/semantic'
import { applyFormDefaults, createSemanticResource } from '~/utils/semantic-form'

definePageMeta({ layout: 'admin', middleware: ['auth', 'admin'] })

const api = useApi()
const localePath = useLocalePath()
const { locale, localeCodes, loadLocaleMessages, t, te } = useI18n()
const loading = ref(true)
const errorMessage = ref('')
const forms = ref<FormDefinitionSummary[]>([])
const semanticRoots = ref<SemanticRootResponse['roots']>([])
const rootsErrorMessage = ref('')
const createOpen = ref(false)
const createPending = ref(false)
const createErrorMessage = ref('')
const createForm = reactive<FormDefinitionCreateRequest>({
  formKey: '',
  name: '',
  targetClassIri: '',
  operation: 'CREATE',
  nodes: [],
})
const previewForm = ref<CompiledForm | null>(null)
const previewRoot = ref<SemanticResourceSubmission | null>(null)
const previewOpen = ref(false)
const previewLoading = ref(false)
const previewLanguage = ref(normalizedLanguage(locale.value))
const previewTarget = ref<FormDefinitionSummary | null>(null)
const previewLanguages = computed(() => [...new Set(localeCodes.value.map(normalizedLanguage))])
const priorityFormKeys = ['program-create', 'program-edit', 'planning', 'planning-revision']

useHead({ title: computed(() => `${t('forms.admin.list.title')} · ${t('common.appName')}`) })

const visibleForms = computed(() =>
  [...forms.value].sort((left, right) => {
    const orderDifference = slotOrder(left.formKey) - slotOrder(right.formKey)
    if (orderDifference) {
      return orderDifference
    }
    return slotTitle(left).localeCompare(slotTitle(right), locale.value)
  }),
)

async function load(): Promise<void> {
  loading.value = true
  errorMessage.value = ''
  rootsErrorMessage.value = ''
  const rootLanguage = normalizedLanguage(locale.value)
  const [formsResult, rootsResult] = await Promise.allSettled([
    api.request<FormDefinitionSummary[]>('/admin/form-definitions'),
    api.request<SemanticRootResponse>(
      `/admin/semantic-model/form-roots?lang=${encodeURIComponent(rootLanguage)}`,
    ),
  ])

  if (formsResult.status === 'fulfilled') {
    forms.value = formsResult.value
  } else {
    errorMessage.value = translatedError(formsResult.reason)
  }

  if (rootsResult.status === 'fulfilled') {
    semanticRoots.value = rootsResult.value.roots
  } else {
    semanticRoots.value = []
    rootsErrorMessage.value = translatedError(rootsResult.reason)
  }
  loading.value = false
}

function openCreate(): void {
  Object.assign(createForm, {
    formKey: '',
    name: '',
    targetClassIri: semanticRoots.value[0]?.iri || '',
    operation: 'CREATE',
    nodes: [],
  })
  createErrorMessage.value = ''
  createOpen.value = true
}

function closeCreate(): void {
  if (!createPending.value) {
    createOpen.value = false
  }
}

async function createDefinition(): Promise<void> {
  createPending.value = true
  createErrorMessage.value = ''
  try {
    const definition = await api.request<FormDefinitionDetail>('/admin/form-definitions', {
      method: 'POST',
      body: {
        ...createForm,
        formKey: createForm.formKey.trim(),
        name: createForm.name.trim(),
        nodes: [],
      },
    })
    createOpen.value = false
    await navigateTo(localePath(`/admin/forms/${encodeURIComponent(definition.formKey)}`))
  } catch (error) {
    createErrorMessage.value = translatedError(error)
  } finally {
    createPending.value = false
  }
}

async function openPreview(form: FormDefinitionSummary): Promise<void> {
  previewTarget.value = form
  previewLanguage.value = normalizedLanguage(locale.value)
  previewOpen.value = true
  await loadPreview()
}

async function loadPreview(): Promise<void> {
  const form = previewTarget.value
  if (!form) {
    return
  }
  previewLoading.value = true
  previewForm.value = null
  try {
    const runtimeLocale = localeCodeForLanguage(previewLanguage.value)
    if (runtimeLocale) {
      await loadLocaleMessages(runtimeLocale)
    }
    const headers = { 'Accept-Language': previewLanguage.value }
    const detail = await api.request<FormDefinitionDetail>(
      `/admin/form-definitions/${encodeURIComponent(form.formKey)}`,
      { headers },
    )
    const response = await api.request<FormPreviewResponse>(
      `/admin/form-definitions/${encodeURIComponent(form.formKey)}/preview`,
      { method: 'POST', headers, body: { nodes: detail.draftVersion.nodes } },
    )
    previewForm.value = response.form
    previewRoot.value = null
    if (response.form) {
      previewRoot.value = applyFormDefaults(
        createSemanticResource(response.form.targetClassIri),
        response.form.nodes,
      )
    }
  } catch (error) {
    errorMessage.value = translatedError(error)
    previewOpen.value = false
  } finally {
    previewLoading.value = false
  }
}

function localeCodeForLanguage(language: string) {
  const requested = normalizedLanguage(language)
  return localeCodes.value.find((code) => normalizedLanguage(code) === requested) || null
}

function normalizedLanguage(value: string): string {
  const normalized = value.trim().toLocaleLowerCase().split(/[-_]/)[0]
  if (normalized) {
    return normalized
  }
  return locale.value.trim().toLocaleLowerCase().split(/[-_]/)[0] || locale.value
}

function languageLabel(language: string): string {
  const key = `forms.builder.inspector.languages.${language}`
  if (te(key)) {
    return t(key)
  }
  return language.toLocaleUpperCase()
}

watch(previewLanguage, () => {
  if (previewOpen.value && previewTarget.value) {
    void loadPreview()
  }
})

function slotTitle(form: FormDefinitionSummary): string {
  const key = `forms.slots.${form.formKey}`
  if (te(key)) {
    return t(key)
  }
  return form.name || semanticLocalName(form.targetClassIri)
}

function slotDescription(form: FormDefinitionSummary): string {
  const key = `forms.slotDescriptions.${form.formKey}`
  if (te(key)) {
    return t(key)
  }
  return t('forms.admin.list.genericDescription', {
    operation: t(`forms.operations.${form.operation}`),
    target: targetClassLabel(form.targetClassIri),
  })
}

function slotIcon(form: FormDefinitionSummary): string {
  if (form.formKey.startsWith('planning')) {
    return 'event_note'
  }
  if (form.formKey === 'program-edit') {
    return 'library_books'
  }
  if (form.operation === 'CREATE') {
    return 'library_add'
  }
  return 'edit_note'
}

function targetClassLabel(iri: string): string {
  return semanticRoots.value.find((root) => root.iri === iri)?.label || semanticLocalName(iri)
}

function semanticLocalName(iri: string): string {
  const parts = iri.split(/[/#:]/).filter(Boolean)
  const localName = parts[parts.length - 1] || iri
  try {
    return decodeURIComponent(localName)
  } catch {
    return localName
  }
}

function activeVersion(form: FormDefinitionSummary): number | null {
  return form.activeVersion?.versionNumber || form.activeVersionNumber || null
}

function hasDraft(form: FormDefinitionSummary): boolean {
  return form.hasDraft ?? Boolean(form.draftVersion)
}

function formatDate(value: string | null | undefined): string {
  if (!value) {
    return t('common.notAvailable')
  }
  return new Intl.DateTimeFormat(locale.value, { dateStyle: 'medium' }).format(new Date(value))
}

function slotOrder(formKey: string): number {
  const order = priorityFormKeys.indexOf(formKey)
  if (order === -1) {
    return priorityFormKeys.length
  }
  return order
}

function translatedError(error: unknown): string {
  const body = (error as { data?: ApiErrorBody }).data
  if (body?.code) {
    const key = `errors.${body.code}`
    if (te(key)) {
      return t(key)
    }
  }
  return t('errors.generic')
}

function publicationLabel(form: FormDefinitionSummary): string {
  if (hasDraft(form)) {
    return t('forms.admin.list.draft')
  }
  return t('forms.admin.list.published')
}

onMounted(load)
</script>

<template>
  <section class="form-definitions-page">
    <header class="admin-topbar">
      <div>
        <span class="eyebrow">{{ $t('forms.admin.list.eyebrow') }}</span>
        <h1>{{ $t('forms.admin.list.title') }}</h1>
        <p>{{ $t('forms.admin.list.description') }}</p>
      </div>
      <div class="admin-topbar-actions">
        <button
          class="primary-btn"
          type="button"
          :disabled="loading"
          @click="openCreate"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            add
          </span>
          {{ $t('forms.admin.create.new') }}
        </button>
      </div>
    </header>

    <article class="academic-guidance form-maker-guidance">
      <span
        class="material-symbols-rounded"
        aria-hidden="true"
      >
        lightbulb
      </span>
      <p>{{ $t('forms.admin.list.guidance') }}</p>
    </article>

    <p
      v-if="errorMessage"
      class="panel-message is-error"
      role="alert"
    >
      {{ errorMessage }}
    </p>
    <div
      v-if="loading"
      class="academic-loading panel"
    >
      <span class="spinner brand" />
      {{ $t('common.loading') }}
    </div>

    <div
      v-else-if="visibleForms.length"
      class="form-definition-grid"
    >
      <article
        v-for="form in visibleForms"
        :key="form.formKey"
        class="form-definition-card panel"
      >
        <header>
          <span
            class="form-definition-icon material-symbols-rounded"
            aria-hidden="true"
          >
            {{ slotIcon(form) }}
          </span>
          <div>
            <span class="eyebrow">
              {{ $t(`forms.operations.${form.operation}`) }}
            </span>
            <h2>{{ slotTitle(form) }}</h2>
          </div>
          <span
            class="academic-state"
            :class="{ draft: hasDraft(form) }"
          >
            {{ publicationLabel(form) }}
          </span>
        </header>
        <p>{{ slotDescription(form) }}</p>
        <dl class="form-definition-meta">
          <div>
            <dt>{{ $t('forms.admin.list.activeVersion') }}</dt>
            <dd>{{ activeVersion(form) || $t('forms.admin.list.noPublishedVersion') }}</dd>
          </div>
          <div>
            <dt>{{ $t('forms.admin.list.lastModified') }}</dt>
            <dd>
              {{
                formatDate(form.draftVersion?.updatedAt || form.updatedAt || form.activeVersion?.publishedAt)
              }}
            </dd>
          </div>
        </dl>
        <footer>
          <button
            class="secondary-btn"
            type="button"
            @click="openPreview(form)"
          >
            <span
              class="material-symbols-rounded"
              aria-hidden="true"
            >
              visibility
            </span>
            {{ $t('forms.admin.list.preview') }}
          </button>
          <NuxtLink
            class="primary-btn"
            :to="localePath(`/admin/forms/${encodeURIComponent(form.formKey)}`)"
          >
            <span
              class="material-symbols-rounded"
              aria-hidden="true"
            >
              edit
            </span>
            {{ $t('forms.admin.list.editDesign') }}
          </NuxtLink>
        </footer>
      </article>
    </div>

    <div
      v-else
      class="academic-empty large panel"
    >
      <span
        class="material-symbols-rounded"
        aria-hidden="true"
      >
        dashboard_customize
      </span>
      <h2>{{ $t('forms.admin.list.emptyTitle') }}</h2>
      <p>{{ $t('forms.admin.list.emptyText') }}</p>
    </div>

    <AppDialog
      :open="createOpen"
      form
      :eyebrow="$t('forms.admin.create.eyebrow')"
      :title="$t('forms.admin.create.title')"
      :description="$t('forms.admin.create.description')"
      :close-disabled="createPending"
      @close="closeCreate"
      @submit="createDefinition"
    >
      <div class="form-definition-create-form">
        <label class="field">
          <span>{{ $t('forms.admin.create.formKey') }}</span>
          <input
            v-model.trim="createForm.formKey"
            class="input"
            required
            maxlength="100"
            :placeholder="$t('forms.admin.create.formKeyPlaceholder')"
          />
          <small>{{ $t('forms.admin.create.formKeyHelp') }}</small>
        </label>
        <label class="field">
          <span>{{ $t('forms.admin.create.name') }}</span>
          <input
            v-model.trim="createForm.name"
            class="input"
            required
            maxlength="160"
            :placeholder="$t('forms.admin.create.namePlaceholder')"
          />
        </label>
        <label class="field full-width">
          <span>{{ $t('forms.admin.create.targetClass') }}</span>
          <select
            v-model="createForm.targetClassIri"
            class="input"
            required
          >
            <option
              disabled
              value=""
            >
              {{ $t('forms.admin.create.selectTarget') }}
            </option>
            <option
              v-for="root in semanticRoots"
              :key="root.iri"
              :value="root.iri"
            >
              {{ root.label || semanticLocalName(root.iri) }}
            </option>
          </select>
        </label>
        <label class="field full-width">
          <span>{{ $t('forms.admin.create.operation') }}</span>
          <select
            v-model="createForm.operation"
            class="input"
            required
          >
            <option value="CREATE">{{ $t('forms.operations.CREATE') }}</option>
            <option value="EDIT">{{ $t('forms.operations.EDIT') }}</option>
          </select>
        </label>
        <p
          v-if="rootsErrorMessage"
          class="form-error full-width"
          role="alert"
        >
          {{ rootsErrorMessage }}
        </p>
        <p
          v-else-if="!semanticRoots.length"
          class="form-error full-width"
          role="alert"
        >
          {{ $t('forms.admin.create.noRoots') }}
        </p>
        <p
          v-if="createErrorMessage"
          class="form-error full-width"
          role="alert"
        >
          {{ createErrorMessage }}
        </p>
      </div>
      <template #footer>
        <button
          class="secondary-btn"
          type="button"
          :disabled="createPending"
          @click="closeCreate"
        >
          {{ $t('common.cancel') }}
        </button>
        <button
          class="primary-btn"
          type="submit"
          :disabled="createPending || !semanticRoots.length"
        >
          <span
            v-if="createPending"
            class="spinner"
          />
          {{ $t('forms.admin.create.submit') }}
        </button>
      </template>
    </AppDialog>

    <AppDialog
      :open="previewOpen"
      class="form-preview-dialog"
      size="wide"
      :eyebrow="$t('forms.builder.preview')"
      :title="$t('forms.admin.list.previewTitle')"
      @close="previewOpen = false"
    >
      <template #header-actions>
        <label class="form-preview-language semantic-field">
          <span class="semantic-field-label">{{ $t('forms.builder.previewLanguage') }}</span>
          <select
            v-model="previewLanguage"
            class="input"
          >
            <option
              v-for="language in previewLanguages"
              :key="language"
              :value="language"
            >
              {{ languageLabel(language) }}
            </option>
          </select>
        </label>
      </template>
      <div class="form-preview-stage">
        <div
          v-if="previewLoading"
          class="academic-loading"
        >
          <span class="spinner brand" />
          {{ $t('common.loading') }}
        </div>
        <FormRenderer
          v-else-if="previewForm && previewRoot"
          v-model="previewRoot"
          :form="previewForm"
          :language="previewLanguage"
          mode="preview"
          :show-actions="false"
        />
      </div>
    </AppDialog>
  </section>
</template>

<style scoped>
.form-definition-create-form {
  display: grid;
  gap: 15px;
  grid-template-columns: 1fr 1fr;
}

.form-definition-create-form .full-width {
  grid-column: 1 / -1;
}

.form-definition-create-form .field small {
  color: var(--muted);
  font-size: 0.75rem;
  font-weight: 650;
  line-height: 1.4;
}

@media (width <= 640px) {
  .form-definition-create-form {
    grid-template-columns: 1fr;
  }

  .form-definition-create-form .full-width {
    grid-column: auto;
  }
}
</style>

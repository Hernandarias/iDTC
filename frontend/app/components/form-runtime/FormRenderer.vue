<script setup lang="ts">
import { FormIssueNavigationKey } from '~/composables/useFormIssueNavigation'
import type {
  CompiledForm,
  CompiledFormNode,
  FormDropPlacement,
  FormIssue,
  FormNode,
  FormNodeType,
  FormRendererMode,
} from '~/types/forms'
import type { SemanticOption, SemanticResourceSubmission } from '~/types/semantic'
import { localizedNodeDescription, localizedNodeTitle } from '~/utils/form-node-localization'
import {
  aggregateReferenceOptions,
  evaluateSemanticCondition,
  recalculateDerivedFormValues,
  removeDanglingAggregateReferences,
  removeInactiveConditionedProperties,
} from '~/utils/semantic-form'
import { formIssueLocation, localizedSubmissionIssue } from '~/utils/semantic-validation'

const props = withDefaults(
  defineProps<{
    form: CompiledForm
    mode?: FormRendererMode
    disabled?: boolean
    busy?: boolean
    submitLabel?: string
    cancelLabel?: string
    editLabel?: string
    editHelp?: string | null
    issues?: FormIssue[]
    selectedNodeKey?: string | null
    showActions?: boolean
    autosaveEnabled?: boolean | null
    externalReferenceCatalog?: SemanticResourceSubmission[]
    externalReferenceOptions?: Record<string, SemanticOption[]>
    language?: string
  }>(),
  {
    mode: 'edit',
    disabled: false,
    busy: false,
    submitLabel: '',
    cancelLabel: '',
    editLabel: '',
    editHelp: '',
    issues: () => [],
    selectedNodeKey: null,
    showActions: true,
    autosaveEnabled: null,
    externalReferenceCatalog: () => [],
    externalReferenceOptions: () => ({}),
    language: '',
  },
)

const emit = defineEmits<{
  submit: []
  cancel: []
  'select-node': [key: string]
  'builder-action': [action: 'up' | 'down' | 'duplicate' | 'remove', key: string]
  'builder-update': [key: string, patch: Partial<FormNode>]
  'drag-node': [key: string]
  'drop-node': [sourceKey: string, targetKey: string, placement: FormDropPlacement]
  'drop-palette': [propertyIri: string, targetKey: string, placement: FormDropPlacement]
  'drop-structure': [
    type: Extract<FormNodeType, 'TAB' | 'SECTION' | 'GROUP'>,
    targetKey: string,
    placement: FormDropPlacement,
  ]
  'context-menu': [key: string, x: number, y: number]
  'update:autosaveEnabled': [value: boolean]
  blur: []
}>()

const model = defineModel<SemanticResourceSubmission>({ required: true })
const formElement = ref<HTMLFormElement | null>(null)
const runtimeId = useId()
const issueNavigation = ref<{ nodeKey: string; resourceIds: string[] } | null>(null)
provide(FormIssueNavigationKey, { runtimeId, request: issueNavigation })
const { locale } = useI18n()
const contentLanguage = computed(() => props.language?.trim() || locale.value)
provideFormContentLanguage(contentLanguage)
const rt = useFormRuntimeTranslation(contentLanguage)
const effectiveIssues = computed(() =>
  props.issues.map((issue) => localizedSubmissionIssue(issue, props.form.nodes, rt)),
)
const tabs = computed(() =>
  props.form.nodes.filter(
    (node) =>
      node.type === 'TAB' &&
      (props.mode === 'builder' ||
        (node.visible !== false && evaluateSemanticCondition(node.condition, model.value))),
  ),
)
const untabbedNodes = computed(() => props.form.nodes.filter((node) => node.type !== 'TAB'))
const activeTabKey = ref(tabs.value[0]?.key || '')
const activeTab = computed(() => tabs.value.find((tab) => tab.key === activeTabKey.value) || tabs.value[0])
const activeTabTitle = computed(() => {
  if (activeTab.value) {
    return localizedNodeTitle(activeTab.value, contentLanguage.value)
  }
  return ''
})
const activeTabDescription = computed(() => {
  if (activeTab.value) {
    return localizedNodeDescription(activeTab.value, contentLanguage.value)
  }
  return ''
})
const effectiveEditHelp = computed(() => {
  if (props.editHelp === null) {
    return ''
  }
  return props.editHelp || rt('forms.runtime.draftHelp')
})
const modeEyebrow = computed(() => {
  if (props.mode === 'read') {
    return rt('forms.runtime.readOnly')
  }
  if (props.mode === 'builder') {
    return rt('forms.runtime.formDesign')
  }
  return props.editLabel || rt('forms.runtime.draft')
})
const autosaveLabel = computed(() => {
  if (props.autosaveEnabled) {
    return rt('forms.runtime.autosaveOn')
  }
  return rt('forms.runtime.autosaveOff')
})
const effectiveReferenceOptions = computed<Record<string, SemanticOption[]>>(() => {
  const dynamic = aggregateReferenceOptions(props.form.nodes, model.value)
  const keys = new Set([...Object.keys(props.externalReferenceOptions), ...Object.keys(dynamic)])
  const merged: Record<string, SemanticOption[]> = {}
  for (const key of keys) {
    const options = new Map<string, SemanticOption>()
    for (const option of dynamic[key] || []) {
      options.set(option.iri || option.value, option)
    }
    for (const option of props.externalReferenceOptions[key] || []) {
      options.set(option.iri || option.value, option)
    }
    merged[key] = [...options.values()]
  }
  return merged
})

provideResourceImportRuntime(
  computed(() => props.form),
  computed(() => props.mode === 'edit' && !props.disabled),
  contentLanguage,
  effectiveReferenceOptions,
  () => model.value.id || null,
)

watch(
  () => tabs.value,
  () => {
    if (!tabs.value.some((tab) => tab.key === activeTabKey.value)) {
      activeTabKey.value = tabs.value[0]?.key || ''
    }
  },
  { deep: true },
)

watch(
  () => props.selectedNodeKey,
  (key) => {
    if (!key) {
      return
    }
    const tab = tabs.value.find((item) => containsNode(item, key))
    if (tab) {
      activeTabKey.value = tab.key
    }
  },
)

watch(
  () => props.issues,
  (issues) => {
    if (props.mode === 'builder') {
      return
    }
    const key = issues.find((issue) => issue.severity === 'VIOLATION' && issue.nodeKey)?.nodeKey
    if (!key) {
      return
    }
    const tab = tabs.value.find((item) => containsNode(item, key))
    if (tab) {
      activeTabKey.value = tab.key
    }
  },
  { deep: true },
)

function updateRoot(value: SemanticResourceSubmission): void {
  const conditioned = removeInactiveConditionedProperties(props.form.nodes, value)
  const cleaned = removeDanglingAggregateReferences(props.form.nodes, conditioned)
  model.value = recalculateDerivedFormValues(cleaned, props.form.nodes)
}

function containsNode(node: CompiledFormNode, key: string): boolean {
  return node.key === key || node.children.some((child) => containsNode(child, key))
}

async function focusIssue(issue?: FormIssue): Promise<boolean> {
  const first = issue || props.issues.find((value) => value.severity === 'VIOLATION')
  if (!first) {
    return false
  }
  const location = formIssueLocation(first, props.form.nodes, model.value)
  if (!location) {
    return false
  }
  const tab = tabs.value.find((item) => containsNode(item, location.nodeKey))
  if (tab) {
    activeTabKey.value = tab.key
  }
  issueNavigation.value = location
  for (let depth = 0; depth <= location.resourceIds.length; depth++) {
    await nextTick()
  }
  const resourceId = location.resourceIds.at(-1)
  const candidates = document.querySelectorAll<HTMLElement>('[data-form-node-key]')
  const target = [...candidates].find((element) => {
    if (element.dataset.formNodeKey !== location.nodeKey) {
      return false
    }
    const runtime = element.closest<HTMLElement>('[data-form-runtime-id]')
    if (runtime?.dataset.formRuntimeId !== runtimeId) {
      return false
    }
    if (
      resourceId &&
      element.closest<HTMLElement>('[data-semantic-resource-id]')?.dataset.semanticResourceId !== resourceId
    ) {
      return false
    }
    return !element.closest('details:not([open])')
  })
  if (!target) {
    return false
  }
  target.scrollIntoView({ behavior: 'smooth', block: 'center' })
  target
    .querySelector<HTMLElement>(
      'input:not([disabled]), select:not([disabled]), textarea:not([disabled]), button:not([disabled])',
    )
    ?.focus()
  return true
}

const activeTabIndex = computed(() => tabs.value.findIndex((tab) => tab.key === activeTab.value?.key))
function handleFocusOut(event: FocusEvent): void {
  const target = event.relatedTarget
  const source = event.target
  if (source instanceof Element && source.closest('[data-tab-navigation]')) {
    return
  }
  if (target instanceof Element && target.closest('[data-tab-navigation]')) {
    return
  }
  emit('blur')
}
async function navigateTab(offset: number): Promise<void> {
  const target = tabs.value[activeTabIndex.value + offset]
  if (!target) {
    return
  }
  activeTabKey.value = target.key
  await nextTick()
  const heading = formElement.value?.querySelector<HTMLElement>('[data-tab-heading]')
  heading?.focus({ preventScroll: true })
  heading?.scrollIntoView({ behavior: 'smooth', block: 'start' })
}

defineExpose({ focusIssue })
</script>

<template>
  <form
    ref="formElement"
    :data-form-runtime-id="runtimeId"
    class="ontology-editor form-runtime"
    :class="[`form-runtime-${mode}`, { 'without-tabs': !tabs.length }]"
    novalidate
    @submit.prevent="emit('submit')"
    @focusout="handleFocusOut"
  >
    <FormTabLayout
      v-if="tabs.length"
      v-model="activeTabKey"
      :tabs="tabs"
      :mode="mode"
      :edit-label="editLabel"
      :selected-node-key="selectedNodeKey"
      @select-node="emit('select-node', $event)"
      @drop-node="(source, target, placement) => emit('drop-node', source, target, placement)"
      @drop-palette="(iri, target, placement) => emit('drop-palette', iri, target, placement)"
      @drop-structure="(type, target, placement) => emit('drop-structure', type, target, placement)"
      @context-menu="(key, x, y) => emit('context-menu', key, x, y)"
    />

    <div class="ontology-editor-body">
      <header
        v-if="activeTab"
        class="ontology-form-head"
      >
        <div>
          <span class="eyebrow">
            {{ modeEyebrow }}
          </span>
          <h2
            tabindex="-1"
            data-tab-heading
          >
            {{ activeTabTitle || rt('forms.runtime.untitledTab') }}
          </h2>
          <p v-if="activeTabDescription"><FormRichText :text="activeTabDescription" /></p>
        </div>
        <button
          v-if="cancelLabel && mode === 'edit'"
          class="secondary-btn"
          type="button"
          @click="emit('cancel')"
        >
          {{ cancelLabel }}
        </button>
      </header>

      <section
        v-if="activeTab"
        :id="`form-panel-${activeTab.key}`"
        class="ontology-form-section"
        role="tabpanel"
        :aria-labelledby="`form-tab-${activeTab.key}`"
      >
        <div class="form-node-grid">
          <FormNodeRenderer
            v-for="node in activeTab.children"
            :key="node.key"
            :node="node"
            :resource="model"
            :root-resource="model"
            :external-reference-catalog="externalReferenceCatalog"
            :external-reference-options="effectiveReferenceOptions"
            :mode="mode"
            :disabled="disabled"
            :issues="effectiveIssues"
            :selected-node-key="selectedNodeKey"
            :can-drop-adjacent="true"
            @update:resource="updateRoot"
            @select-node="emit('select-node', $event)"
            @builder-action="(action, key) => emit('builder-action', action, key)"
            @builder-update="(key, patch) => emit('builder-update', key, patch)"
            @drag-node="emit('drag-node', $event)"
            @drop-node="(source, target, placement) => emit('drop-node', source, target, placement)"
            @drop-palette="(iri, target, placement) => emit('drop-palette', iri, target, placement)"
            @drop-structure="(type, target, placement) => emit('drop-structure', type, target, placement)"
            @context-menu="(key, x, y) => emit('context-menu', key, x, y)"
          />
        </div>
      </section>

      <section
        v-else
        class="ontology-form-section"
      >
        <div class="form-node-grid">
          <FormNodeRenderer
            v-for="node in untabbedNodes"
            :key="node.key"
            :node="node"
            :resource="model"
            :root-resource="model"
            :external-reference-catalog="externalReferenceCatalog"
            :external-reference-options="effectiveReferenceOptions"
            :mode="mode"
            :disabled="disabled"
            :issues="effectiveIssues"
            :selected-node-key="selectedNodeKey"
            :can-drop-adjacent="false"
            @update:resource="updateRoot"
            @select-node="emit('select-node', $event)"
            @builder-action="(action, key) => emit('builder-action', action, key)"
            @builder-update="(key, patch) => emit('builder-update', key, patch)"
            @drag-node="emit('drag-node', $event)"
            @drop-node="(source, target, placement) => emit('drop-node', source, target, placement)"
            @drop-palette="(iri, target, placement) => emit('drop-palette', iri, target, placement)"
            @drop-structure="(type, target, placement) => emit('drop-structure', type, target, placement)"
            @context-menu="(key, x, y) => emit('context-menu', key, x, y)"
          />
        </div>
      </section>

      <nav
        v-if="tabs.length > 1 && (mode === 'edit' || mode === 'read')"
        class="ontology-editor-action-controls ontology-editor-tab-navigation"
        data-tab-navigation
        :aria-label="rt('forms.runtime.tabNavigation')"
      >
        <button
          v-if="activeTabIndex > 0"
          class="secondary-btn"
          type="button"
          @click="navigateTab(-1)"
        >
          {{ rt('forms.runtime.previousTab') }}
        </button>
        <button
          v-if="activeTabIndex < tabs.length - 1"
          class="secondary-btn"
          type="button"
          @click="navigateTab(1)"
        >
          {{ rt('forms.runtime.nextTab') }}
        </button>
      </nav>
      <footer
        v-if="showActions && mode === 'edit' && submitLabel"
        class="ontology-editor-actions"
      >
        <p
          v-if="effectiveEditHelp"
          class="draft-save-note"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            info
          </span>
          {{ effectiveEditHelp }}
        </p>
        <div class="ontology-editor-action-controls">
          <label
            v-if="autosaveEnabled !== null"
            class="form-autosave-toggle"
          >
            <input
              type="checkbox"
              :checked="autosaveEnabled"
              @change="emit('update:autosaveEnabled', ($event.target as HTMLInputElement).checked)"
            />
            <span>
              {{ autosaveLabel }}
              <small v-if="autosaveEnabled">{{ rt('forms.runtime.autosaveTiming') }}</small>
            </span>
          </label>
          <button
            v-if="autosaveEnabled !== true"
            class="primary-btn"
            type="submit"
            :disabled="busy || disabled"
          >
            <span
              v-if="busy"
              class="spinner"
            />
            <span
              v-else
              class="material-symbols-rounded"
              aria-hidden="true"
            >
              save
            </span>
            {{ submitLabel }}
          </button>
        </div>
      </footer>
    </div>
  </form>
</template>

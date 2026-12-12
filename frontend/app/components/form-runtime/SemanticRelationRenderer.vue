<script setup lang="ts">
import type {
  CompiledFormNode,
  FormDropPlacement,
  FormIssue,
  FormNode,
  FormNodeType,
  FormRendererMode,
  FormRenderMode,
} from '~/types/forms'
import type {
  OntologyRecommendation,
  SemanticOption,
  SemanticResourceSubmission,
  SemanticValueSubmission,
} from '~/types/semantic'
import { clonePlain } from '~/utils/clone'
import {
  localizedNodeDescription,
  localizedNodeItemLabel,
  localizedNodeTitle,
} from '~/utils/form-node-localization'
import {
  adaptResourceToOntologyRecommendation,
  applyFormDefaults,
  changeSemanticResourceClass,
  collectSemanticResources,
  createEmbeddedSemanticResource,
  createSemanticResource,
  defaultRelationClassIri,
  embeddedResources,
  inferConcreteClassFromProperties,
  isNodeActiveForResource,
  projectSemanticResource,
  semanticDisplayValue,
  setEmbeddedResources,
} from '~/utils/semantic-form'
import { relationUsesReferenceInput } from '~/utils/semantic-input'

const props = defineProps<{
  node: CompiledFormNode
  resource: SemanticResourceSubmission
  rootResource: SemanticResourceSubmission
  mode: FormRendererMode
  disabled?: boolean
  issues?: FormIssue[]
  selectedNodeKey?: string | null
  externalReferenceCatalog?: SemanticResourceSubmission[]
  externalReferenceOptions?: Record<string, SemanticOption[]>
}>()

const emit = defineEmits<{
  'update:resource': [value: SemanticResourceSubmission]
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
}>()

const modalIndex = ref<number | null>(null)
const removeConfirmationIndex = ref<number | null>(null)
const relationRoot = ref<HTMLElement | null>(null)
const activeAccordionId = ref<string | null>(null)
const collapsedItems = ref<Record<string, boolean>>({})
const issueNavigation = useFormIssueNavigation()
const contentLanguage = useFormContentLanguage()
const rt = useFormRuntimeTranslation()
const importRuntime = useResourceImportRuntime()
const importPending = ref(false)
const importError = ref('')
let disposed = false
onBeforeUnmount(() => {
  disposed = true
})
const importActions = computed(() => {
  if (
    !importRuntime ||
    !importRuntime.editable.value ||
    props.mode !== 'edit' ||
    !editable.value ||
    !canAddItem.value
  ) {
    return []
  }
  return importRuntime.actions.value.filter((action) => action.target.nodeKey === props.node.key)
})

async function importResources(action: (typeof importActions.value)[number]): Promise<void> {
  if (!importRuntime || !editable.value || importPending.value) {
    return
  }
  const version = importRuntime.form.value.formVersionId
  const rootId = importRuntime.rootIdentity()
  const parentId = props.resource.id || null
  const nodeKey = props.node.key
  const isCurrent = () =>
    !disposed &&
    Boolean(importRuntime?.editable.value) &&
    editable.value &&
    importRuntime?.form.value.formVersionId === version &&
    importRuntime.rootIdentity() === rootId &&
    (props.resource.id || null) === parentId &&
    props.node.key === nodeKey
  importPending.value = true
  importError.value = ''
  try {
    const imported = await action.provider.open(
      {
        form: importRuntime.form.value,
        node: props.node,
        language: contentLanguage.value,
        resources: () => items.value,
        referenceOptions: () => importRuntime.referenceOptions.value,
        isCurrent,
      },
      action.target,
    )
    if (!imported?.length) {
      return
    }
    const maxCount = descriptor.value?.maxCount
    if (!isCurrent() || (maxCount != null && items.value.length + imported.length > maxCount)) {
      importError.value = rt('forms.runtime.importTargetChanged')
      return
    }
    const additions = imported.map((resource) => {
      const created = createEmbeddedSemanticResource(resource.classIri)
      created.properties = clonePlain(resource.properties)
      const initialized = applyFormDefaults(created, props.node.children)
      const projected = projectSemanticResource(initialized, props.node.children)
      for (const iri of Object.keys(resource.properties)) {
        if (!projected.properties[iri]?.length) {
          throw new Error('import target changed')
        }
      }
      return initialized
    })
    const firstIndex = items.value.length
    updateEmbedded([...items.value, ...additions])
    const first = additions[0]
    if (first) {
      void focusAddedItem(first, firstIndex)
    }
  } catch {
    importError.value = rt('forms.runtime.importFailed')
  } finally {
    importPending.value = false
  }
}
const descriptor = computed(() => props.node.semantic)
const allowedClassIris = computed(
  () => new Set(descriptor.value?.allowedClasses?.map((option) => option.iri)),
)
const nodeTitle = computed(() => localizedNodeTitle(props.node, contentLanguage.value))
const nodeDescription = computed(() => localizedNodeDescription(props.node, contentLanguage.value))
const nodeItemLabel = computed(
  () => localizedNodeItemLabel(props.node, contentLanguage.value) || descriptor.value?.label || '',
)
const propertyIri = computed(() => props.node.propertyIri || descriptor.value?.iri || '')
const nodeIssues = computed(() =>
  (props.issues || []).filter(
    (issue) =>
      issue.nodeKey === props.node.key || (!issue.nodeKey && issue.propertyIri === propertyIri.value),
  ),
)
const items = computed(() => {
  if (propertyIri.value) {
    return embeddedResources(props.resource, propertyIri.value)
  }
  return []
})
const isReference = computed(() =>
  Boolean(descriptor.value && relationUsesReferenceInput(descriptor.value, props.node.ownership)),
)
const catalogSource = computed(() => {
  const configured = props.node.catalogSource?.trim().toLocaleUpperCase()
  if (configured) {
    return configured
  }
  const semanticSource = descriptor.value?.catalogSource?.trim().toLocaleUpperCase()
  if (semanticSource) {
    return semanticSource
  }
  if (descriptor.value?.options.length) {
    return 'ONTOLOGY'
  }
  return null
})
const editable = computed(
  () =>
    (props.mode === 'edit' || props.mode === 'preview') &&
    !props.disabled &&
    !props.node.readOnly &&
    !descriptor.value?.systemManaged &&
    descriptor.value?.editable !== false,
)
const renderMode = computed<FormRenderMode>(() => {
  const mode = props.node.renderMode?.toLocaleUpperCase()
  if (['INLINE', 'CARDS', 'TABLE', 'ACCORDION', 'MODAL'].includes(mode || '')) {
    return mode as FormRenderMode
  }
  return 'CARDS'
})
const isInlineAutoCreate = computed(() => Boolean(props.node.autoCreate) && renderMode.value === 'INLINE')
const headingTitle = computed(() => {
  if (nodeTitle.value) {
    return nodeTitle.value
  }
  if (props.mode === 'builder' || !isInlineAutoCreate.value) {
    return descriptor.value?.label || ''
  }
  return ''
})
const headingDescription = computed(() => {
  if (nodeDescription.value) {
    return nodeDescription.value
  }
  if (props.mode === 'builder' || !isInlineAutoCreate.value) {
    return descriptor.value?.description || ''
  }
  return ''
})
const showHeading = computed(() => {
  if (props.mode === 'builder' || !isInlineAutoCreate.value || importActions.value.length > 0) {
    return true
  }
  return Boolean(headingTitle.value || headingDescription.value)
})
const displayItems = computed(() => {
  if (items.value.length) {
    return items.value
  }
  if (props.mode === 'builder') {
    return [createSemanticResource(defaultClassIri.value)]
  }
  return []
})
const canAddItem = computed(() => {
  if (props.node.autoCreate && items.value.length) {
    return false
  }
  const maxCount = descriptor.value?.maxCount
  return maxCount === null || maxCount === undefined || items.value.length < maxCount
})
const defaultClassIri = computed(() => defaultRelationClassIri(props.node))
const comparisonMode = computed(
  () => props.node.recommendation?.strategy?.trim().toLocaleUpperCase() === 'ONTOLOGY_SIMILARITY',
)
const showReadType = computed(
  () => props.mode === 'read' && (descriptor.value?.allowedClasses?.length || 0) > 1,
)
function readTypeLabel(item: SemanticResourceSubmission): string {
  return (
    descriptor.value?.allowedClasses?.find((option) => option.iri === item.classIri)?.label ||
    rt('forms.runtime.notDefined')
  )
}
const canChooseClass = computed(() => {
  if ((descriptor.value?.allowedClasses?.length || 0) <= 1 || props.mode === 'read') {
    return false
  }
  if (!props.node.recommendation) {
    return true
  }
  return props.node.recommendation.allowManualOverride !== false
})
const canRemoveItem = computed(() => {
  const minCount = descriptor.value?.minCount || 0
  return !props.node.autoCreate && displayItems.value.length > minCount
})
const tableFields = computed(() =>
  props.node.children.filter(
    (child) =>
      child.type === 'PROPERTY' &&
      (props.mode === 'builder' ||
        (child.visible !== false && displayItems.value.some((item) => isNodeActiveForResource(child, item)))),
  ),
)
const modalItem = computed(() => {
  if (modalIndex.value === null) {
    return null
  }
  return displayItems.value[modalIndex.value] || null
})
function updateTableField(index: number, field: CompiledFormNode, values: SemanticValueSubmission[]): void {
  const item = displayItems.value[index]
  if (!item) {
    return
  }
  const next = clonePlain(item)
  const iri = field.propertyIri || field.semantic?.iri || ''
  if (values.length) {
    next.properties[iri] = values
  } else {
    Reflect.deleteProperty(next.properties, iri)
  }
  updateItemFields(index, next)
}
const itemActionLabel = computed(() => {
  if (props.mode === 'read') {
    return rt('forms.runtime.viewItem')
  }
  return rt('forms.runtime.editItem')
})
const relationItemComponent = computed(() => {
  if (renderMode.value === 'ACCORDION') {
    return 'details'
  }
  return 'article'
})
const referenceOptions = computed<SemanticOption[]>(() => {
  if (catalogSource.value === 'AGGREGATE') {
    const scoped = props.externalReferenceOptions?.[propertyIri.value]
    if (scoped) {
      return scoped
    }
  }
  let direct = descriptor.value?.options || []
  if (catalogSource.value === 'AGGREGATE') {
    direct = []
  }
  const allowed = new Set(
    [
      descriptor.value?.rangeClassIri,
      ...(descriptor.value?.allowedClasses || []).map((item) => item.iri),
    ].filter(Boolean),
  )
  let aggregateResources: SemanticResourceSubmission[] = []
  if (catalogSource.value === 'AGGREGATE' && props.externalReferenceCatalog?.length) {
    aggregateResources = props.externalReferenceCatalog
  } else if (catalogSource.value !== 'ONTOLOGY') {
    aggregateResources = collectSemanticResources(props.rootResource)
  }
  const aggregate = aggregateResources
    .filter((item) => item.id && (allowed.size === 0 || allowed.has(item.classIri)))
    .map((item) => ({
      iri: item.id || undefined,
      value: item.id || '',
      label:
        semanticDisplayValue(item, descriptor.value?.displayPropertyIri) ||
        item.id ||
        descriptor.value?.label ||
        '',
    }))
  return [
    ...direct,
    ...aggregate.filter((item) => !direct.some((option) => (option.iri || option.value) === item.value)),
  ]
})

function accordionOpen(item: SemanticResourceSubmission, index: number): boolean | undefined {
  if (renderMode.value === 'ACCORDION') {
    if (activeAccordionId.value) {
      return item.id === activeAccordionId.value
    }
    return index === 0
  }
  return undefined
}

function itemCollapseKey(item: SemanticResourceSubmission, index: number): string {
  return item.id || `item-${index}`
}

function isItemCollapsed(item: SemanticResourceSubmission, index: number): boolean {
  if (renderMode.value === 'ACCORDION') {
    return false
  }
  if (renderMode.value === 'INLINE' && displayItems.value.length <= 1) {
    return false
  }
  return Boolean(collapsedItems.value[itemCollapseKey(item, index)])
}

function toggleItemCollapsed(item: SemanticResourceSubmission, index: number): void {
  const key = itemCollapseKey(item, index)
  collapsedItems.value = {
    ...collapsedItems.value,
    [key]: !collapsedItems.value[key],
  }
}

function itemCollapseIcon(item: SemanticResourceSubmission, index: number): string {
  if (isItemCollapsed(item, index)) {
    return 'expand_more'
  }
  return 'expand_less'
}

function itemCollapseLabel(item: SemanticResourceSubmission, index: number): string {
  if (isItemCollapsed(item, index)) {
    return rt('forms.runtime.expandSection')
  }
  return rt('forms.runtime.collapseSection')
}

watch(
  () => issueNavigation?.request.value,
  (request) => {
    if (!request) {
      return
    }
    const index = items.value.findIndex((item) => item.id && request.resourceIds.includes(item.id))
    if (index < 0) {
      return
    }
    if (renderMode.value === 'ACCORDION') {
      activeAccordionId.value = items.value[index]?.id || null
    }
    if (renderMode.value === 'MODAL') {
      modalIndex.value = index
    }
  },
  { immediate: true },
)

watch(
  () => issueNavigation?.request.value?.resourceIds,
  (resourceIds) => {
    if (!resourceIds?.length) {
      return
    }
    const index = items.value.findIndex((item) => item.id && resourceIds.includes(item.id))
    if (index < 0) {
      return
    }
    const target = items.value[index]
    if (!target) {
      return
    }
    const key = itemCollapseKey(target, index)
    if (collapsedItems.value[key]) {
      collapsedItems.value = { ...collapsedItems.value, [key]: false }
    }
  },
  { immediate: true },
)

function updateReference(values: SemanticValueSubmission[]): void {
  updateProperty(values)
}

function addItem(): void {
  if (!editable.value || !canAddItem.value) {
    return
  }
  const item = applyFormDefaults(createEmbeddedSemanticResource(defaultClassIri.value), props.node.children)
  const next = [...items.value, item]
  updateEmbedded(next)
  void focusAddedItem(item, next.length - 1)
}

async function focusAddedItem(item: SemanticResourceSubmission, index: number): Promise<void> {
  if (renderMode.value === 'ACCORDION') {
    activeAccordionId.value = item.id || null
  }
  if (renderMode.value === 'MODAL') {
    modalIndex.value = index
  }
  await nextTick()
  await new Promise<void>((resolve) => requestAnimationFrame(() => resolve()))
  const candidates = document.querySelectorAll<HTMLElement>('[data-semantic-resource-id]')
  const matches = [...candidates].filter((element) => element.dataset.semanticResourceId === item.id)
  let target = matches[0]
  if (renderMode.value === 'MODAL') {
    target = matches[matches.length - 1]
  }
  if (!target) {
    target = relationRoot.value || undefined
  }
  target?.scrollIntoView({ behavior: 'smooth', block: 'center' })
  target
    ?.querySelector<HTMLElement>(
      'input:not([disabled]), select:not([disabled]), textarea:not([disabled]), button:not([disabled])',
    )
    ?.focus()
}

function requestRemoveItem(index: number): void {
  if (!editable.value) {
    return
  }
  removeConfirmationIndex.value = index
}

function removeItem(index: number): void {
  if (!editable.value) {
    return
  }
  const next = items.value.filter((_, itemIndex) => itemIndex !== index)
  updateEmbedded(next)
  if (modalIndex.value === index) {
    modalIndex.value = null
  }
  removeConfirmationIndex.value = null
}

function confirmRemoveItem(): void {
  if (removeConfirmationIndex.value === null) {
    return
  }
  removeItem(removeConfirmationIndex.value)
}

function updateItem(index: number, value: SemanticResourceSubmission): void {
  const next = [...items.value]
  if (next[index]) {
    next[index] = value
  } else {
    next.push(value)
  }
  updateEmbedded(next)
}

function updateItemFields(index: number, value: SemanticResourceSubmission): void {
  const allowedClasses = descriptor.value?.allowedClasses || []
  const isAllowedConcrete = allowedClasses.some((option) => option.iri === value.classIri)
  const isRangeClass = !value.classIri || value.classIri === descriptor.value?.rangeClassIri
  if (!comparisonMode.value && (isRangeClass || !isAllowedConcrete)) {
    const inferred = inferConcreteClassFromProperties(value, props.node.children)
    if (inferred && allowedClasses.some((option) => option.iri === inferred)) {
      value.classIri = inferred
    }
  }
  updateItem(index, value)
}

function resetRecommendation(index: number): void {
  const current = displayItems.value[index]
  const baseClassIri = descriptor.value?.rangeClassIri
  if (!current || !baseClassIri || current.classIri === baseClassIri) {
    return
  }
  updateItem(index, {
    ...current,
    classIri: baseClassIri,
    properties: clonePlain(current.properties),
  })
}

function changeClass(index: number, event: Event): void {
  if (!editable.value) {
    return
  }
  const current = displayItems.value[index]
  if (!current) {
    return
  }
  const requestedClassIri = (event.target as HTMLSelectElement).value
  if (!descriptor.value?.allowedClasses?.some((option) => option.iri === requestedClassIri)) {
    return
  }
  const next = changeSemanticResourceClass(current, requestedClassIri, props.node.children)
  updateItem(index, next)
}

function applyRecommendation(index: number, candidate: OntologyRecommendation): void {
  if (!editable.value) {
    return
  }
  const current = displayItems.value[index]
  if (!current) {
    return
  }
  const next = adaptResourceToOntologyRecommendation(current, candidate, props.node.children)
  updateItem(index, next)
}

function updateEmbedded(values: SemanticResourceSubmission[]): void {
  const next = clonePlain(props.resource)
  setEmbeddedResources(next, propertyIri.value, values)
  emit('update:resource', next)
}

function updateProperty(values: SemanticValueSubmission[]): void {
  const next = clonePlain(props.resource)
  if (values.length) {
    next.properties[propertyIri.value] = values
  } else {
    Reflect.deleteProperty(next.properties, propertyIri.value)
  }
  emit('update:resource', next)
}

function summary(item: SemanticResourceSubmission, index: number): string {
  return (
    semanticDisplayValue(item, descriptor.value?.displayPropertyIri) ||
    `${nodeItemLabel.value} ${index + 1}`.trim()
  )
}
</script>

<template>
  <SemanticFieldRenderer
    v-if="isReference"
    :node="node"
    :model-value="resource.properties[propertyIri] || []"
    :mode="mode"
    :disabled="disabled"
    :issues="issues"
    :options="referenceOptions"
    @update:model-value="updateReference"
  />

  <div
    v-else
    ref="relationRoot"
    class="semantic-relation"
    :class="[
      `relation-mode-${renderMode.toLocaleLowerCase()}`,
      { 'form-field-invalid': nodeIssues.some((issue) => issue.severity === 'VIOLATION') },
    ]"
  >
    <div
      v-if="showHeading"
      class="ontology-subsection-head relation-heading"
    >
      <div>
        <h3 v-if="headingTitle">{{ headingTitle }}</h3>
        <p v-if="headingDescription">
          <FormRichText :text="headingDescription" />
        </p>
      </div>
      <div
        v-if="(editable && !disabled && canAddItem) || importActions.length"
        class="inline-actions relation-heading-actions"
      >
        <button
          v-if="editable && !disabled && canAddItem"
          class="secondary-btn compact"
          type="button"
          @click="addItem"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            add
          </span>
          {{ rt('forms.runtime.addRelation', { label: nodeItemLabel }) }}
        </button>
        <button
          v-for="action in importActions"
          :key="action.provider.id"
          class="secondary-btn compact"
          type="button"
          :disabled="importPending"
          @click="importResources(action)"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            library_add
          </span>
          {{ rt(action.provider.labelKey) }}
        </button>
      </div>
    </div>

    <p
      v-if="importError"
      class="form-field-issues"
      role="alert"
    >
      {{ importError }}
    </p>

    <ul
      v-if="nodeIssues.length"
      class="form-field-issues"
      role="alert"
    >
      <li
        v-for="issue in nodeIssues"
        :key="`${issue.code}-${issue.message}`"
      >
        {{ issue.message }}
      </li>
    </ul>

    <div
      v-if="node.recommendation && (renderMode === 'TABLE' || renderMode === 'MODAL')"
      class="relation-recommendation-list"
    >
      <OntologyRecommendationPanel
        v-for="(item, index) in displayItems"
        :key="`recommendation-${item.id || index}`"
        :node="node"
        :resource="item"
        :recommendation="node.recommendation"
        :editable="editable"
        @apply="(candidate) => applyRecommendation(index, candidate)"
        @reset="resetRecommendation(index)"
      />
    </div>

    <div
      v-if="!displayItems.length"
      class="empty-ontology-state relation-empty"
    >
      <span
        class="material-symbols-rounded"
        aria-hidden="true"
      >
        account_tree
      </span>
      <h4>{{ rt('forms.runtime.emptyRelationTitle', { label: nodeItemLabel }) }}</h4>
      <p>{{ rt('forms.runtime.emptyRelationText') }}</p>
    </div>

    <div
      v-else-if="renderMode === 'TABLE'"
      class="relation-table-scroll"
    >
      <table class="relation-table">
        <thead>
          <tr>
            <th v-if="showReadType">{{ rt('forms.runtime.itemType') }}</th>
            <th
              v-for="field in tableFields"
              :key="field.key"
            >
              {{ field.semantic?.label || field.title }}
            </th>
            <th v-if="editable && !disabled && canRemoveItem">
              <span class="sr-only">{{ rt('common.actions') }}</span>
            </th>
          </tr>
        </thead>
        <tbody>
          <tr
            v-for="(item, index) in displayItems"
            :key="item.id || index"
            :data-semantic-resource-id="item.id || undefined"
          >
            <td
              v-if="showReadType"
              :data-label="rt('forms.runtime.itemType')"
            >
              {{ readTypeLabel(item) }}
            </td>
            <td
              v-for="field in tableFields"
              :key="field.key"
              :data-label="field.semantic?.label || field.title"
            >
              <SemanticFieldRenderer
                v-if="mode === 'builder' || isNodeActiveForResource(field, item)"
                :node="field"
                :model-value="item.properties[field.propertyIri || ''] || []"
                :mode="mode"
                :disabled="disabled"
                :issues="issues"
                @update:model-value="(values) => updateTableField(index, field, values)"
              />
            </td>
            <td
              v-if="editable && !disabled && canRemoveItem"
              class="relation-table-actions"
            >
              <button
                class="icon-btn danger-text"
                type="button"
                :aria-label="rt('forms.runtime.removeRelation', { label: nodeItemLabel })"
                @click="requestRemoveItem(index)"
              >
                <span
                  class="material-symbols-rounded"
                  aria-hidden="true"
                >
                  delete
                </span>
              </button>
            </td>
          </tr>
        </tbody>
      </table>
    </div>

    <div
      v-else-if="renderMode === 'MODAL'"
      class="relation-modal-list"
    >
      <article
        v-for="(item, index) in displayItems"
        :key="item.id || index"
        class="relation-summary-card"
        :data-semantic-resource-id="item.id || undefined"
      >
        <span class="content-index">{{ index + 1 }}</span>
        <strong :title="summary(item, index)">{{ summary(item, index) }}</strong>
        <button
          class="secondary-btn compact"
          type="button"
          data-open-semantic-resource
          @click="modalIndex = index"
        >
          {{ itemActionLabel }}
        </button>
        <button
          v-if="editable && !disabled && canRemoveItem"
          class="icon-btn danger-text"
          type="button"
          :aria-label="rt('forms.runtime.removeRelation', { label: nodeItemLabel })"
          @click="requestRemoveItem(index)"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            delete
          </span>
        </button>
      </article>
    </div>

    <div
      v-else
      class="relation-item-list"
    >
      <component
        :is="relationItemComponent"
        v-for="(item, index) in displayItems"
        :key="item.id || index"
        class="relation-item-card"
        :data-semantic-resource-id="item.id || undefined"
        :open="accordionOpen(item, index)"
      >
        <summary
          v-if="renderMode === 'ACCORDION'"
          class="relation-item-header"
        >
          <span class="content-index">{{ index + 1 }}</span>
          <strong :title="summary(item, index)">{{ summary(item, index) }}</strong>
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            expand_more
          </span>
        </summary>
        <header
          v-else-if="renderMode !== 'INLINE' || displayItems.length > 1"
          class="relation-item-header"
        >
          <div>
            <span class="content-index">{{ index + 1 }}</span>
            <strong :title="summary(item, index)">{{ summary(item, index) }}</strong>
          </div>
          <div class="relation-item-header-actions">
            <button
              class="icon-btn"
              type="button"
              :aria-expanded="!isItemCollapsed(item, index)"
              :aria-label="itemCollapseLabel(item, index)"
              :title="itemCollapseLabel(item, index)"
              @click="toggleItemCollapsed(item, index)"
            >
              <span
                class="material-symbols-rounded"
                aria-hidden="true"
              >
                {{ itemCollapseIcon(item, index) }}
              </span>
            </button>
            <button
              v-if="editable && !disabled && canRemoveItem"
              class="icon-btn danger-text"
              type="button"
              :aria-label="rt('forms.runtime.removeRelation', { label: nodeItemLabel })"
              @click="requestRemoveItem(index)"
            >
              <span
                class="material-symbols-rounded"
                aria-hidden="true"
              >
                delete
              </span>
            </button>
          </div>
        </header>
        <div
          v-show="!isItemCollapsed(item, index)"
          class="relation-item-body"
        >
          <div
            v-if="showReadType"
            class="semantic-field"
          >
            <span class="semantic-field-label">{{ rt('forms.runtime.itemType') }}</span>
            <p class="form-value-read">{{ readTypeLabel(item) }}</p>
          </div>
          <label
            v-if="canChooseClass && !node.recommendation"
            class="semantic-field"
          >
            <span class="semantic-field-label">{{ nodeItemLabel || rt('forms.runtime.itemType') }}</span>
            <select
              class="input"
              :value="item.classIri"
              :disabled="!editable || mode === 'builder'"
              @change="changeClass(index, $event)"
            >
              <option
                v-if="descriptor?.rangeClassIri && !allowedClassIris.has(item.classIri)"
                :value="descriptor?.rangeClassIri"
              >
                {{ rt('forms.runtime.recommendation.notSelected') }}
              </option>
              <option
                v-for="option in descriptor?.allowedClasses"
                :key="option.iri"
                :value="option.iri"
              >
                {{ option.label }}
              </option>
            </select>
          </label>
          <div class="form-node-grid">
            <FormNodeRenderer
              v-for="child in node.children"
              :key="child.key"
              :node="child"
              :resource="item"
              :root-resource="rootResource"
              :external-reference-catalog="externalReferenceCatalog"
              :external-reference-options="externalReferenceOptions"
              :mode="mode"
              :disabled="disabled"
              :issues="issues"
              :selected-node-key="selectedNodeKey"
              :can-drop-adjacent="true"
              @update:resource="updateItemFields(index, $event)"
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
          <label
            v-if="canChooseClass && node.recommendation"
            class="semantic-field recommendation-manual-choice"
          >
            <span class="semantic-field-label">{{ rt('forms.runtime.recommendation.manualLabel') }}</span>
            <select
              class="input"
              :value="item.classIri"
              :disabled="!editable || mode === 'builder'"
              @change="changeClass(index, $event)"
            >
              <option :value="descriptor?.rangeClassIri || ''">
                {{ rt('forms.runtime.recommendation.notSelected') }}
              </option>
              <option
                v-for="option in descriptor?.allowedClasses"
                :key="option.iri"
                :value="option.iri"
              >
                {{ option.label }}
              </option>
            </select>
          </label>
          <OntologyRecommendationPanel
            v-if="node.recommendation"
            :node="node"
            :resource="item"
            :recommendation="node.recommendation"
            :editable="editable"
            @apply="(candidate) => applyRecommendation(index, candidate)"
            @reset="resetRecommendation(index)"
          />
        </div>
      </component>
    </div>

    <AppDialog
      :open="removeConfirmationIndex !== null"
      variant="confirmation"
      size="small"
      tone="danger"
      icon="delete"
      :title="rt('forms.runtime.removeItemTitle')"
      :description="rt('forms.runtime.removeItemText')"
      @close="removeConfirmationIndex = null"
    >
      <template #footer>
        <button
          class="secondary-btn"
          type="button"
          @click="removeConfirmationIndex = null"
        >
          {{ rt('common.cancel') }}
        </button>
        <button
          class="danger-btn"
          type="button"
          @click="confirmRemoveItem"
        >
          {{ rt('forms.runtime.removeItemConfirm') }}
        </button>
      </template>
    </AppDialog>

    <AppDialog
      v-if="modalIndex !== null && modalItem"
      :open="true"
      size="large"
      :eyebrow="descriptor?.label"
      :title="summary(modalItem, modalIndex)"
      :data-semantic-resource-id="modalItem.id || undefined"
      :data-form-runtime-id="issueNavigation?.runtimeId"
      @close="modalIndex = null"
    >
      <div
        v-if="showReadType"
        class="semantic-field"
      >
        <span class="semantic-field-label">{{ rt('forms.runtime.itemType') }}</span>
        <p class="form-value-read">{{ readTypeLabel(modalItem) }}</p>
      </div>
      <div class="form-node-grid">
        <FormNodeRenderer
          v-for="child in node.children"
          :key="child.key"
          :node="child"
          :resource="modalItem"
          :root-resource="rootResource"
          :external-reference-catalog="externalReferenceCatalog"
          :external-reference-options="externalReferenceOptions"
          :mode="mode"
          :disabled="disabled"
          :issues="issues"
          :selected-node-key="selectedNodeKey"
          :can-drop-adjacent="false"
          @update:resource="updateItemFields(modalIndex, $event)"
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
      <template #footer>
        <button
          class="primary-btn"
          type="button"
          @click="modalIndex = null"
        >
          {{ rt('common.close') }}
        </button>
      </template>
    </AppDialog>
  </div>
</template>

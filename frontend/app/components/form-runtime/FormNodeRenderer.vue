<script setup lang="ts">
import type {
  CompiledFormNode,
  FormDropPlacement,
  FormIssue,
  FormNode,
  FormNodeType,
  FormRendererMode,
} from '~/types/forms'
import type { SemanticOption, SemanticResourceSubmission, SemanticValueSubmission } from '~/types/semantic'
import { clonePlain } from '~/utils/clone'
import type { FormBuilderDragItem } from '~/utils/form-builder-drag'
import {
  announceFormBuilderDragEnd,
  announceFormBuilderDragStart,
  dragItemFromTransfer,
  FormBuilderDragContext,
  isContainerDragTarget,
  isSameOrDescendantOfDraggedNode,
} from '~/utils/form-builder-drag'
import { containsRequiredSemanticNode } from '~/utils/form-tree'
import { evaluateSemanticCondition } from '~/utils/semantic-form'
import { relationUsesReferenceInput } from '~/utils/semantic-input'

const props = defineProps<{
  node: CompiledFormNode
  resource: SemanticResourceSubmission
  rootResource: SemanticResourceSubmission
  mode: FormRendererMode
  disabled?: boolean
  issues?: FormIssue[]
  selectedNodeKey?: string | null
  canDropAdjacent?: boolean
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

const dropPlacement = ref<FormDropPlacement | null>(null)
const rootElement = ref<HTMLElement | null>(null)
const activeDrag = inject(FormBuilderDragContext, ref<FormBuilderDragItem | null>(null))
const { t } = useI18n()
const visibleByCondition = computed(
  () =>
    evaluateSemanticCondition(props.node.condition, props.resource) &&
    (!props.node.semantic?.applicableClassIris?.length ||
      props.node.semantic.applicableClassIris.includes(props.resource.classIri) ||
      props.resource.classIri === props.node.contextClassIri),
)
const visible = computed(() => props.node.visible !== false && visibleByCondition.value)
const hiddenFromTeacherRuntime = computed(
  () =>
    Boolean(props.node.managedBySystem) && props.node.hiddenWhenManaged !== false && props.mode !== 'builder',
)
const hiddenManagedInBuilder = computed(
  () =>
    Boolean(props.node.managedBySystem) && props.node.hiddenWhenManaged !== false && props.mode === 'builder',
)
const propertyIri = computed(() => props.node.propertyIri || props.node.semantic?.iri || '')
const values = computed(() => props.resource.properties[propertyIri.value] || [])
const nodeStyle = computed(() => ({
  '--form-span-desktop': String(props.node.layout.desktop),
  '--form-span-tablet': String(props.node.layout.tablet),
  '--form-span-mobile': String(props.node.layout.mobile),
}))
const canReceiveActiveDrag = computed(() => canReceiveDrop(activeDrag.value, rootElement.value))
const canReceiveInsideActiveDrag = computed(
  () => canReceiveActiveDrag.value && canContainDraggedItem(activeDrag.value),
)
const dropHint = computed(() => {
  if (canReceiveInsideActiveDrag.value) {
    return t('forms.builder.canvas.dropInside')
  }
  return t('forms.builder.canvas.dropBetween')
})
const dropHintAttribute = computed(() => {
  if (canReceiveActiveDrag.value) {
    return dropHint.value
  }
  return undefined
})
const removalLocked = computed(() => containsRequiredSemanticNode(props.node))
const removalLabel = computed(() => {
  if (removalLocked.value) {
    return t('forms.builder.requiredRemovalLocked')
  }
  return t('forms.builder.remove')
})
const duplicationLabel = computed(() => {
  if (removalLocked.value) {
    return t('forms.builder.requiredDuplicateLocked')
  }
  return t('forms.builder.duplicate')
})

watch(
  visibleByCondition,
  (isVisible, wasVisible) => {
    if (!isVisible || wasVisible === true || props.node.type !== 'PROPERTY') {
      return
    }
    if (
      props.node.managedBySystem ||
      props.node.defaultValue === null ||
      props.node.defaultValue === undefined
    ) {
      return
    }
    if (!propertyIri.value || values.value.length) {
      return
    }
    updateValues([{ kind: 'LITERAL', literal: clonePlain(props.node.defaultValue) }])
  },
  { immediate: true },
)

function requestRemoval(): void {
  emit('builder-action', 'remove', props.node.key)
}

function clearDropPlacement(): void {
  dropPlacement.value = null
}

onMounted(() => {
  window.addEventListener('dragend', clearDropPlacement)
  window.addEventListener('drop', clearDropPlacement)
  window.addEventListener('blur', clearDropPlacement)
})

onBeforeUnmount(() => {
  window.removeEventListener('dragend', clearDropPlacement)
  window.removeEventListener('drop', clearDropPlacement)
  window.removeEventListener('blur', clearDropPlacement)
})

function updateValues(nextValues: SemanticValueSubmission[]): void {
  const next = clonePlain(props.resource)
  if (nextValues.length) {
    next.properties[propertyIri.value] = nextValues
  } else {
    Reflect.deleteProperty(next.properties, propertyIri.value)
  }
  emit('update:resource', next)
}

function updateResource(value: SemanticResourceSubmission): void {
  emit('update:resource', value)
}

function selectNode(): void {
  if (props.mode === 'builder') {
    emit('select-node', props.node.key)
  }
}

function dragStart(event: DragEvent): void {
  if (props.mode !== 'builder') {
    return
  }
  event.dataTransfer?.setData('text/form-node-key', props.node.key)
  event.dataTransfer?.setData(`application/x-idtc-${props.node.type.toLocaleLowerCase()}`, props.node.type)
  if (event.dataTransfer) {
    event.dataTransfer.effectAllowed = 'move'
  }
  announceFormBuilderDragStart({
    kind: 'node',
    nodeKey: props.node.key,
    nodeType: props.node.type,
  })
  emit('select-node', props.node.key)
  emit('drag-node', props.node.key)
}

function dragOver(event: DragEvent): void {
  if (props.mode !== 'builder') {
    return
  }
  const item = activeDrag.value || dragItemFromTransfer(event.dataTransfer)
  if (!canReceiveDrop(item, event.currentTarget as HTMLElement)) {
    clearDropPlacement()
    return
  }
  event.preventDefault()
  event.stopPropagation()
  if (event.dataTransfer) {
    event.dataTransfer.dropEffect = 'copy'
    if (item?.kind === 'node') {
      event.dataTransfer.dropEffect = 'move'
    }
  }

  const element = event.currentTarget as HTMLElement
  const bounds = element.getBoundingClientRect()
  let ratio = 0.5
  if (bounds.height) {
    ratio = (event.clientY - bounds.top) / bounds.height
  }
  const canDropInside = canContainDraggedItem(item)
  if (!allowsAdjacentDrop() && canDropInside) {
    dropPlacement.value = 'inside'
    return
  }
  if (ratio < 0.34) {
    dropPlacement.value = 'before'
    return
  }
  if (ratio > 0.66) {
    dropPlacement.value = 'after'
    return
  }
  if (canDropInside) {
    dropPlacement.value = 'inside'
    return
  }
  dropPlacement.value = 'after'
  if (ratio < 0.5) {
    dropPlacement.value = 'before'
  }
}

function dragLeave(event: DragEvent): void {
  const element = event.currentTarget as HTMLElement
  if (event.relatedTarget instanceof Node && element.contains(event.relatedTarget)) {
    return
  }
  dropPlacement.value = null
}

function drop(event: DragEvent): void {
  if (props.mode !== 'builder') {
    return
  }
  const item = activeDrag.value || dragItemFromTransfer(event.dataTransfer)
  if (!canReceiveDrop(item, event.currentTarget as HTMLElement)) {
    return
  }
  event.preventDefault()
  event.stopPropagation()
  const placement = dropPlacement.value || 'after'
  dropPlacement.value = null
  if (placement !== 'inside' && !allowsAdjacentDrop()) {
    return
  }
  if (item?.kind === 'node' && item.nodeKey !== props.node.key) {
    emit('drop-node', item.nodeKey, props.node.key, placement)
    announceFormBuilderDragEnd()
    return
  }
  if (item?.kind === 'property') {
    emit('drop-palette', item.propertyIri, props.node.key, placement)
    announceFormBuilderDragEnd()
    return
  }
  if (item?.kind === 'structure') {
    if (item.nodeType === 'TAB') {
      return
    }
    emit('drop-structure', item.nodeType, props.node.key, placement)
    announceFormBuilderDragEnd()
  }
}

function canReceiveDrop(item: FormBuilderDragItem | null, target: HTMLElement | null): boolean {
  if (!item || props.mode !== 'builder') {
    return false
  }
  if (item.kind === 'structure' && item.nodeType === 'TAB') {
    return false
  }
  if (item.kind === 'node') {
    if (item.nodeKey === props.node.key) {
      return false
    }
    if (item.nodeType === 'TAB') {
      return false
    }
    if (isSameOrDescendantOfDraggedNode(target, item)) {
      return false
    }
  }
  return canContainDraggedItem(item) || canPlaceDraggedItemAdjacent(item)
}

function allowsAdjacentDrop(): boolean {
  return props.canDropAdjacent !== false
}

function canPlaceDraggedItemAdjacent(item: FormBuilderDragItem | null): boolean {
  if (!allowsAdjacentDrop()) {
    return false
  }
  if (item?.kind === 'structure' && item.nodeType === 'TAB') {
    return false
  }
  if (item?.kind === 'node' && item.nodeType === 'TAB') {
    return false
  }
  if (item?.kind !== 'property' || !item.applicableClassIris?.length) {
    return true
  }
  const contextClassIri = props.node.contextClassIri
  return !contextClassIri || item.applicableClassIris.includes(contextClassIri)
}

function canContainDraggedItem(item: FormBuilderDragItem | null): boolean {
  if (!isContainerDragTarget(props.node.type)) {
    return false
  }
  //una referencia de catálogo es una hoja y no puede contener campos
  if (props.node.type !== 'RELATION') {
    return true
  }
  if (!props.node.semantic) {
    return props.node.ownership !== 'REFERENCE'
  }
  if (relationUsesReferenceInput(props.node.semantic, props.node.ownership)) {
    return false
  }
  if (item?.kind === 'property' && item.applicableClassIris?.length) {
    const targetClassIri = props.node.semantic.rangeClassIri
    if (targetClassIri && !item.applicableClassIris.includes(targetClassIri)) {
      return false
    }
  }
  return true
}

function updateCollapsed(collapsed: boolean): void {
  if (props.mode !== 'builder') {
    return
  }
  emit('select-node', props.node.key)
  emit('builder-update', props.node.key, {
    collapsible: true,
    initiallyCollapsed: collapsed,
  })
}

function openContextMenu(event: MouseEvent): void {
  if (props.mode !== 'builder') {
    return
  }
  event.preventDefault()
  event.stopPropagation()
  emit('select-node', props.node.key)
  emit('context-menu', props.node.key, event.clientX, event.clientY)
}
</script>

<template>
  <div
    v-if="(visible && !hiddenFromTeacherRuntime) || mode === 'builder'"
    ref="rootElement"
    class="form-node"
    :class="[
      `form-node-${node.type.toLocaleLowerCase()}`,
      {
        'is-selected': mode === 'builder' && selectedNodeKey === node.key,
        'is-condition-hidden': !visible,
        'is-form-hidden': props.node.visible === false,
        'is-runtime-hidden': hiddenManagedInBuilder,
        'is-system-managed': node.managedBySystem,
        'is-drop-eligible': canReceiveActiveDrag,
        'is-drop-inside-eligible': canReceiveInsideActiveDrag,
        [`is-drop-${dropPlacement}`]: Boolean(dropPlacement),
      },
    ]"
    :style="nodeStyle"
    :data-form-node-key="node.key"
    :data-drop-hint="dropHintAttribute"
    tabindex="-1"
    @click.stop="selectNode"
    @contextmenu="openContextMenu"
    @dragover="dragOver"
    @dragleave="dragLeave"
    @drop.stop="drop"
  >
    <div
      v-if="mode === 'builder'"
      class="form-builder-node-tools"
    >
      <button
        type="button"
        :title="$t('forms.builder.moveUp')"
        :aria-label="$t('forms.builder.moveUp')"
        @click.stop="emit('builder-action', 'up', node.key)"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          arrow_upward
        </span>
      </button>
      <button
        type="button"
        :title="$t('forms.builder.moveDown')"
        :aria-label="$t('forms.builder.moveDown')"
        @click.stop="emit('builder-action', 'down', node.key)"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          arrow_downward
        </span>
      </button>
      <button
        type="button"
        :disabled="removalLocked"
        :title="duplicationLabel"
        :aria-label="duplicationLabel"
        @click.stop="emit('builder-action', 'duplicate', node.key)"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          content_copy
        </span>
      </button>
      <span
        class="material-symbols-rounded form-builder-grip"
        role="button"
        tabindex="0"
        :title="$t('forms.builder.drag')"
        :aria-label="$t('forms.builder.drag')"
        draggable="true"
        @dragstart.stop="dragStart"
        @dragend="announceFormBuilderDragEnd"
      >
        drag_indicator
      </span>
      <button
        class="danger"
        type="button"
        :disabled="removalLocked"
        :title="removalLabel"
        :aria-label="removalLabel"
        @click.stop="requestRemoval"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          delete
        </span>
      </button>
    </div>

    <SemanticFieldRenderer
      v-if="node.type === 'PROPERTY'"
      :node="node"
      :model-value="values"
      :mode="mode"
      :disabled="disabled || mode === 'builder'"
      :issues="issues"
      @update:model-value="updateValues"
    />

    <SemanticRelationRenderer
      v-else-if="node.type === 'RELATION'"
      :node="node"
      :resource="resource"
      :root-resource="rootResource"
      :external-reference-catalog="externalReferenceCatalog"
      :external-reference-options="externalReferenceOptions"
      :mode="mode"
      :disabled="disabled || mode === 'builder'"
      :issues="issues"
      :selected-node-key="selectedNodeKey"
      @update:resource="updateResource"
      @select-node="emit('select-node', $event)"
      @builder-action="(action, key) => emit('builder-action', action, key)"
      @builder-update="(key, patch) => emit('builder-update', key, patch)"
      @drag-node="emit('drag-node', $event)"
      @drop-node="(source, target, placement) => emit('drop-node', source, target, placement)"
      @drop-palette="(iri, target, placement) => emit('drop-palette', iri, target, placement)"
      @drop-structure="(type, target, placement) => emit('drop-structure', type, target, placement)"
      @context-menu="(key, x, y) => emit('context-menu', key, x, y)"
    />

    <FormSection
      v-else-if="node.type === 'SECTION' || node.type === 'GROUP'"
      :node="node"
      :mode="mode"
      @toggle-collapse="updateCollapsed"
    >
      <div class="form-node-grid">
        <FormNodeRenderer
          v-for="child in node.children"
          :key="child.key"
          :node="child"
          :resource="resource"
          :root-resource="rootResource"
          :external-reference-catalog="externalReferenceCatalog"
          :external-reference-options="externalReferenceOptions"
          :mode="mode"
          :disabled="disabled"
          :issues="issues"
          :selected-node-key="selectedNodeKey"
          :can-drop-adjacent="true"
          @update:resource="updateResource"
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
    </FormSection>

    <div
      v-else
      class="form-node-grid"
    >
      <FormNodeRenderer
        v-for="child in node.children"
        :key="child.key"
        :node="child"
        :resource="resource"
        :root-resource="rootResource"
        :external-reference-catalog="externalReferenceCatalog"
        :external-reference-options="externalReferenceOptions"
        :mode="mode"
        :disabled="disabled"
        :issues="issues"
        :selected-node-key="selectedNodeKey"
        :can-drop-adjacent="true"
        @update:resource="updateResource"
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
  </div>
</template>

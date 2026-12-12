<script setup lang="ts">
import type { CompiledFormNode, FormDropPlacement, FormNodeType, FormRendererMode } from '~/types/forms'
import type { FormBuilderDragItem } from '~/utils/form-builder-drag'
import {
  announceFormBuilderDragEnd,
  announceFormBuilderDragStart,
  dragItemFromTransfer,
  FormBuilderDragContext,
} from '~/utils/form-builder-drag'
import { localizedNodeTitle } from '~/utils/form-node-localization'

const props = defineProps<{
  tabs: CompiledFormNode[]
  modelValue: string
  mode: FormRendererMode
  selectedNodeKey?: string | null
  editLabel?: string
}>()

const emit = defineEmits<{
  'update:modelValue': [value: string]
  'select-node': [key: string]
  'drop-node': [sourceKey: string, targetKey: string, placement: FormDropPlacement]
  'drop-palette': [propertyIri: string, targetKey: string, placement: FormDropPlacement]
  'drop-structure': [
    type: Extract<FormNodeType, 'TAB' | 'SECTION' | 'GROUP'>,
    targetKey: string,
    placement: FormDropPlacement,
  ]
  'context-menu': [key: string, x: number, y: number]
}>()

const dropTarget = ref<{ key: string; placement: FormDropPlacement } | null>(null)
const activeDrag = inject(FormBuilderDragContext, ref<FormBuilderDragItem | null>(null))
const { t } = useI18n()
const contentLanguage = useFormContentLanguage()
const rt = useFormRuntimeTranslation()
const modeSubtitle = computed(() => {
  if (props.mode === 'read') {
    return rt('forms.runtime.readOnly')
  }
  if (props.mode === 'builder') {
    return rt('forms.runtime.formDesign')
  }
  return props.editLabel || rt('forms.runtime.draft')
})

function tabTitle(tab: CompiledFormNode): string {
  return localizedNodeTitle(tab, contentLanguage.value)
}

function clearDropTarget(): void {
  dropTarget.value = null
}

function dragLeave(event: DragEvent): void {
  const element = event.currentTarget as HTMLElement
  if (event.relatedTarget instanceof Node && element.contains(event.relatedTarget)) {
    return
  }
  clearDropTarget()
}

onMounted(() => {
  window.addEventListener('dragend', clearDropTarget)
  window.addEventListener('drop', clearDropTarget)
  window.addEventListener('blur', clearDropTarget)
})

onBeforeUnmount(() => {
  window.removeEventListener('dragend', clearDropTarget)
  window.removeEventListener('drop', clearDropTarget)
  window.removeEventListener('blur', clearDropTarget)
})

function select(tab: CompiledFormNode): void {
  emit('update:modelValue', tab.key)
  if (props.mode === 'builder') {
    emit('select-node', tab.key)
  }
}

function allowDrop(event: DragEvent): void {
  if (props.mode !== 'builder') {
    return
  }
  const item = activeDrag.value || dragItemFromTransfer(event.dataTransfer)
  const button = event.currentTarget as HTMLElement
  const key = button.dataset.tabKey || ''
  const tab = props.tabs.find((candidate) => candidate.key === key)
  if (!tab || !canReceiveTab(item, tab)) {
    clearDropTarget()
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
  const sourceIsTab = isTabDrag(item)
  let placement: FormDropPlacement = 'inside'
  if (sourceIsTab) {
    placement = horizontalPlacement(event.clientX, button)
  }
  dropTarget.value = { key, placement }
}

function drop(event: DragEvent, tab: CompiledFormNode): void {
  if (props.mode !== 'builder') {
    return
  }
  const item = activeDrag.value || dragItemFromTransfer(event.dataTransfer)
  if (!canReceiveTab(item, tab)) {
    return
  }
  event.preventDefault()
  event.stopPropagation()
  dropTarget.value = null
  if (item?.kind === 'node' && item.nodeKey !== tab.key) {
    emit('update:modelValue', tab.key)
    let placement: FormDropPlacement = 'inside'
    if (item.nodeType === 'TAB') {
      placement = horizontalPlacement(event.clientX, event.currentTarget as HTMLElement)
    }
    emit('drop-node', item.nodeKey, tab.key, placement)
    announceFormBuilderDragEnd()
    return
  }
  if (item?.kind === 'property') {
    emit('drop-palette', item.propertyIri, tab.key, 'inside')
    announceFormBuilderDragEnd()
    return
  }
  if (item?.kind === 'structure') {
    let placement: FormDropPlacement = 'inside'
    if (item.nodeType === 'TAB') {
      placement = horizontalPlacement(event.clientX, event.currentTarget as HTMLElement)
    }
    emit('drop-structure', item.nodeType, tab.key, placement)
    announceFormBuilderDragEnd()
  }
}

function dragStart(event: DragEvent, tab: CompiledFormNode): void {
  if (props.mode !== 'builder') {
    return
  }
  event.dataTransfer?.setData('text/form-node-key', tab.key)
  event.dataTransfer?.setData('application/x-idtc-tab', tab.type)
  if (event.dataTransfer) {
    event.dataTransfer.effectAllowed = 'move'
  }
  announceFormBuilderDragStart({
    kind: 'node',
    nodeKey: tab.key,
    nodeType: tab.type,
  })
  emit('select-node', tab.key)
}

function canReceiveTab(item: FormBuilderDragItem | null, tab: CompiledFormNode): boolean {
  if (!item || props.mode !== 'builder') {
    return false
  }
  return item.kind !== 'node' || item.nodeKey !== tab.key
}

function dropHint(item: FormBuilderDragItem | null): string {
  if (isTabDrag(item)) {
    return t('forms.builder.canvas.dropTab')
  }
  return t('forms.builder.canvas.dropInside')
}

function isTabDrag(item: FormBuilderDragItem | null): boolean {
  if (item?.kind === 'node') {
    return item.nodeType === 'TAB'
  }
  return item?.kind === 'structure' && item.nodeType === 'TAB'
}

function horizontalPlacement(clientX: number, element: HTMLElement): FormDropPlacement {
  const middle = element.getBoundingClientRect().left + element.offsetWidth / 2
  if (clientX < middle) {
    return 'before'
  }
  return 'after'
}

function dropHintAttribute(tab: CompiledFormNode): string | undefined {
  if (canReceiveTab(activeDrag.value, tab)) {
    return dropHint(activeDrag.value)
  }
  return undefined
}

function openContextMenu(event: MouseEvent, tab: CompiledFormNode): void {
  if (props.mode !== 'builder') {
    return
  }
  event.preventDefault()
  emit('select-node', tab.key)
  emit('context-menu', tab.key, event.clientX, event.clientY)
}
</script>

<template>
  <aside class="ontology-editor-nav">
    <div class="ontology-editor-progress">
      <span
        class="material-symbols-rounded"
        aria-hidden="true"
      >
        edit_note
      </span>
      <div>
        <strong>{{ rt('forms.runtime.editorTitle') }}</strong>
        <small>{{ modeSubtitle }}</small>
      </div>
    </div>
    <div
      class="form-tab-list"
      role="tablist"
      :aria-label="rt('forms.runtime.sections')"
    >
      <button
        v-for="tab in tabs"
        :id="`form-tab-${tab.key}`"
        :key="tab.key"
        type="button"
        role="tab"
        :aria-selected="modelValue === tab.key"
        :aria-controls="`form-panel-${tab.key}`"
        :data-tab-key="tab.key"
        :class="{
          active: modelValue === tab.key,
          selected: selectedNodeKey === tab.key,
          'is-drop-before': dropTarget?.key === tab.key && dropTarget.placement === 'before',
          'is-drop-inside': dropTarget?.key === tab.key && dropTarget.placement === 'inside',
          'is-drop-after': dropTarget?.key === tab.key && dropTarget.placement === 'after',
          'is-drop-eligible': canReceiveTab(activeDrag, tab),
        }"
        :data-drop-hint="dropHintAttribute(tab)"
        @click="select(tab)"
        @contextmenu="openContextMenu($event, tab)"
        @dragleave="dragLeave"
        @dragover="allowDrop"
        @drop.stop="drop($event, tab)"
      >
        <span
          v-if="mode === 'builder'"
          class="material-symbols-rounded form-builder-tab-grip"
          role="button"
          tabindex="0"
          draggable="true"
          :title="$t('forms.builder.drag')"
          :aria-label="$t('forms.builder.drag')"
          @click.stop
          @dragstart.stop="dragStart($event, tab)"
          @dragend="announceFormBuilderDragEnd"
        >
          drag_indicator
        </span>
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          {{ tab.icon || 'description' }}
        </span>
        {{ tabTitle(tab) || rt('forms.runtime.untitledTab') }}
      </button>
    </div>
  </aside>
</template>

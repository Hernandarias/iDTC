<script setup lang="ts">
import type { CompiledForm, FormDropPlacement, FormIssue, FormNode, FormNodeType } from '~/types/forms'
import type { SemanticResourceSubmission } from '~/types/semantic'
import type { FormBuilderDragItem } from '~/utils/form-builder-drag'
import {
  announceFormBuilderDragEnd,
  dragItemFromTransfer,
  FORM_BUILDER_DRAG_END,
  FORM_BUILDER_DRAG_START,
  FormBuilderDragContext,
} from '~/utils/form-builder-drag'

const emit = defineEmits<{
  'update:modelValue': [value: SemanticResourceSubmission]
  'select-node': [key: string | null]
  action: [action: 'up' | 'down' | 'duplicate' | 'remove', key: string]
  'update-node': [key: string, patch: Partial<FormNode>]
  drop: [sourceKey: string, targetKey: string, placement: FormDropPlacement]
  'drop-palette': [propertyIri: string, targetKey: string, placement: FormDropPlacement]
  'drop-structure': [
    type: Extract<FormNodeType, 'TAB' | 'SECTION' | 'GROUP'>,
    targetKey: string,
    placement: FormDropPlacement,
  ]
  'drop-root': [type: 'TAB']
  'drop-canvas-palette': [propertyIri: string]
  'drop-canvas-structure': [type: Extract<FormNodeType, 'SECTION' | 'GROUP'>]
  'context-menu': [key: string, x: number, y: number]
}>()

const props = defineProps<{
  form: CompiledForm | null
  modelValue: SemanticResourceSubmission
  selectedNodeKey?: string | null
  issues?: FormIssue[]
  previewing?: boolean
  language?: string
}>()

const activeDrag = ref<FormBuilderDragItem | null>(null)
const canvasElement = ref<HTMLElement | null>(null)
const rootDropActive = ref(false)
const canvasDropActive = ref(false)
const isEmpty = computed(() => !props.form || props.form.nodes.length === 0)
const canDropOnRoot = computed(
  () => activeDrag.value?.kind === 'structure' && activeDrag.value.nodeType === 'TAB',
)
const canDropOnCanvas = computed(() => {
  if (isEmpty.value || !activeDrag.value) {
    return false
  }
  if (activeDrag.value.kind === 'property') {
    return true
  }
  return activeDrag.value.kind === 'structure' && activeDrag.value.nodeType !== 'TAB'
})

provide(FormBuilderDragContext, activeDrag)

let autoScrollFrame: number | null = null
let autoScrollDirection = 0
let autoScrollSpeed = 0

function stopAutoScroll(): void {
  autoScrollDirection = 0
  autoScrollSpeed = 0
  if (autoScrollFrame !== null) {
    cancelAnimationFrame(autoScrollFrame)
    autoScrollFrame = null
  }
}

function autoScrollTick(): void {
  const canvas = canvasElement.value
  if (!canvas || !activeDrag.value || autoScrollDirection === 0) {
    stopAutoScroll()
    return
  }

  const canScrollCanvas = canvas.scrollHeight > canvas.clientHeight
  if (canScrollCanvas) {
    canvas.scrollTop += autoScrollDirection * autoScrollSpeed
  } else {
    window.scrollBy({ top: autoScrollDirection * autoScrollSpeed, behavior: 'auto' })
  }
  autoScrollFrame = requestAnimationFrame(autoScrollTick)
}

function updateAutoScroll(event: DragEvent): void {
  const item = activeDrag.value || dragItemFromTransfer(event.dataTransfer)
  const canvas = canvasElement.value
  if (!item || !canvas || isEmpty.value) {
    stopAutoScroll()
    return
  }

  const rect = canvas.getBoundingClientRect()
  const isInsideCanvas = event.clientX >= rect.left && event.clientX <= rect.right
  if (!isInsideCanvas) {
    stopAutoScroll()
    return
  }

  //el arrastre desplaza el lienzo según su borde visible;
  const visibleTop = Math.max(rect.top, 0)
  const visibleBottom = Math.min(rect.bottom, window.innerHeight)
  if (visibleBottom <= visibleTop) {
    stopAutoScroll()
    return
  }

  const edgeSize = Math.min(96, Math.max(56, rect.height * 0.12))
  const distanceFromTop = event.clientY - visibleTop
  const distanceFromBottom = visibleBottom - event.clientY
  if (distanceFromTop >= 0 && distanceFromTop < edgeSize) {
    autoScrollDirection = -1
    autoScrollSpeed = Math.max(5, Math.round((edgeSize - distanceFromTop) * 0.32))
  } else if (distanceFromBottom >= 0 && distanceFromBottom < edgeSize) {
    autoScrollDirection = 1
    autoScrollSpeed = Math.max(5, Math.round((edgeSize - distanceFromBottom) * 0.32))
  } else {
    stopAutoScroll()
    return
  }

  if (autoScrollFrame === null) {
    autoScrollFrame = requestAnimationFrame(autoScrollTick)
  }
}

function clearDrag(): void {
  stopAutoScroll()
  activeDrag.value = null
  rootDropActive.value = false
  canvasDropActive.value = false
}

function startDrag(event: Event): void {
  const item = (event as CustomEvent<FormBuilderDragItem>).detail
  activeDrag.value = item
}

function globalDragOver(event: DragEvent): void {
  updateAutoScroll(event)
}

function canvasDragOver(event: DragEvent): void {
  const item = activeDrag.value || dragItemFromTransfer(event.dataTransfer)
  const supported = item?.kind === 'property' || (item?.kind === 'structure' && item.nodeType !== 'TAB')
  if (!supported || isEmpty.value) {
    return
  }
  event.preventDefault()
  event.stopPropagation()
  if (event.dataTransfer) {
    event.dataTransfer.dropEffect = 'copy'
  }
  canvasDropActive.value = true
}

function canvasDragLeave(event: DragEvent): void {
  const element = event.currentTarget as HTMLElement
  if (event.relatedTarget instanceof Node && element.contains(event.relatedTarget)) {
    return
  }
  canvasDropActive.value = false
}

function canvasDrop(event: DragEvent): void {
  const item = activeDrag.value || dragItemFromTransfer(event.dataTransfer)
  if (!item || isEmpty.value) {
    return
  }
  event.preventDefault()
  event.stopPropagation()
  if (item.kind === 'property') {
    emit('drop-canvas-palette', item.propertyIri)
  } else if (item.kind === 'structure' && item.nodeType !== 'TAB') {
    emit('drop-canvas-structure', item.nodeType)
  } else {
    return
  }
  announceFormBuilderDragEnd()
  clearDrag()
}

function rootDragOver(event: DragEvent): void {
  const item = activeDrag.value || dragItemFromTransfer(event.dataTransfer)
  if (item?.kind !== 'structure' || item.nodeType !== 'TAB') {
    return
  }
  event.preventDefault()
  if (event.dataTransfer) {
    event.dataTransfer.dropEffect = 'copy'
  }
  rootDropActive.value = true
}

function rootDragLeave(event: DragEvent): void {
  const element = event.currentTarget as HTMLElement
  if (event.relatedTarget instanceof Node && element.contains(event.relatedTarget)) {
    return
  }
  rootDropActive.value = false
}

function rootDrop(event: DragEvent): void {
  const item = activeDrag.value || dragItemFromTransfer(event.dataTransfer)
  if (item?.kind !== 'structure' || item.nodeType !== 'TAB') {
    return
  }
  event.preventDefault()
  emit('drop-root', 'TAB')
  announceFormBuilderDragEnd()
  clearDrag()
}

onMounted(() => {
  window.addEventListener(FORM_BUILDER_DRAG_START, startDrag as EventListener)
  window.addEventListener(FORM_BUILDER_DRAG_END, clearDrag)
  window.addEventListener('dragend', clearDrag)
  window.addEventListener('drop', clearDrag)
  window.addEventListener('blur', clearDrag)
  window.addEventListener('dragover', globalDragOver, true)
})

onBeforeUnmount(() => {
  window.removeEventListener(FORM_BUILDER_DRAG_START, startDrag as EventListener)
  window.removeEventListener(FORM_BUILDER_DRAG_END, clearDrag)
  window.removeEventListener('dragend', clearDrag)
  window.removeEventListener('drop', clearDrag)
  window.removeEventListener('blur', clearDrag)
  window.removeEventListener('dragover', globalDragOver, true)
  stopAutoScroll()
})

function clearSelection(event: MouseEvent): void {
  const target = event.target as HTMLElement
  if (target.closest('[data-form-node-key], [data-tab-key]')) {
    return
  }
  emit('select-node', null)
}
</script>

<template>
  <div
    ref="canvasElement"
    class="builder-canvas"
    :class="{ 'has-active-drag': Boolean(activeDrag) }"
    @click="clearSelection"
  >
    <div
      v-if="previewing"
      class="builder-canvas-loading"
    >
      <span class="spinner brand" />
      {{ $t('forms.builder.refreshingPreview') }}
    </div>
    <FormRenderer
      v-if="form && !isEmpty"
      :model-value="modelValue"
      :form="form"
      :language="language"
      mode="builder"
      :show-actions="false"
      :issues="issues"
      :selected-node-key="selectedNodeKey"
      @update:model-value="emit('update:modelValue', $event)"
      @select-node="emit('select-node', $event)"
      @builder-action="(action, key) => emit('action', action, key)"
      @builder-update="(key, patch) => emit('update-node', key, patch)"
      @drop-node="(source, target, placement) => emit('drop', source, target, placement)"
      @drop-palette="(iri, target, placement) => emit('drop-palette', iri, target, placement)"
      @drop-structure="(type, target, placement) => emit('drop-structure', type, target, placement)"
      @context-menu="(key, x, y) => emit('context-menu', key, x, y)"
    />
    <div
      v-if="form && !isEmpty && canDropOnCanvas"
      class="builder-canvas-end-drop"
      :class="{ 'is-drop-active': canvasDropActive }"
      @dragover="canvasDragOver"
      @dragleave="canvasDragLeave"
      @drop="canvasDrop"
    >
      <span
        class="material-symbols-rounded"
        aria-hidden="true"
      >
        vertical_align_bottom
      </span>
      {{ $t('forms.builder.canvas.dropAtEnd') }}
    </div>
    <div
      v-else-if="isEmpty"
      class="builder-canvas-empty"
      :class="{
        'is-drop-eligible': canDropOnRoot,
        'is-drop-active': rootDropActive,
      }"
      @dragover="rootDragOver"
      @dragleave="rootDragLeave"
      @drop="rootDrop"
    >
      <span
        class="material-symbols-rounded"
        aria-hidden="true"
      >
        dashboard_customize
      </span>
      <h2>{{ $t('forms.builder.canvas.emptyTitle') }}</h2>
      <p>{{ $t('forms.builder.canvas.emptyText') }}</p>
      <p
        v-if="canDropOnRoot"
        class="builder-empty-drop-hint"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          download
        </span>
        {{ $t('forms.builder.canvas.dropFirstTab') }}
      </p>
    </div>
  </div>
</template>

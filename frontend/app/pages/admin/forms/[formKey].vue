<script setup lang="ts">
import type { ApiErrorBody } from '~/types/auth'
import type { CompiledFormNode, FormDropPlacement, FormIssue, FormNode, FormNodeType } from '~/types/forms'
import type {
  SemanticClassOption,
  SemanticPropertyDescriptor,
  SemanticResourceSubmission,
} from '~/types/semantic'
import { findNodeLocation, findParentChain, isContainerNode } from '~/utils/form-tree'
import { applyFormDefaults, createSemanticResource, findCompiledNode } from '~/utils/semantic-form'
import { relationUsesReferenceInput } from '~/utils/semantic-input'

definePageMeta({ layout: 'admin', middleware: ['auth', 'admin'] })

const route = useRoute()
const localePath = useLocalePath()
const { locale, localeCodes, loadLocaleMessages, t, te } = useI18n()
const formKey = computed(() => String(route.params.formKey))
const designLanguage = ref(normalizedLanguage(locale.value))
const builder = useFormBuilder(formKey, designLanguage)
const previewRoot = ref<SemanticResourceSubmission>(createSemanticResource(''))
const errorMessage = ref('')
const errorCode = ref('')
const successMessage = ref('')
const publishOpen = ref(false)
const discardOpen = ref(false)
const previewOpen = ref(false)
const issuesOpen = ref(false)
const removeTarget = ref<FormNode | null>(null)
const leaveOpen = ref(false)
const pendingPath = ref('')
const contextMenu = ref<{ key: string; x: number; y: number } | null>(null)
let allowNavigation = false

const title = computed(() => {
  const key = `forms.slots.${formKey.value}`
  if (te(key)) {
    return t(key)
  }
  return builder.detail.value?.name || formKey.value
})
const description = computed(() => {
  const key = `forms.slotDescriptions.${formKey.value}`
  if (te(key)) {
    return t(key)
  }
  const detail = builder.detail.value
  if (!detail) {
    return ''
  }
  const target =
    builder.roots.value.find((root) => root.iri === detail.targetClassIri)?.label || detail.targetClassIri
  return t('forms.admin.list.genericDescription', {
    operation: t(`forms.operations.${detail.operation}`),
    target,
  })
})
const compiledSelectedNode = computed<CompiledFormNode | null>(() => {
  if (!builder.compiledPreview.value || !builder.selectedNodeKey.value) {
    return null
  }
  return findCompiledNode(builder.compiledPreview.value.nodes, builder.selectedNodeKey.value) || null
})
const conditionContextClasses = computed<SemanticClassOption[]>(() => {
  const selectedKey = builder.selectedNodeKey.value
  const preview = builder.compiledPreview.value
  if (!selectedKey || !preview) {
    return []
  }
  const ancestors = findParentChain(builder.nodes.value, selectedKey)
  for (const ancestor of [...ancestors].reverse()) {
    if (ancestor.type !== 'RELATION') {
      continue
    }
    const compiled = findCompiledNode(preview.nodes, ancestor.key)
    return compiled?.semantic?.allowedClasses || []
  }
  return builder.roots.value.filter((root) => root.iri === preview.targetClassIri)
})
const contextLabel = computed(() => {
  const iri = builder.selectedContextIri.value
  return (
    builder.roots.value.find((root) => root.iri === iri)?.label ||
    compiledSelectedNode.value?.semantic?.allowedClasses?.find((item) => item.iri === iri)?.label ||
    iri.split(/[/#]/).pop() ||
    t('forms.builder.palette.rootContext')
  )
})
const saving = computed(() => builder.saveState.value === 'saving')
const hasUnsavedChanges = computed(
  () =>
    builder.saveState.value === 'pending' ||
    builder.saveState.value === 'saving' ||
    builder.saveState.value === 'error',
)
const paletteUsedIris = computed(() => {
  return collectContextIris(paletteContextNodes())
})
const paletteBaseIris = computed(() => {
  return new Set(
    builder.contextProperties.value.filter((property) => property.required).map((property) => property.iri),
  )
})

const designLanguages = computed(() => [...new Set(localeCodes.value.map(normalizedLanguage))])

function normalizedLanguage(value: string): string {
  const normalized = value.trim().toLocaleLowerCase().split(/[-_]/)[0]
  if (normalized) {
    return normalized
  }
  const configured = localeCodes.value[0] || locale.value
  return configured.trim().toLocaleLowerCase().split(/[-_]/)[0] || ''
}

function languageLabel(language: string): string {
  const key = `forms.builder.inspector.languages.${language}`
  const translated = t(key)
  if (translated === key) {
    return language.toLocaleUpperCase()
  }
  return translated
}

async function openPreview(): Promise<void> {
  const requested = normalizedLanguage(designLanguage.value)
  const runtimeLocale = localeCodes.value.find((code) => normalizedLanguage(code) === requested)
  if (runtimeLocale) {
    await loadLocaleMessages(runtimeLocale)
  }
  previewOpen.value = true
}

function paletteContextNodes(): FormNode[] {
  const selected = builder.selectedNode.value
  let chain: FormNode[] = []
  if (builder.selectedNodeKey.value) {
    chain = findParentChain(builder.nodes.value, builder.selectedNodeKey.value)
  }
  const relationContext = [...chain]
  if (selected) {
    relationContext.push(selected)
  }
  relationContext.reverse()
  const relation = relationContext.find((node) => node.type === 'RELATION')
  return relation?.children || builder.nodes.value
}

useHead({ title: computed(() => `${title.value} · ${t('common.appName')}`) })

async function initialize(): Promise<void> {
  clearError()
  try {
    await builder.load()
    resetPreviewRoot()
  } catch (error) {
    showError(error)
  }
}

function resetPreviewRoot(): void {
  const root = createSemanticResource(builder.detail.value?.targetClassIri || '')
  const nodes = builder.compiledPreview.value?.nodes || []
  previewRoot.value = applyFormDefaults(root, nodes)
}

function addContainer(
  type: Extract<FormNodeType, 'TAB' | 'SECTION' | 'GROUP'>,
  parentKey?: string | null,
  index?: number,
): void {
  const node = builder.addContainer(type, parentKey, index)
  if (node && !node.title) {
    builder.updateSelected({ title: t(`forms.builder.defaults.${type.toLocaleLowerCase()}`) })
  }
}

function builderAction(action: 'up' | 'down' | 'duplicate' | 'remove', key: string): void {
  if (action === 'up') {
    builder.moveBy(key, -1)
    return
  }
  if (action === 'down') {
    builder.moveBy(key, 1)
    return
  }
  if (action === 'duplicate') {
    if (builder.isDuplicationLocked(key)) {
      return
    }
    builder.duplicateNode(key)
    return
  }
  if (builder.isRemovalLocked(key)) {
    return
  }
  const location = findNodeLocation(builder.nodes.value, key)
  if (location) {
    removeTarget.value = location.node
  }
}

function confirmRemove(): void {
  if (!removeTarget.value) {
    return
  }
  if (builder.isRemovalLocked(removeTarget.value.key)) {
    removeTarget.value = null
    return
  }
  builder.removeNode(removeTarget.value.key)
  removeTarget.value = null
}

function placementOffset(placement: FormDropPlacement): number {
  if (placement === 'after') {
    return 1
  }
  return 0
}

function dropNode(sourceKey: string, targetKey: string, placement: FormDropPlacement): void {
  const target = findNodeLocation(builder.nodes.value, targetKey)
  if (!target) {
    return
  }
  if (placement === 'inside' && isContainerNode(target.node)) {
    builder.moveNode(sourceKey, target.node.key)
  } else {
    builder.moveNode(sourceKey, target.parent?.key || null, target.index + placementOffset(placement))
  }
}

async function dropPaletteProperty(
  propertyIri: string,
  targetKey: string,
  placement: FormDropPlacement,
): Promise<void> {
  const descriptor = builder.contextProperties.value.find((property) => property.iri === propertyIri)
  const target = findNodeLocation(builder.nodes.value, targetKey)
  if (!descriptor || !target || paletteUsedIris.value.has(propertyIri)) {
    return
  }

  if (placement === 'inside' && isContainerDropTarget(target.node.key, target.node)) {
    if (!propertyAllowedInParent(descriptor, target.node.key)) {
      return
    }
    await builder.addProperty(descriptor, target.node.key)
    return
  }
  const parentKey = target.parent?.key || null
  if (!propertyAllowedInParent(descriptor, parentKey)) {
    return
  }
  await builder.addProperty(descriptor, parentKey, target.index + placementOffset(placement))
}

function isContainerDropTarget(key: string, node: FormNode): boolean {
  if (!isContainerNode(node)) {
    return false
  }
  if (node.type !== 'RELATION') {
    return true
  }
  let compiled: CompiledFormNode | null | undefined = null
  if (builder.compiledPreview.value) {
    compiled = findCompiledNode(builder.compiledPreview.value.nodes, key)
  }
  if (compiled?.semantic) {
    return !relationUsesReferenceInput(compiled.semantic, compiled.ownership)
  }
  return node.ownership !== 'REFERENCE'
}

function propertyAllowedInParent(descriptor: SemanticPropertyDescriptor, parentKey: string | null): boolean {
  const applicableClasses = descriptor.applicableClassIris || []
  if (!applicableClasses.length) {
    return true
  }
  const parentClassIri = parentContextClassIri(parentKey)
  return !parentClassIri || applicableClasses.includes(parentClassIri)
}

function parentContextClassIri(parentKey: string | null): string | null {
  if (!parentKey) {
    return builder.detail.value?.targetClassIri || null
  }
  const parent = findNodeLocation(builder.nodes.value, parentKey)?.node
  if (!parent) {
    return null
  }
  let compiled: CompiledFormNode | null | undefined = null
  if (builder.compiledPreview.value) {
    compiled = findCompiledNode(builder.compiledPreview.value.nodes, parentKey)
  }
  if (parent.type === 'RELATION') {
    return compiled?.semantic?.rangeClassIri || compiled?.contextClassIri || null
  }
  return compiled?.contextClassIri || builder.detail.value?.targetClassIri || null
}

function dropStructure(
  type: Extract<FormNodeType, 'TAB' | 'SECTION' | 'GROUP'>,
  targetKey: string,
  placement: FormDropPlacement,
): void {
  const target = findNodeLocation(builder.nodes.value, targetKey)
  if (!target) {
    return
  }
  if (type === 'TAB') {
    if (target.node.type !== 'TAB' || placement === 'inside') {
      return
    }
    addContainer(type, null, target.index + placementOffset(placement))
    return
  }
  if (placement === 'inside' && isContainerNode(target.node)) {
    addContainer(type, target.node.key)
    return
  }
  if (!target.parent) {
    return
  }
  addContainer(type, target.parent.key, target.index + placementOffset(placement))
}

function dropRoot(type: 'TAB'): void {
  addContainer(type, null)
}

function canvasTabKey(): string | null {
  if (builder.selectedNodeKey.value) {
    const selected = builder.selectedNode.value
    if (selected?.type === 'TAB') {
      return selected.key
    }
    const chain = findParentChain(builder.nodes.value, builder.selectedNodeKey.value)
    const tab = [...chain].reverse().find((node) => node.type === 'TAB')
    if (tab) {
      return tab.key
    }
  }
  return builder.nodes.value.find((node) => node.type === 'TAB')?.key || null
}

async function dropCanvasPalette(propertyIri: string): Promise<void> {
  const descriptor = builder.contextProperties.value.find((property) => property.iri === propertyIri)
  const tabKey = canvasTabKey()
  if (!descriptor || !tabKey || paletteUsedIris.value.has(propertyIri)) {
    return
  }
  if (!propertyAllowedInParent(descriptor, tabKey)) {
    return
  }
  await builder.addProperty(descriptor, tabKey)
}

function dropCanvasStructure(type: Extract<FormNodeType, 'SECTION' | 'GROUP'>): void {
  const tabKey = canvasTabKey()
  if (!tabKey) {
    return
  }
  addContainer(type, tabKey)
}

function updateNode(key: string, patch: Partial<FormNode>): void {
  builder.updateNode(key, patch)
}

function openContextMenu(key: string, x: number, y: number): void {
  builder.selectNode(key)
  contextMenu.value = {
    key,
    x: Math.min(x, window.innerWidth - 220),
    y: Math.min(y, window.innerHeight - 220),
  }
}

function contextAction(action: 'up' | 'down' | 'duplicate' | 'remove'): void {
  if (!contextMenu.value) {
    return
  }
  builderAction(action, contextMenu.value.key)
  contextMenu.value = null
}

function duplicationTitle(key: string): string {
  if (builder.isDuplicationLocked(key)) {
    return t('forms.builder.requiredDuplicateLocked')
  }
  return t('forms.builder.duplicate')
}

function removalTitle(key: string): string {
  if (builder.isRemovalLocked(key)) {
    return t('forms.builder.requiredRemovalLocked')
  }
  return t('forms.builder.remove')
}

function closeContextMenu(): void {
  contextMenu.value = null
}

function closeContextMenuOnEscape(event: KeyboardEvent): void {
  if (event.key === 'Escape') {
    closeContextMenu()
  }
}

function collectContextIris(nodes: FormNode[]): Set<string> {
  const result = new Set<string>()
  for (const node of nodes) {
    if (node.propertyIri) {
      result.add(node.propertyIri)
    }
    if (node.type !== 'RELATION') {
      for (const iri of collectContextIris(node.children)) {
        result.add(iri)
      }
    }
  }
  return result
}

async function save(): Promise<void> {
  if (await builder.saveNow()) {
    clearError()
    showSuccess(t('forms.builder.messages.saved'))
  } else {
    showError(builder.lastError.value)
    if (builder.issues.value.length) {
      issuesOpen.value = true
    }
  }
}

async function publish(): Promise<void> {
  publishOpen.value = false
  if (await builder.publish()) {
    clearError()
    showSuccess(t('forms.builder.messages.published'))
  } else {
    showError(builder.lastError.value)
    await builder.refreshPreview(false)
    if (builder.issues.value.length) {
      issuesOpen.value = true
    }
  }
}

async function discard(): Promise<void> {
  discardOpen.value = false
  if (await builder.discard()) {
    resetPreviewRoot()
    clearError()
    showSuccess(t('forms.builder.messages.discarded'))
  } else {
    showError(builder.lastError.value)
  }
}

function selectIssue(issue: FormIssue): void {
  issuesOpen.value = false
  if (!issue.nodeKey) {
    return
  }
  builder.selectNode(issue.nodeKey)
  void nextTick(() => {
    const selector = `[data-form-node-key="${CSS.escape(issue.nodeKey || '')}"]`
    document.querySelector<HTMLElement>(selector)?.focus()
    document.querySelector<HTMLElement>(selector)?.scrollIntoView({ behavior: 'smooth', block: 'center' })
  })
}

function goBack(): void {
  void navigateTo(localePath('/admin/forms'))
}

function showSuccess(message: string): void {
  successMessage.value = message
  window.setTimeout(() => {
    if (successMessage.value === message) {
      successMessage.value = ''
    }
  }, 3200)
}

function translatedError(error: unknown): string {
  const body = errorBody(error)
  const issue = body?.issues?.find((item) => {
    if (!item.code) {
      return false
    }
    return te(`errors.${item.code}`)
  })
  if (issue?.code) {
    return t(`errors.${issue.code}`)
  }
  let key = 'errors.generic'
  if (body?.code) {
    key = `errors.${body.code}`
  }
  if (te(key)) {
    return t(key)
  }
  return t('errors.generic')
}

function errorBody(error: unknown): ApiErrorBody | undefined {
  return (
    (error as { data?: ApiErrorBody }).data ||
    (error as { response?: { _data?: ApiErrorBody } }).response?._data
  )
}

function showError(error: unknown): void {
  errorCode.value = errorBody(error)?.code || ''
  errorMessage.value = translatedError(error)
}

function clearError(): void {
  errorCode.value = ''
  errorMessage.value = ''
}

watch(
  () => builder.compiledPreview.value,
  () => resetPreviewRoot(),
  { deep: true },
)

watch(
  () => builder.issues.value,
  (currentIssues) => {
    if (
      errorCode.value === 'FORM_DEFINITION_INVALID' &&
      !currentIssues.some((issue) => issue.severity === 'VIOLATION')
    ) {
      clearError()
    }
  },
  { deep: true },
)

function beforeUnload(event: BeforeUnloadEvent): void {
  if (!hasUnsavedChanges.value) {
    return
  }
  event.preventDefault()
  event.returnValue = ''
}

onBeforeRouteLeave((to) => {
  if (allowNavigation || !hasUnsavedChanges.value) {
    return true
  }
  pendingPath.value = to.fullPath
  leaveOpen.value = true
  return false
})

async function confirmLeave(): Promise<void> {
  allowNavigation = true
  leaveOpen.value = false
  await navigateTo(pendingPath.value)
}

onMounted(() => {
  window.addEventListener('beforeunload', beforeUnload)
  window.addEventListener('pointerdown', closeContextMenu)
  window.addEventListener('keydown', closeContextMenuOnEscape)
  void initialize()
})

onBeforeUnmount(() => {
  window.removeEventListener('beforeunload', beforeUnload)
  window.removeEventListener('pointerdown', closeContextMenu)
  window.removeEventListener('keydown', closeContextMenuOnEscape)
})
</script>

<template>
  <section>
    <p
      v-if="errorMessage"
      class="panel-message is-error builder-page-message"
      role="alert"
    >
      {{ errorMessage }}
    </p>
    <div
      v-if="builder.loading.value"
      class="academic-loading panel"
    >
      <span class="spinner brand" />
      {{ $t('common.loading') }}
    </div>

    <FormBuilderShell
      v-else-if="builder.detail.value"
      :title="title"
      :description="description"
      :save-state="builder.saveState.value"
      :can-undo="builder.canUndo.value"
      :can-redo="builder.canRedo.value"
      :saving="saving"
      :publishing="builder.publishing.value"
      :issue-count="builder.issues.value.length"
      @back="goBack"
      @undo="builder.undo"
      @redo="builder.redo"
      @preview="openPreview"
      @save="save"
      @discard="discardOpen = true"
      @publish="publishOpen = true"
      @problems="issuesOpen = true"
    >
      <template #palette>
        <SemanticPalette
          :properties="builder.contextProperties.value"
          :used-iris="paletteUsedIris"
          :base-iris="paletteBaseIris"
          :context-label="contextLabel"
        />
      </template>

      <template #canvas>
        <div class="builder-canvas-toolbar">
          <div>
            <strong>{{ $t('forms.builder.canvas.title') }}</strong>
            <small>{{ $t('forms.builder.canvas.help') }}</small>
          </div>
          <span class="builder-drag-hint">
            <span
              class="material-symbols-rounded"
              aria-hidden="true"
            >
              drag_indicator
            </span>
            {{ $t('forms.builder.canvas.dragHint') }}
          </span>
        </div>
        <FormCanvas
          v-model="previewRoot"
          :form="builder.compiledPreview.value"
          :selected-node-key="builder.selectedNodeKey.value"
          :issues="builder.issues.value"
          :previewing="builder.previewing.value"
          :language="designLanguage"
          @select-node="builder.selectNode"
          @action="builderAction"
          @drop="dropNode"
          @drop-palette="dropPaletteProperty"
          @drop-structure="dropStructure"
          @drop-root="dropRoot"
          @drop-canvas-palette="dropCanvasPalette"
          @drop-canvas-structure="dropCanvasStructure"
          @update-node="updateNode"
          @context-menu="openContextMenu"
        />
      </template>

      <template #inspector>
        <FormInspector
          v-model:content-language="designLanguage"
          :node="builder.selectedNode.value"
          :compiled-node="compiledSelectedNode"
          :context-properties="builder.contextProperties.value"
          :context-classes="conditionContextClasses"
          :post-publication-context="formKey === 'program-edit'"
          @update="builder.updateSelected"
        />
      </template>
    </FormBuilderShell>

    <Transition name="toast">
      <p
        v-if="successMessage"
        class="success-toast"
        role="status"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          check_circle
        </span>
        {{ successMessage }}
      </p>
    </Transition>

    <AppDialog
      :open="previewOpen"
      class="form-preview-dialog"
      size="wide"
      :eyebrow="$t('forms.builder.preview')"
      :title="title"
      @close="previewOpen = false"
    >
      <template #header-actions>
        <label class="form-preview-language semantic-field">
          <span class="semantic-field-label">{{ $t('forms.builder.previewLanguage') }}</span>
          <select
            v-model="designLanguage"
            class="input"
          >
            <option
              v-for="language in designLanguages"
              :key="language"
              :value="language"
            >
              {{ languageLabel(language) }}
            </option>
          </select>
        </label>
      </template>
      <div class="form-preview-stage">
        <FormRenderer
          v-if="builder.compiledPreview.value"
          v-model="previewRoot"
          :form="builder.compiledPreview.value"
          :language="designLanguage"
          mode="preview"
          :show-actions="false"
        />
      </div>
    </AppDialog>

    <div
      v-if="contextMenu"
      class="form-node-context-menu"
      role="menu"
      :style="{ left: `${contextMenu.x}px`, top: `${contextMenu.y}px` }"
      @pointerdown.stop
    >
      <button
        type="button"
        role="menuitem"
        @click="contextAction('up')"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          arrow_upward
        </span>
        {{ $t('forms.builder.moveUp') }}
      </button>
      <button
        type="button"
        role="menuitem"
        @click="contextAction('down')"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          arrow_downward
        </span>
        {{ $t('forms.builder.moveDown') }}
      </button>
      <button
        type="button"
        role="menuitem"
        :disabled="builder.isDuplicationLocked(contextMenu.key)"
        :title="duplicationTitle(contextMenu.key)"
        @click="contextAction('duplicate')"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          content_copy
        </span>
        {{ $t('forms.builder.duplicate') }}
      </button>
      <button
        class="danger"
        type="button"
        role="menuitem"
        :disabled="builder.isRemovalLocked(contextMenu.key)"
        :title="removalTitle(contextMenu.key)"
        @click="contextAction('remove')"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          delete
        </span>
        {{ $t('forms.builder.remove') }}
      </button>
    </div>

    <AppDialog
      :open="issuesOpen"
      size="medium"
      :eyebrow="$t('forms.builder.problems.open')"
      :title="$t('forms.builder.problems.title')"
      @close="issuesOpen = false"
    >
      <FormValidationPanel
        :issues="builder.issues.value"
        @select="selectIssue"
      />
    </AppDialog>

    <AppDialog
      :open="publishOpen"
      variant="confirmation"
      size="small"
      icon="publish"
      :title="$t('forms.builder.publishDialog.title')"
      :description="$t('forms.builder.publishDialog.text')"
      :close-disabled="builder.publishing.value"
      @close="publishOpen = false"
    >
      <template #footer>
        <button
          class="secondary-btn"
          type="button"
          @click="publishOpen = false"
        >
          {{ $t('common.cancel') }}
        </button>
        <button
          class="primary-btn"
          type="button"
          :disabled="builder.publishing.value"
          @click="publish"
        >
          {{ $t('forms.builder.publish') }}
        </button>
      </template>
    </AppDialog>

    <AppDialog
      :open="discardOpen"
      variant="confirmation"
      size="small"
      tone="warning"
      icon="undo"
      :title="$t('forms.builder.discardDialog.title')"
      :description="$t('forms.builder.discardDialog.text')"
      @close="discardOpen = false"
    >
      <template #footer>
        <button
          class="secondary-btn"
          type="button"
          @click="discardOpen = false"
        >
          {{ $t('common.cancel') }}
        </button>
        <button
          class="danger-btn"
          type="button"
          @click="discard"
        >
          {{ $t('forms.builder.discard') }}
        </button>
      </template>
    </AppDialog>

    <AppDialog
      :open="Boolean(removeTarget)"
      variant="confirmation"
      size="small"
      tone="danger"
      icon="delete"
      :title="$t('forms.builder.removeDialog.title')"
      :description="$t('forms.builder.removeDialog.text')"
      @close="removeTarget = null"
    >
      <template #footer>
        <button
          class="secondary-btn"
          type="button"
          @click="removeTarget = null"
        >
          {{ $t('common.cancel') }}
        </button>
        <button
          class="danger-btn"
          type="button"
          @click="confirmRemove"
        >
          {{ $t('forms.builder.remove') }}
        </button>
      </template>
    </AppDialog>

    <AppDialog
      :open="leaveOpen"
      variant="confirmation"
      size="small"
      tone="warning"
      icon="cloud_off"
      :title="$t('forms.builder.leaveDialog.title')"
      :description="$t('forms.builder.leaveDialog.text')"
      :close-on-backdrop="false"
      :show-close="false"
      @close="leaveOpen = false"
    >
      <template #footer>
        <button
          class="secondary-btn"
          type="button"
          @click="leaveOpen = false"
        >
          {{ $t('forms.builder.leaveDialog.stay') }}
        </button>
        <button
          class="danger-btn"
          type="button"
          @click="confirmLeave"
        >
          {{ $t('forms.builder.leaveDialog.leave') }}
        </button>
      </template>
    </AppDialog>
  </section>
</template>

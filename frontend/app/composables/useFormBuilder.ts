import type { MaybeRefOrGetter } from 'vue'

import type {
  CompiledForm,
  CompiledFormNode,
  FormDefinitionDetail,
  FormDraftRequest,
  FormIssue,
  FormNode,
  FormNodeType,
  FormPreviewResponse,
  FormSaveState,
} from '~/types/forms'
import type { SemanticClassDescriptor, SemanticPropertyDescriptor } from '~/types/semantic'
import {
  cloneFormNodes,
  containsRequiredSemanticNode,
  defaultFormNode,
  duplicateNode as duplicateTreeNode,
  findNode,
  findParentChain,
  formNodeFromDescriptor,
  insertNode,
  moveNode as moveTreeNode,
  moveNodeByOffset,
  removeNode as removeTreeNode,
} from '~/utils/form-tree'
import { findCompiledNode } from '~/utils/semantic-form'

interface BuilderSnapshot {
  nodes: FormNode[]
  selectedNodeKey: string | null
}

const HISTORY_LIMIT = 50
const MAX_AUTO_EXPANSION_DEPTH = 8

export function useFormBuilder(
  formKey: MaybeRefOrGetter<string>,
  requestedLanguage?: MaybeRefOrGetter<string>,
) {
  const api = useApi()
  const { locale } = useI18n()
  const semanticLanguage = computed(() => {
    let value: string = locale.value
    if (requestedLanguage) {
      value = toValue(requestedLanguage)
    }
    const normalized = value.trim().toLocaleLowerCase().split(/[-_]/)[0]
    if (normalized) {
      return normalized
    }
    return locale.value.trim().toLocaleLowerCase().split(/[-_]/)[0] || locale.value
  })
  const detail = ref<FormDefinitionDetail | null>(null)
  const nodes = ref<FormNode[]>([])
  const compiledPreview = ref<CompiledForm | null>(null)
  const issues = ref<FormIssue[]>([])
  const roots = ref<SemanticClassDescriptor[]>([])
  const contextProperties = ref<SemanticPropertyDescriptor[]>([])
  const knownProperties = ref<Record<string, SemanticPropertyDescriptor>>({})
  const selectedNodeKey = ref<string | null>(null)
  const loading = ref(false)
  const previewing = ref(false)
  const publishing = ref(false)
  const saveState = ref<FormSaveState>('saved')
  const lastError = ref<unknown>(null)
  const undoStack = ref<BuilderSnapshot[]>([])
  const redoStack = ref<BuilderSnapshot[]>([])
  let saveTimer: ReturnType<typeof setTimeout> | null = null
  let activeSave: Promise<boolean> | null = null
  let suppressAutosave = false
  let previewTimer: ReturnType<typeof setTimeout> | null = null
  let mutationVersion = 0
  let previewRequestId = 0
  let contextRequestId = 0
  let lastContainerKey: string | null = null
  const classPropertyCache = new Map<string, SemanticPropertyDescriptor[]>()

  const selectedNode = computed(() => {
    if (selectedNodeKey.value) {
      return findNode(nodes.value, selectedNodeKey.value)
    }
    return null
  })
  const canUndo = computed(() => {
    const previous = undoStack.value.at(-1)
    return Boolean(previous && snapshotKeepsRequiredNodes(previous))
  })
  const canRedo = computed(() => {
    const next = redoStack.value.at(-1)
    return Boolean(next && snapshotKeepsRequiredNodes(next))
  })
  const targetClassIri = computed(() => detail.value?.targetClassIri || '')
  const selectedContextIri = computed(() => {
    if (!selectedNodeKey.value) {
      return targetClassIri.value
    }
    const selected = selectedNode.value
    const chain = findParentChain(nodes.value, selectedNodeKey.value)
    const relations = [...chain]
    if (selected) {
      relations.push(selected)
    }
    const contextRelations = relations.filter((node) => node.type === 'RELATION' && node.propertyIri)
    let context = targetClassIri.value
    for (const relation of contextRelations) {
      const descriptor = propertyForContext(relation.propertyIri || '')
      context = descriptor?.rangeClassIri || context
    }
    return context
  })

  async function load(): Promise<void> {
    loading.value = true
    lastError.value = null
    try {
      const lang = encodeURIComponent(semanticLanguage.value)
      const [definition, rootResponse] = await Promise.all([
        api.request<FormDefinitionDetail>(`/admin/form-definitions/${encodeURIComponent(toValue(formKey))}`),
        api.request<SemanticClassDescriptor[] | { roots: SemanticClassDescriptor[] }>(
          `/admin/semantic-model/form-roots?lang=${lang}`,
        ),
      ])
      detail.value = definition
      nodes.value = cloneFormNodes(definition.draftVersion.nodes || [])
      lastContainerKey = nodes.value.find((node) => node.type === 'TAB')?.key || null
      if (Array.isArray(rootResponse)) {
        roots.value = rootResponse
      } else {
        roots.value = rootResponse.roots
      }
      knownProperties.value = Object.fromEntries(
        roots.value.flatMap((root) => root.properties).map((property) => [property.iri, property]),
      )
      undoStack.value = []
      redoStack.value = []
      saveState.value = 'saved'
      await Promise.all([refreshContextProperties(), refreshPreview(false)])
    } catch (caught) {
      lastError.value = caught
      throw caught
    } finally {
      loading.value = false
    }
  }

  async function refreshRoots(): Promise<void> {
    const lang = encodeURIComponent(semanticLanguage.value)
    const response = await api.request<SemanticClassDescriptor[] | { roots: SemanticClassDescriptor[] }>(
      `/admin/semantic-model/form-roots?lang=${lang}`,
      { headers: { 'Accept-Language': semanticLanguage.value } },
    )
    if (Array.isArray(response)) {
      roots.value = response
    } else {
      roots.value = response.roots
    }
    knownProperties.value = {
      ...knownProperties.value,
      ...Object.fromEntries(
        roots.value.flatMap((root) => root.properties).map((property) => [property.iri, property]),
      ),
    }
  }

  async function refreshContextProperties(): Promise<void> {
    const classIri = selectedContextIri.value || targetClassIri.value
    const requestId = ++contextRequestId
    if (!classIri) {
      contextProperties.value = []
      return
    }
    const discovered = await propertiesForClass(classIri)
    if (requestId !== contextRequestId || classIri !== (selectedContextIri.value || targetClassIri.value)) {
      return
    }
    contextProperties.value = discovered
  }

  async function propertiesForClass(classIri: string): Promise<SemanticPropertyDescriptor[]> {
    const cacheKey = `${semanticLanguage.value}:${classIri}`
    const cached = classPropertyCache.get(cacheKey)
    if (cached) {
      return cached
    }
    const query = new URLSearchParams({
      classIri,
      lang: semanticLanguage.value,
    })
    const response = await api.request<
      SemanticPropertyDescriptor[] | SemanticClassDescriptor | { properties: SemanticPropertyDescriptor[] }
    >(`/admin/semantic-model/classes/properties?${query}`)
    let discovered: SemanticPropertyDescriptor[]
    if (Array.isArray(response)) {
      discovered = response
    } else {
      discovered = response.properties
    }
    classPropertyCache.set(cacheKey, discovered)
    knownProperties.value = {
      ...knownProperties.value,
      ...Object.fromEntries(discovered.map((property) => [property.iri, property])),
    }
    return discovered
  }

  function mutate(action: () => boolean | undefined): boolean {
    const previous = snapshot()
    const changed = action()
    if (changed === false) {
      return false
    }

    undoStack.value.push(previous)
    if (undoStack.value.length > HISTORY_LIMIT) {
      undoStack.value.shift()
    }
    redoStack.value = []
    if (selectedNodeKey.value && !findNode(nodes.value, selectedNodeKey.value)) {
      selectedNodeKey.value = null
    }
    if (lastContainerKey && !findNode(nodes.value, lastContainerKey)) {
      lastContainerKey = nodes.value.find((node) => node.type === 'TAB')?.key || null
      if (selectedNodeKey.value) {
        lastContainerKey = closestContainerKey(selectedNodeKey.value)
      }
    }
    mutationVersion += 1
    saveState.value = 'pending'
    applyOptimisticPreview()
    //la paleta puede cambiar aunque la clase seleccionada siga siendo la misma;
    void refreshContextProperties()
    scheduleSave()
    schedulePreview()
    return true
  }

  function addContainer(
    type: Extract<FormNodeType, 'TAB' | 'SECTION' | 'GROUP'>,
    targetParentKey?: string | null,
    targetIndex?: number,
  ): FormNode | null {
    const node = defaultFormNode(type)
    let parentKey = targetParentKey
    if (targetParentKey === undefined) {
      parentKey = null
      if (type !== 'TAB') {
        parentKey = selectedContainerKey()
      }
    }
    let inserted = false
    mutate(() => {
      inserted = insertNode(nodes.value, node, parentKey ?? null, targetIndex)
      return inserted
    })
    if (!inserted) {
      return null
    }
    selectNode(node.key)
    return node
  }

  async function addProperty(
    descriptor: SemanticPropertyDescriptor,
    targetParentKey?: string | null,
    targetIndex?: number,
  ): Promise<FormNode | null> {
    const node = formNodeFromDescriptor(descriptor)
    await populateOwnedRelation(node, descriptor)
    let parentKey = targetParentKey
    if (targetParentKey === undefined) {
      parentKey = selectedContainerKey()
    }
    if (!parentKey) {
      return null
    }
    let inserted = false
    mutate(() => {
      inserted = insertNode(nodes.value, node, parentKey, targetIndex)
      return inserted
    })
    if (!inserted) {
      return null
    }
    selectNode(node.key)
    return node
  }

  async function populateOwnedRelation(
    relationNode: FormNode,
    relation: SemanticPropertyDescriptor,
    classPath: Set<string> = new Set(),
    depth = 0,
  ): Promise<void> {
    const rangeClassIri = relation.rangeClassIri
    if (
      relationNode.type !== 'RELATION' ||
      !rangeClassIri ||
      relationNode.ownership !== 'OWNED' ||
      depth >= MAX_AUTO_EXPANSION_DEPTH ||
      classPath.has(rangeClassIri)
    ) {
      return
    }

    let directProperties: SemanticPropertyDescriptor[]
    try {
      directProperties = await propertiesForClass(rangeClassIri)
    } catch {
      return
    }

    const childDescriptors = directProperties.filter((property) => {
      if (property.kind === 'DATATYPE') {
        return true
      }
      return Boolean(property.rangeClassIri)
    })
    if (!childDescriptors.length) {
      return
    }

    const insertedChildren = childDescriptors.map((descriptor) => ({
      node: formNodeFromDescriptor(descriptor),
      descriptor,
    }))
    relationNode.children = insertedChildren.map((child) => child.node)

    const nextClassPath = new Set(classPath)
    nextClassPath.add(rangeClassIri)
    for (const child of insertedChildren) {
      if (child.node.type !== 'RELATION') {
        continue
      }
      await populateOwnedRelation(child.node, child.descriptor, nextClassPath, depth + 1)
    }
  }

  function updateSelected(patch: Partial<FormNode>): void {
    if (!selectedNode.value) {
      return
    }
    updateNode(selectedNode.value.key, patch)
  }

  function updateNode(key: string, patch: Partial<FormNode>): void {
    const node = findNode(nodes.value, key)
    if (!node) {
      return
    }
    mutate(() => {
      Object.assign(node, patch)
      return true
    })
  }

  function isRemovalLocked(key: string): boolean {
    let compiled: CompiledFormNode | null = null
    if (compiledPreview.value) {
      compiled = findCompiledNode(compiledPreview.value.nodes, key) || null
    }
    if (!compiled) {
      return true
    }
    return containsRequiredSemanticNode(compiled)
  }

  function isDuplicationLocked(key: string): boolean {
    return isRemovalLocked(key)
  }

  function removeNode(key: string): boolean {
    if (isRemovalLocked(key)) {
      return false
    }
    const location = findNodeLocation(nodes.value, key)
    const selectedInside = Boolean(
      location &&
      selectedNodeKey.value &&
      (selectedNodeKey.value === key || findNode(location.node.children, selectedNodeKey.value)),
    )
    //la relación conserva su paleta para permitir volver a agregar el campo;
    const selectParent = !selectedNodeKey.value || selectedInside
    let nextSelection = selectedNodeKey.value
    if (selectParent) {
      nextSelection = location?.parent?.key || null
    }
    return mutate(() => {
      const removed = removeTreeNode(nodes.value, key)
      if (removed && selectParent) {
        selectedNodeKey.value = nextSelection
        lastContainerKey = nextSelection
      }
      return Boolean(removed)
    })
  }

  function duplicateNode(key: string): boolean {
    if (isDuplicationLocked(key)) {
      return false
    }
    return mutate(() => {
      const copy = duplicateTreeNode(nodes.value, key)
      if (copy) {
        selectedNodeKey.value = copy.key
      }
      return Boolean(copy)
    })
  }

  function moveBy(key: string, offset: -1 | 1): void {
    mutate(() => moveNodeByOffset(nodes.value, key, offset))
  }

  function moveNode(key: string, parentKey: string | null, index?: number): boolean {
    let moved = false
    mutate(() => {
      moved = moveTreeNode(nodes.value, key, parentKey, index)
      if (moved) {
        selectedNodeKey.value = key
      }
      return moved
    })
    return moved
  }

  function selectNode(key: string | null): void {
    selectedNodeKey.value = key
    if (key) {
      lastContainerKey = closestContainerKey(key)
    }
    void refreshContextProperties()
  }

  function undo(): void {
    const previous = undoStack.value.at(-1)
    if (!previous || !snapshotKeepsRequiredNodes(previous)) {
      return
    }
    undoStack.value.pop()
    redoStack.value.push(snapshot())
    restore(previous)
    mutationVersion += 1
    saveState.value = 'pending'
    applyOptimisticPreview()
    scheduleSave()
    schedulePreview()
  }

  function redo(): void {
    const next = redoStack.value.at(-1)
    if (!next || !snapshotKeepsRequiredNodes(next)) {
      return
    }
    redoStack.value.pop()
    undoStack.value.push(snapshot())
    restore(next)
    mutationVersion += 1
    saveState.value = 'pending'
    applyOptimisticPreview()
    scheduleSave()
    schedulePreview()
  }

  async function saveNow(): Promise<boolean> {
    if (!detail.value || suppressAutosave) {
      return false
    }
    if (saveTimer) {
      clearTimeout(saveTimer)
      saveTimer = null
    }
    if (activeSave) {
      return activeSave
    }
    const savingVersion = mutationVersion
    saveState.value = 'saving'
    const body: FormDraftRequest = { nodes: cloneFormNodes(nodes.value) }
    const request = api
      .request<FormDefinitionDetail>(
        `/admin/form-definitions/${encodeURIComponent(toValue(formKey))}/draft`,
        { method: 'PUT', body },
      )
      .then((response) => {
        //una respuesta anterior no puede reemplazar un guardado más reciente;
        if (savingVersion !== mutationVersion) {
          return false
        }
        detail.value = response
        saveState.value = 'saved'
        return true
      })
      .catch((caught) => {
        if (savingVersion !== mutationVersion) {
          return false
        }
        lastError.value = caught
        saveState.value = 'error'
        return false
      })
    activeSave = request
    try {
      return await request
    } finally {
      if (activeSave === request) {
        activeSave = null
      }
      if (!suppressAutosave && savingVersion !== mutationVersion && !lastError.value) {
        scheduleSave()
      }
    }
  }

  async function refreshPreview(showPending = true): Promise<void> {
    const requestId = ++previewRequestId
    const requestedMutationVersion = mutationVersion
    if (showPending) {
      previewing.value = true
    }
    try {
      const response = await api.request<FormPreviewResponse>(
        `/admin/form-definitions/${encodeURIComponent(toValue(formKey))}/preview`,
        {
          method: 'POST',
          body: { nodes: cloneFormNodes(nodes.value) } satisfies FormDraftRequest,
          headers: { 'Accept-Language': semanticLanguage.value },
        },
      )
      if (requestId !== previewRequestId || requestedMutationVersion !== mutationVersion) {
        return
      }
      compiledPreview.value = response.form
      issues.value = response.issues || []
    } catch (caught) {
      if (requestId !== previewRequestId || requestedMutationVersion !== mutationVersion) {
        return
      }
      lastError.value = caught
    } finally {
      if (requestId === previewRequestId) {
        previewing.value = false
      }
    }
  }

  async function publish(): Promise<boolean> {
    publishing.value = true
    try {
      if (saveState.value !== 'saved' && !(await saveNow())) {
        return false
      }
      const response = await api.request<FormDefinitionDetail>(
        `/admin/form-definitions/${encodeURIComponent(toValue(formKey))}/publish`,
        { method: 'POST' },
      )
      detail.value = response
      nodes.value = cloneFormNodes(response.draftVersion.nodes || nodes.value)
      await refreshPreview()
      return true
    } catch (caught) {
      lastError.value = caught
      return false
    } finally {
      publishing.value = false
    }
  }

  async function discard(): Promise<boolean> {
    if (saveTimer) {
      clearTimeout(saveTimer)
      saveTimer = null
    }
    //el descarte espera al autoguardado para evitar que su respuesta restaure el borrador;
    suppressAutosave = true
    mutationVersion += 1
    try {
      if (activeSave) {
        await activeSave
      }
      const response = await api.request<FormDefinitionDetail>(
        `/admin/form-definitions/${encodeURIComponent(toValue(formKey))}/draft`,
        { method: 'DELETE' },
      )
      detail.value = response
      nodes.value = cloneFormNodes(response.draftVersion.nodes || [])
      undoStack.value = []
      redoStack.value = []
      saveState.value = 'saved'
      await refreshPreview()
      return true
    } catch (caught) {
      lastError.value = caught
      return false
    } finally {
      suppressAutosave = false
    }
  }

  function scheduleSave(): void {
    if (suppressAutosave) {
      return
    }
    if (saveTimer) {
      clearTimeout(saveTimer)
    }
    saveTimer = setTimeout(() => void saveNow(), 700)
  }

  function schedulePreview(): void {
    if (previewTimer) {
      clearTimeout(previewTimer)
    }
    previewTimer = setTimeout(() => void refreshPreview(false), 320)
  }

  function snapshot(): BuilderSnapshot {
    return {
      nodes: cloneFormNodes(nodes.value),
      selectedNodeKey: selectedNodeKey.value,
    }
  }

  function restore(value: BuilderSnapshot): void {
    nodes.value = cloneFormNodes(value.nodes)
    selectedNodeKey.value = value.selectedNodeKey
    void refreshContextProperties()
  }

  function applyOptimisticPreview(): void {
    if (!detail.value) {
      return
    }
    const existing = new Map<string, CompiledFormNode>()
    collectCompiledNodes(compiledPreview.value?.nodes || [], existing)
    compiledPreview.value = {
      formKey: detail.value.formKey,
      formVersionId: detail.value.draftVersion.id,
      targetClassIri: detail.value.targetClassIri,
      operation: detail.value.operation,
      semanticModelChecksum: detail.value.draftVersion.semanticModelChecksum,
      nodes: compileOptimistically(nodes.value, detail.value.targetClassIri, existing),
    }
  }

  function compileOptimistically(
    source: FormNode[],
    contextClassIri: string,
    existing: Map<string, CompiledFormNode>,
  ): CompiledFormNode[] {
    return source.map((node) => {
      const previous = existing.get(node.key)
      let semantic = null
      if (node.propertyIri) {
        semantic = previous?.semantic || knownProperties.value[node.propertyIri] || null
      }
      let childContext = contextClassIri
      if (node.type === 'RELATION' && semantic?.rangeClassIri) {
        childContext = semantic.rangeClassIri
      }
      return {
        ...node,
        condition: node.condition || null,
        semantic,
        contextClassIri,
        children: compileOptimistically(node.children, childContext, existing),
      }
    })
  }

  function collectCompiledNodes(source: CompiledFormNode[], target: Map<string, CompiledFormNode>): void {
    for (const node of source) {
      target.set(node.key, node)
      collectCompiledNodes(node.children, target)
    }
  }

  function snapshotKeepsRequiredNodes(candidate: BuilderSnapshot): boolean {
    const requiredKeys = new Set<string>()
    collectRequiredNodeKeys(compiledPreview.value?.nodes || [], requiredKeys)
    if (!requiredKeys.size) {
      return true
    }
    const candidateKeys = new Set<string>()
    collectNodeKeys(candidate.nodes, candidateKeys)
    return [...requiredKeys].every((key) => candidateKeys.has(key))
  }

  function collectRequiredNodeKeys(source: CompiledFormNode[], target: Set<string>): void {
    for (const node of source) {
      if (node.semantic?.required === true) {
        target.add(node.key)
      }
      collectRequiredNodeKeys(node.children, target)
    }
  }

  function collectNodeKeys(source: FormNode[], target: Set<string>): void {
    for (const node of source) {
      target.add(node.key)
      collectNodeKeys(node.children, target)
    }
  }

  function selectedContainerKey(): string | null {
    const selected = selectedNode.value
    if (selected && ['TAB', 'SECTION', 'GROUP', 'RELATION'].includes(selected.type)) {
      return selected.key
    }
    if (!selectedNodeKey.value) {
      if (lastContainerKey && findNode(nodes.value, lastContainerKey)) {
        return lastContainerKey
      }
      return nodes.value.find((node) => node.type === 'TAB')?.key || null
    }
    const chain = findParentChain(nodes.value, selectedNodeKey.value)
    return (
      [...chain].reverse().find((node) => ['TAB', 'SECTION', 'GROUP', 'RELATION'].includes(node.type))?.key ||
      null
    )
  }

  function closestContainerKey(key: string): string | null {
    const selected = findNode(nodes.value, key)
    if (selected && ['TAB', 'SECTION', 'GROUP', 'RELATION'].includes(selected.type)) {
      return selected.key
    }
    return (
      [...findParentChain(nodes.value, key)]
        .reverse()
        .find((node) => ['TAB', 'SECTION', 'GROUP', 'RELATION'].includes(node.type))?.key || null
    )
  }

  function propertyForContext(propertyIri: string): SemanticPropertyDescriptor | undefined {
    return knownProperties.value[propertyIri]
  }

  watch(semanticLanguage, () => {
    classPropertyCache.clear()
    void Promise.all([refreshRoots(), refreshContextProperties()])
    schedulePreview()
  })

  onBeforeUnmount(() => {
    if (saveTimer) {
      clearTimeout(saveTimer)
    }
    if (previewTimer) {
      clearTimeout(previewTimer)
    }
  })

  return {
    detail,
    nodes,
    compiledPreview,
    issues,
    roots,
    contextProperties,
    selectedNodeKey,
    selectedNode,
    selectedContextIri,
    loading,
    previewing,
    publishing,
    saveState,
    lastError,
    canUndo,
    canRedo,
    load,
    refreshContextProperties,
    refreshPreview,
    addContainer,
    addProperty,
    updateSelected,
    updateNode,
    isRemovalLocked,
    isDuplicationLocked,
    removeNode,
    duplicateNode,
    moveBy,
    moveNode,
    selectNode,
    undo,
    redo,
    saveNow,
    publish,
    discard,
  }
}

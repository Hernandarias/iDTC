import type { CompiledFormNode, FormNode, FormNodeType } from '~/types/forms'
import type { SemanticPropertyDescriptor } from '~/types/semantic'
import { clonePlain } from '~/utils/clone'
import { relationUsesReferenceInput, semanticDatatypeName } from '~/utils/semantic-input'

const CONTAINER_TYPES = new Set<FormNodeType>(['TAB', 'SECTION', 'GROUP', 'RELATION'])

export interface FormNodeLocation {
  node: FormNode
  parent: FormNode | null
  siblings: FormNode[]
  index: number
}

export function cloneFormNodes(nodes: FormNode[]): FormNode[] {
  return clonePlain(nodes)
}

function createNodeKey(prefix = 'node'): string {
  if (typeof crypto !== 'undefined' && 'randomUUID' in crypto) {
    return `${prefix}-${crypto.randomUUID()}`
  }
  return `${prefix}-${Date.now()}-${Math.random().toString(36).slice(2, 9)}`
}

export function defaultFormNode(type: FormNodeType): FormNode {
  const keyPrefix = type.toLocaleLowerCase()
  let title: string | null = null
  let icon: string | null = null
  let renderMode: FormNode['renderMode'] = null

  if (type === 'TAB' || type === 'SECTION' || type === 'GROUP') {
    title = ''
  }
  if (type === 'TAB') {
    icon = 'description'
  }
  if (type === 'RELATION') {
    renderMode = 'CARDS'
  }

  return {
    key: createNodeKey(keyPrefix),
    type,
    title,
    propertyIri: null,
    description: null,
    icon,
    layout: { desktop: 12, tablet: 12, mobile: 12 },
    renderMode,
    collapsible: type === 'SECTION' || type === 'GROUP',
    initiallyCollapsed: false,
    readOnly: false,
    managedBySystem: false,
    hiddenWhenManaged: true,
    condition: null,
    defaultValue: null,
    defaultExpression: null,
    systemExpression: null,
    ownership: null,
    catalogSource: null,
    autoCreate: false,
    recommendation: null,
    itemLabel: null,
    itemLabelTranslations: null,
    children: [],
  }
}

export function formNodeFromDescriptor(descriptor: SemanticPropertyDescriptor): FormNode {
  let type: FormNodeType = 'PROPERTY'
  if (descriptor.kind === 'OBJECT') {
    type = 'RELATION'
  }

  const node = defaultFormNode(type)
  node.propertyIri = descriptor.iri
  node.managedBySystem = descriptor.systemManaged
  node.readOnly = descriptor.systemManaged || descriptor.editable === false
  if (descriptor.systemManaged && descriptor.kind === 'DATATYPE') {
    const datatype = semanticDatatypeName(descriptor.datatype)
    if (datatype === 'datetime' || datatype === 'datetimestamp') {
      node.systemExpression = { kind: 'CURRENT_DATETIME' }
    } else if (datatype === 'date') {
      node.systemExpression = { kind: 'CURRENT_DATE' }
    } else if (datatype === 'gyear') {
      node.systemExpression = { kind: 'CURRENT_YEAR' }
    }
  }

  if (
    descriptor.kind === 'DATATYPE' &&
    descriptor.required &&
    !descriptor.systemManaged &&
    descriptor.editable !== false &&
    semanticDatatypeName(descriptor.datatype) === 'boolean'
  ) {
    node.defaultValue = false
  }

  if (type !== 'RELATION') {
    return node
  }

  node.ownership = descriptor.ownership
  if (descriptor.ownership === 'UNSPECIFIED') {
    node.ownership = null
  }
  if (node.ownership === 'REFERENCE') {
    node.catalogSource = descriptor.catalogSource?.toLocaleUpperCase() || null
    if (!node.catalogSource && descriptor.options.length) {
      node.catalogSource = 'ONTOLOGY'
    }
  }
  if (relationUsesReferenceInput(descriptor, node.ownership)) {
    node.renderMode = null
  } else {
    node.renderMode = normalizedRenderMode(descriptor.allowedRenderModes[0])
  }
  return node
}

function normalizedRenderMode(value: string | null | undefined): FormNode['renderMode'] {
  const normalized = value?.trim().toLocaleUpperCase()
  if (
    normalized === 'CARDS' ||
    normalized === 'ACCORDION' ||
    normalized === 'INLINE' ||
    normalized === 'TABLE' ||
    normalized === 'MODAL'
  ) {
    return normalized
  }
  return 'CARDS'
}

export function findNodeLocation(
  nodes: FormNode[],
  key: string,
  parent: FormNode | null = null,
): FormNodeLocation | null {
  for (let index = 0; index < nodes.length; index += 1) {
    const node = nodes[index]
    if (!node) {
      continue
    }
    if (node.key === key) {
      return { node, parent, siblings: nodes, index }
    }
    const child = findNodeLocation(node.children, key, node)
    if (child) {
      return child
    }
  }
  return null
}

export function findNode(nodes: FormNode[], key: string): FormNode | null {
  return findNodeLocation(nodes, key)?.node || null
}

export function findParentChain(nodes: FormNode[], key: string, chain: FormNode[] = []): FormNode[] {
  for (const node of nodes) {
    if (node.key === key) {
      return chain
    }
    const found = findParentChain(node.children, key, [...chain, node])
    if (found.length || node.children.some((child) => child.key === key)) {
      return found
    }
  }
  return []
}

export function isContainerNode(node: FormNode): boolean {
  return CONTAINER_TYPES.has(node.type)
}

function canContainNode(parent: FormNode | null, child: FormNode): boolean {
  if (!parent) {
    return child.type === 'TAB'
  }
  if (!isContainerNode(parent)) {
    return false
  }
  if (child.type === 'TAB') {
    return false
  }
  return true
}

export function insertNode(
  nodes: FormNode[],
  node: FormNode,
  parentKey: string | null,
  index?: number,
): boolean {
  if (!parentKey) {
    if (!canContainNode(null, node)) {
      return false
    }
    nodes.splice(index ?? nodes.length, 0, node)
    return true
  }
  const parent = findNode(nodes, parentKey)
  if (!parent || !canContainNode(parent, node)) {
    return false
  }
  parent.children.splice(index ?? parent.children.length, 0, node)
  return true
}

export function removeNode(nodes: FormNode[], key: string): FormNode | null {
  const location = findNodeLocation(nodes, key)
  if (!location) {
    return null
  }
  const [removed] = location.siblings.splice(location.index, 1)
  return removed || null
}

export function moveNode(nodes: FormNode[], key: string, parentKey: string | null, index?: number): boolean {
  const original = cloneFormNodes(nodes)
  const originalLocation = findNodeLocation(nodes, key)
  const originalParentKey = originalLocation?.parent?.key || null
  let adjustedIndex = index
  if (
    index !== undefined &&
    originalLocation &&
    originalParentKey === parentKey &&
    originalLocation.index < index
  ) {
    adjustedIndex = index - 1
  }
  const node = removeNode(nodes, key)
  if (
    !node ||
    findNode(node.children, parentKey || '') ||
    !insertNode(nodes, node, parentKey, adjustedIndex)
  ) {
    nodes.splice(0, nodes.length, ...original)
    return false
  }
  return true
}

export function moveNodeByOffset(nodes: FormNode[], key: string, offset: -1 | 1): boolean {
  const location = findNodeLocation(nodes, key)
  if (!location) {
    return false
  }
  const nextIndex = location.index + offset
  if (nextIndex < 0 || nextIndex >= location.siblings.length) {
    return false
  }
  const [node] = location.siblings.splice(location.index, 1)
  if (!node) {
    return false
  }
  location.siblings.splice(nextIndex, 0, node)
  return true
}

export function duplicateNode(nodes: FormNode[], key: string): FormNode | null {
  const location = findNodeLocation(nodes, key)
  if (!location) {
    return null
  }
  const copy = cloneWithFreshKeys(location.node)
  location.siblings.splice(location.index + 1, 0, copy)
  return copy
}

export function containsRequiredSemanticNode(node: CompiledFormNode): boolean {
  if (node.semantic?.required === true) {
    return true
  }
  return node.children.some(containsRequiredSemanticNode)
}

function cloneWithFreshKeys(node: FormNode): FormNode {
  const copy = clonePlain(node)
  copy.key = createNodeKey(copy.type.toLocaleLowerCase())
  copy.children = copy.children.map(cloneWithFreshKeys)
  return copy
}

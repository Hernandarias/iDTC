import type { CompiledFormNode, FormNodeType } from '~/types/forms'
import { localizedNodeDescription, localizedNodeTitle } from '~/utils/form-node-localization'
import { stripInlineMarkdownLinks } from '~/utils/form-rich-text'

export interface FormExportTreeNode {
  key: string
  type: FormNodeType
  title: string
  description?: string
  propertyIri?: string | null
  icon?: string | null
  depth: number
  parentKey: string | null
  children: FormExportTreeNode[]
  isContainer: boolean
}

export function buildExportTree(
  nodes: CompiledFormNode[],
  locale: string,
  depth = 0,
  parentKey: string | null = null,
  t?: (key: string) => string,
): FormExportTreeNode[] {
  const result: FormExportTreeNode[] = []

  for (const node of nodes) {
    if (node.managedBySystem && node.hiddenWhenManaged) {
      continue
    }

    let title = localizedNodeTitle(node, locale)
    if (!title.trim() && node.semantic?.label) {
      title = node.semantic.label
    }
    if (!title.trim()) {
      if (node.type === 'TAB' && t) {
        title = t('forms.runtime.untitledTab')
      } else if (node.propertyIri) {
        if (node.propertyIri.includes('#')) {
          title = node.propertyIri.split('#')[1] || node.key
        } else {
          title = node.propertyIri.split('/').pop() || node.key
        }
      } else {
        title = node.key
      }
    }

    const description = stripInlineMarkdownLinks(localizedNodeDescription(node, locale))
    let isContainer = false
    if (node.type === 'TAB' || node.type === 'SECTION' || node.type === 'GROUP') {
      isContainer = true
    } else if (node.type === 'RELATION' && node.children.length > 0) {
      isContainer = true
    }

    let childNodes: FormExportTreeNode[] = []
    if (node.children && node.children.length > 0) {
      childNodes = buildExportTree(node.children, locale, depth + 1, node.key, t)
    }

    result.push({
      key: node.key,
      type: node.type,
      title,
      description: description || undefined,
      propertyIri: node.propertyIri,
      icon: node.icon,
      depth,
      parentKey,
      children: childNodes,
      isContainer,
    })
  }

  return result
}

export function collectAllNodeKeys(tree: FormExportTreeNode[]): Set<string> {
  const keys = new Set<string>()
  function traverse(items: FormExportTreeNode[]) {
    for (const item of items) {
      keys.add(item.key)
      if (item.children.length > 0) {
        traverse(item.children)
      }
    }
  }
  traverse(tree)
  return keys
}

export function toggleNodeSelection(
  tree: FormExportTreeNode[],
  currentSelection: Set<string>,
  targetKey: string,
  targetChecked: boolean,
): Set<string> {
  const next = new Set(currentSelection)
  const nodeMap = new Map<string, FormExportTreeNode>()
  const parentMap = new Map<string, string>()

  function indexTree(items: FormExportTreeNode[], parentKey: string | null) {
    for (const item of items) {
      nodeMap.set(item.key, item)
      if (parentKey) {
        parentMap.set(item.key, parentKey)
      }
      if (item.children.length > 0) {
        indexTree(item.children, item.key)
      }
    }
  }
  indexTree(tree, null)

  const target = nodeMap.get(targetKey)
  if (!target) {
    return next
  }

  if (targetChecked) {
    next.add(targetKey)

    function checkDescendants(node: FormExportTreeNode) {
      for (const child of node.children) {
        next.add(child.key)
        checkDescendants(child)
      }
    }
    checkDescendants(target)

    let currentParentKey = parentMap.get(targetKey)
    while (currentParentKey) {
      next.add(currentParentKey)
      currentParentKey = parentMap.get(currentParentKey)
    }
  } else {
    next.delete(targetKey)

    function uncheckDescendants(node: FormExportTreeNode) {
      for (const child of node.children) {
        next.delete(child.key)
        uncheckDescendants(child)
      }
    }
    uncheckDescendants(target)
  }

  return next
}

export function isNodeDisabled(nodeKey: string, selection: Set<string>, tree: FormExportTreeNode[]): boolean {
  const parentMap = new Map<string, string>()
  function indexParents(items: FormExportTreeNode[], parentKey: string | null) {
    for (const item of items) {
      if (parentKey) {
        parentMap.set(item.key, parentKey)
      }
      if (item.children.length > 0) {
        indexParents(item.children, item.key)
      }
    }
  }
  indexParents(tree, null)

  let parent = parentMap.get(nodeKey)
  while (parent) {
    if (!selection.has(parent)) {
      return true
    }
    parent = parentMap.get(parent)
  }
  return false
}

export function flattenExportTree(tree: FormExportTreeNode[]): FormExportTreeNode[] {
  const result: FormExportTreeNode[] = []
  function traverse(items: FormExportTreeNode[]) {
    for (const item of items) {
      result.push(item)
      if (item.children.length > 0) {
        traverse(item.children)
      }
    }
  }
  traverse(tree)
  return result
}

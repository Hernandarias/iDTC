import type { CompiledFormNode, FormIssue } from '~/types/forms'
import type { SemanticValidationResult } from '~/types/program'
import type { SemanticResourceSubmission } from '~/types/semantic'
import { localizedNodeItemLabel, localizedNodeTitle } from '~/utils/form-node-localization'

function validationResultToFormIssue(issue: SemanticValidationResult): FormIssue {
  return {
    code: 'SHACL_VALIDATION',
    severity: issue.severity,
    message: issue.message,
    nodeKey: issue.nodeKey,
    dataPath: issue.dataPath,
    propertyIri: issue.path,
  }
}

export function mergeFormIssues(
  submissionIssues: FormIssue[],
  publicationIssues: SemanticValidationResult[],
): FormIssue[] {
  const merged: FormIssue[] = []
  const seen = new Set<string>()
  for (const issue of [...submissionIssues, ...publicationIssues.map(validationResultToFormIssue)]) {
    const key = [
      issue.severity,
      issue.nodeKey || '',
      issue.propertyIri || '',
      JSON.stringify(issue.dataPath || []),
      issue.message.trim(),
    ].join('|')
    if (seen.has(key)) {
      continue
    }
    seen.add(key)
    merged.push(issue)
  }
  return merged
}

export function formIssueToValidationResult(issue: FormIssue): SemanticValidationResult {
  return {
    severity: issue.severity,
    message: issue.message,
    path: issue.propertyIri || null,
    focusNode: null,
    nodeKey: issue.nodeKey,
    dataPath: issue.dataPath,
  }
}

export function formIssueLocation(
  issue: FormIssue,
  nodes: CompiledFormNode[],
  root: SemanticResourceSubmission,
): { nodeKey: string; resourceIds: string[] } | null {
  const node = findIssueNode(nodes, issue)
  if (!node) {
    return null
  }
  const resourceIds: string[] = []
  let current: unknown = root
  for (const segment of issue.dataPath || []) {
    if (segment === 'root') {
      continue
    }
    if (typeof current !== 'object' || current === null) {
      break
    }
    if (Array.isArray(current)) {
      if (typeof segment !== 'number') {
        break
      }
      current = current[segment]
    } else {
      const value = current as Record<string, unknown>
      if (segment === 'resource') {
        current = value.resource
        const resource = current as SemanticResourceSubmission | undefined
        if (resource?.id) {
          resourceIds.push(resource.id)
        }
      } else if (typeof segment === 'string') {
        const properties = value.properties as Record<string, unknown> | undefined
        current = properties?.[segment] ?? value[segment]
      }
    }
  }
  return { nodeKey: node.key, resourceIds }
}

function findIssueNode(nodes: CompiledFormNode[], issue: FormIssue): CompiledFormNode | null {
  for (const node of nodes) {
    if (issue.nodeKey && node.key === issue.nodeKey) {
      return node
    }
    if (!issue.nodeKey && issue.propertyIri === (node.propertyIri || node.semantic?.iri)) {
      return node
    }
    const child = findIssueNode(node.children || [], issue)
    if (child) {
      return child
    }
  }
  return null
}

export function contextualValidationMessage(
  issue: SemanticValidationResult,
  nodes: CompiledFormNode[],
  locale: string,
  fallback: string,
): string {
  let nodePath: CompiledFormNode[] = []
  if (issue.nodeKey) {
    nodePath = findNodePath(nodes, issue.nodeKey)
  }
  const labels: string[] = []
  const itemIndexes = (issue.dataPath || []).filter((segment) => typeof segment === 'number')
  let relationIndex = 0
  for (const node of nodePath) {
    const label = localizedNodeTitle(node, locale) || node.semantic?.label || ''
    if (label && labels.at(-1) !== label) {
      labels.push(label)
    }
    if (node.type !== 'RELATION') {
      continue
    }
    const itemIndex = itemIndexes[relationIndex++]
    if (typeof itemIndex !== 'number') {
      continue
    }
    const itemLabel = localizedNodeItemLabel(node, locale) || label
    if (itemLabel) {
      labels.push(`${itemLabel} ${itemIndex + 1}`)
    }
  }
  const message = issue.message?.trim() || fallback
  if (!labels.length) {
    return message
  }
  return `${labels.join(' › ')}: ${message}`
}

function findNodePath(nodes: CompiledFormNode[], nodeKey: string): CompiledFormNode[] {
  for (const node of nodes) {
    if (node.key === nodeKey) {
      return [node]
    }
    const childPath = findNodePath(node.children || [], nodeKey)
    if (childPath.length) {
      return [node, ...childPath]
    }
  }
  return []
}

export function localizedSubmissionIssue(
  issue: FormIssue,
  nodes: CompiledFormNode[],
  translate: (key: string, params?: Record<string, string | number>) => string,
): FormIssue {
  const descriptor = findIssueNode(nodes, issue)?.semantic
  if (!descriptor) {
    return issue
  }
  let key = ''
  const params: Record<string, string | number> = {}
  if (issue.code === 'SUBMISSION_LITERAL_DATATYPE_INVALID') {
    const datatype = descriptor.datatype?.split('#').pop()?.toLowerCase()
    if (datatype === 'positiveinteger') {
      key = 'positiveInteger'
    } else if (datatype === 'nonnegativeinteger') {
      key = 'nonNegativeInteger'
    } else if (datatype === 'anyuri') {
      key = 'uri'
    } else if (['integer', 'int', 'long'].includes(datatype || '')) {
      key = 'integer'
    }
  } else if (issue.code === 'SUBMISSION_LITERAL_BELOW_MINIMUM' && descriptor.minInclusive != null) {
    key = 'minimum'
    params.limit = descriptor.minInclusive
  } else if (issue.code === 'SUBMISSION_LITERAL_ABOVE_MAXIMUM' && descriptor.maxInclusive != null) {
    key = 'maximum'
    params.limit = descriptor.maxInclusive
  }
  if (!key) {
    return issue
  }
  return { ...issue, message: translate(`forms.runtime.validation.${key}`, params) }
}

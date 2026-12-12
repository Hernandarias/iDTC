import type { SemanticPropertyDescriptor, SemanticValueSubmission } from '~/types/semantic'

function formatTemporalLiteral(literal: string, locale: string): string | null {
  if (/^\d{4}-\d{2}-\d{2}$/.test(literal)) {
    try {
      const [year, month, day] = literal.split('-').map(Number)
      if (year === undefined || month === undefined || day === undefined) {
        return literal
      }
      const date = new Date(year, month - 1, day)
      return date.toLocaleDateString(locale, { year: 'numeric', month: 'long', day: 'numeric' })
    } catch {
      return literal
    }
  }
  if (/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}/.test(literal)) {
    try {
      const date = new Date(literal)
      return date.toLocaleDateString(locale, {
        year: 'numeric',
        month: 'short',
        day: 'numeric',
        hour: '2-digit',
        minute: '2-digit',
      })
    } catch {
      return literal
    }
  }
  return null
}

function formatLiteralValue(
  literal: string | number | boolean | null | undefined,
  descriptor: SemanticPropertyDescriptor | null | undefined,
  locale: string,
  fallbackEmpty: string,
  t?: (key: string) => string,
): string {
  if (literal === null || literal === undefined || literal === '') {
    return fallbackEmpty
  }

  if (typeof literal === 'boolean') {
    if (t) {
      if (literal) {
        return t('forms.runtime.yes')
      }
      return t('forms.runtime.no')
    }
    return String(literal)
  }

  if (descriptor?.options && descriptor.options.length > 0) {
    const match = descriptor.options.find(
      (option) => String(option.value) === String(literal) || option.iri === String(literal),
    )
    if (match && match.label) {
      return match.label
    }
  }

  if (typeof literal === 'string') {
    const formattedTemporal = formatTemporalLiteral(literal, locale)
    if (formattedTemporal !== null) {
      return formattedTemporal
    }
  }

  return String(literal)
}

function formatReferenceValue(
  referenceIri: string | null | undefined,
  descriptor: SemanticPropertyDescriptor | null | undefined,
  labelMap: Map<string, string> | Record<string, string> | undefined,
  fallbackEmpty: string,
): string {
  if (!referenceIri) {
    return fallbackEmpty
  }

  if (labelMap) {
    let resolved: string | undefined
    if (labelMap instanceof Map) {
      resolved = labelMap.get(referenceIri)
    } else {
      resolved = labelMap[referenceIri]
    }
    if (resolved && resolved.trim()) {
      return resolved
    }
  }

  if (descriptor?.options && descriptor.options.length > 0) {
    const match = descriptor.options.find(
      (option) => option.value === referenceIri || option.iri === referenceIri,
    )
    if (match && match.label) {
      return match.label
    }
  }

  const isUuid = /^[0-9a-fA-F-]{36}$/.test(referenceIri)
  if (!isUuid) {
    let localName = ''
    if (referenceIri.includes('#')) {
      localName = referenceIri.split('#')[1] || ''
    } else if (referenceIri.includes('/')) {
      localName = referenceIri.split('/').pop() || ''
    }
    if (localName && !/^[0-9a-fA-F-]{36}$/.test(localName)) {
      return localName
    }
  }

  return referenceIri
}

function formatSemanticValue(
  value: SemanticValueSubmission | undefined | null,
  descriptor?: SemanticPropertyDescriptor | null,
  locale = 'es-UY',
  labelMap?: Map<string, string> | Record<string, string>,
  t?: (key: string) => string,
): string {
  let fallbackEmpty = '—'
  if (t) {
    fallbackEmpty = t('common.notAvailable')
  }

  if (!value) {
    return fallbackEmpty
  }

  if (value.kind === 'LITERAL') {
    return formatLiteralValue(value.literal, descriptor, locale, fallbackEmpty, t)
  }

  if (value.kind === 'REFERENCE') {
    return formatReferenceValue(value.referenceIri, descriptor, labelMap, fallbackEmpty)
  }

  return fallbackEmpty
}

export function formatSemanticValues(
  values: SemanticValueSubmission[] | undefined | null,
  descriptor?: SemanticPropertyDescriptor | null,
  locale = 'es-UY',
  labelMap?: Map<string, string> | Record<string, string>,
  t?: (key: string) => string,
): string {
  let fallbackEmpty = '—'
  if (t) {
    fallbackEmpty = t('common.notAvailable')
  }

  if (!values || values.length === 0) {
    return fallbackEmpty
  }
  const nonResources = values.filter((value) => value.kind !== 'EMBEDDED_RESOURCE')
  if (nonResources.length === 0) {
    return fallbackEmpty
  }
  const formatted = nonResources
    .map((value) => formatSemanticValue(value, descriptor, locale, labelMap, t))
    .filter((text) => text !== fallbackEmpty && text !== '—')
    .join(', ')
  if (formatted) {
    return formatted
  }
  return fallbackEmpty
}

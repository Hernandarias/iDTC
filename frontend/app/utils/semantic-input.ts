import type { SemanticLiteral, SemanticOwnership, SemanticPropertyDescriptor } from '~/types/semantic'

export type SemanticScalarInputKind =
  'boolean' | 'date' | 'datetime-local' | 'file-reference' | 'number' | 'textarea' | 'text' | 'url'

const NUMERIC_DATATYPES = new Set([
  'byte',
  'decimal',
  'double',
  'float',
  'int',
  'integer',
  'long',
  'negativeinteger',
  'nonnegativeinteger',
  'nonpositiveinteger',
  'positiveinteger',
  'short',
  'unsignedbyte',
  'unsignedint',
  'unsignedlong',
  'unsignedshort',
])

const CHOICE_HINTS = ['combobox', 'multiselect', 'radio', 'referenceselector', 'select']

export function semanticInputHint(value: string | null | undefined): string {
  if (!value) {
    return ''
  }
  const iriLocalName = value.split(/[/#]/).pop() || value
  const local = iriLocalName.split(':').pop() || iriLocalName
  return local.replace(/[^a-z0-9]/gi, '').toLocaleLowerCase()
}

export function semanticDatatypeName(value: string | null | undefined): string {
  if (!value) {
    return ''
  }
  const iriLocalName = value.split(/[/#]/).pop() || value
  const local = iriLocalName.split(':').pop() || iriLocalName
  return local.toLocaleLowerCase()
}

export function isSemanticNumericDatatype(value: string | null | undefined): boolean {
  return NUMERIC_DATATYPES.has(semanticDatatypeName(value))
}

export function semanticScalarInputKind(descriptor: SemanticPropertyDescriptor): SemanticScalarInputKind {
  const hint = semanticInputHint(descriptor.suggestedWidget)
  const datatype = semanticDatatypeName(descriptor.datatype)

  if (hint.includes('textarea') || hint.includes('richtext')) {
    return 'textarea'
  }
  if (hint.includes('boolean') || datatype === 'boolean') {
    return 'boolean'
  }
  if (hint.includes('number') || isSemanticNumericDatatype(datatype)) {
    return 'number'
  }
  if (hint.includes('datetime') || datatype === 'datetime' || datatype === 'datetimestamp') {
    return 'datetime-local'
  }
  if (hint.includes('date') || datatype === 'date') {
    return 'date'
  }
  if (hint.includes('file')) {
    return 'file-reference'
  }
  if (hint.includes('url') || hint.includes('link') || datatype === 'anyuri') {
    return 'url'
  }
  return 'text'
}

export function usesSemanticChoiceInput(descriptor: SemanticPropertyDescriptor): boolean {
  if (descriptor.kind === 'OBJECT') {
    return true
  }
  if (descriptor.options.length > 0) {
    return true
  }
  const hint = semanticInputHint(descriptor.suggestedWidget)
  return CHOICE_HINTS.some((value) => hint.includes(value))
}

//los catálogos se seleccionan por referencia; los recursos propios permanecen editables;
export function relationUsesReferenceInput(
  descriptor: SemanticPropertyDescriptor,
  ownership?: SemanticOwnership | null,
): boolean {
  const effectiveOwnership = ownership || descriptor.ownership
  if (effectiveOwnership === 'REFERENCE') {
    return true
  }
  if (effectiveOwnership === 'OWNED') {
    return false
  }
  return descriptor.options.length > 0
}

export function semanticInputType(kind: string): string {
  if (kind === 'number') {
    return 'number'
  }
  if (kind === 'date' || kind === 'datetime-local') {
    return kind
  }
  if (kind === 'url' || kind === 'file-reference') {
    return 'url'
  }
  return 'text'
}

export function emptySemanticLiteral(kind: string): SemanticLiteral {
  if (kind === 'boolean') {
    return false
  }
  if (kind === 'number') {
    return 0
  }
  return ''
}

export function semanticLiteralFromEvent(event: Event, kind: string): SemanticLiteral {
  const target = event.target as HTMLInputElement
  if (kind === 'boolean') {
    return target.checked
  }
  if (kind === 'number') {
    if (target.value === '') {
      return 0
    }
    return Number(target.value)
  }
  return target.value
}

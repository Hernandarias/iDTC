import type { CompiledForm, CompiledFormNode } from '../../app/types/forms'
import type { SemanticResourceSubmission } from '../../app/types/semantic'

type FieldOptions = Partial<CompiledFormNode> & { applicableClassIris?: string[] }

export function field(key: string, options: FieldOptions = {}): CompiledFormNode {
  const { applicableClassIris, ...overrides } = options
  return {
    key,
    type: 'PROPERTY',
    title: key,
    contextClassIri: 'urn:Item',
    propertyIri: `urn:${key}`,
    layout: { desktop: 12, tablet: 12, mobile: 12 },
    children: [],
    semantic: {
      iri: `urn:${key}`,
      label: key,
      description: '',
      kind: 'DATATYPE',
      datatype: 'http://www.w3.org/2001/XMLSchema#positiveInteger',
      minCount: 0,
      required: false,
      multiple: false,
      systemManaged: false,
      ownership: 'UNSPECIFIED',
      options: [],
      allowedRenderModes: [],
      applicableClassIris,
    },
    ...overrides,
  }
}

export function tab(key: string, children: CompiledFormNode[]): CompiledFormNode {
  return field(key, { type: 'TAB', propertyIri: null, semantic: null, children })
}

export function form(nodes: CompiledFormNode[]): CompiledForm {
  return {
    formKey: 'test-form',
    formVersionId: 1,
    targetClassIri: 'urn:Item',
    operation: 'EDIT',
    semanticModelChecksum: 'test',
    nodes,
  }
}

export function item(id: string, hours = 1): SemanticResourceSubmission {
  return { id, classIri: 'urn:Item', properties: { 'urn:hours': [{ kind: 'LITERAL', literal: hours }] } }
}

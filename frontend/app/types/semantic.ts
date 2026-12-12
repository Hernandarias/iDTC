export type SemanticPropertyKind = 'DATATYPE' | 'OBJECT'
export type SemanticOwnership = 'OWNED' | 'REFERENCE' | 'UNSPECIFIED'
export type SemanticValueKind = 'LITERAL' | 'REFERENCE' | 'EMBEDDED_RESOURCE'
export type SemanticLiteral = string | number | boolean

export interface SemanticOption {
  value: string
  label: string
  description?: string | null
  iri?: string | null
}

export interface SemanticClassOption {
  iri: string
  label: string
  description?: string | null
}

export type SemanticCondition =
  | {
      operator: 'CLASS_EQUALS'
      value: string
    }
  | {
      operator: 'AND' | 'OR'
      conditions: SemanticCondition[]
    }
  | {
      operator: 'NOT'
      condition: SemanticCondition
    }
  | {
      operator: 'EQUALS' | 'NOT_EQUALS' | 'IN'
      propertyIri: string
      value: SemanticLiteral | SemanticLiteral[]
    }
  | {
      operator: 'EXISTS' | 'NOT_EXISTS'
      propertyIri: string
    }

export interface SemanticPropertyDescriptor {
  iri: string
  label: string
  description: string
  kind: SemanticPropertyKind
  datatype?: string | null
  rangeClassIri?: string | null
  minCount: number
  maxCount?: number | null
  required: boolean
  multiple: boolean
  systemManaged: boolean

  editable?: boolean
  //la creación puede permitir editar un valor que después será inmutable;
  editableOnCreate?: boolean | null
  ownership: SemanticOwnership
  //la pista visual no reemplaza el tipo semántico ni sus opciones;
  suggestedWidget?: string | null
  options: SemanticOption[]
  allowedRenderModes: string[]
  allowedClasses?: SemanticClassOption[]
  applicableClassIris?: string[]
  catalogSource?: string | null
  displayPropertyIri?: string | null
  pattern?: string | null
  minInclusive?: number | null
  maxInclusive?: number | null
  minLength?: number | null
  maxLength?: number | null
}

export interface SemanticClassDescriptor {
  iri: string
  label: string
  description: string
  formRoot: boolean
  properties: SemanticPropertyDescriptor[]
}

export interface SemanticLiteralValue {
  kind: 'LITERAL'
  literal: SemanticLiteral
}

export interface SemanticReferenceValue {
  kind: 'REFERENCE'
  referenceIri: string
}

export interface SemanticEmbeddedResourceValue {
  kind: 'EMBEDDED_RESOURCE'
  resource: SemanticResourceSubmission
}

export type SemanticValueSubmission =
  SemanticLiteralValue | SemanticReferenceValue | SemanticEmbeddedResourceValue

export interface SemanticResourceSubmission {
  id?: string | null
  //la identidad de origen permite emparejar recursos clonados aunque cambien de posición;
  sourceId?: string | null
  classIri: string
  properties: Record<string, SemanticValueSubmission[]>
}

//el puntaje de ajuste y la inferencia exacta representan garantías distintas;
export interface OntologyRecommendationCriterion {
  propertyIri: string
  label: string
  submittedValues: string[]
  expectedValues: string[]
  submittedSemanticValues: OntologyRecommendationSemanticValue[]
  expectedSemanticValues: OntologyRecommendationSemanticValue[]
}

export interface OntologyRecommendationSemanticValue {
  kind: 'LITERAL' | 'REFERENCE'
  value: string
  display: string
}

export interface OntologyRecommendation {
  iri: string
  key: string
  label: string
  description?: string | null
  inferredByReasoner: boolean
  applicationScorePercentage: number
  matchedCriteria: OntologyRecommendationCriterion[]
  missingCriteria: OntologyRecommendationCriterion[]
}

export interface OntologyRecommendationResponse {
  ontologyRelease: string
  targetClassIri: string
  inferenceEngine: string
  scoringMethod: string
  recommendations: OntologyRecommendation[]
}

export interface FormSubmissionRequest {
  formVersionId: number
  root: SemanticResourceSubmission
}

export interface VersionedFormSubmissionRequest extends FormSubmissionRequest {
  expectedContentVersion: number
}

export interface SemanticDataPathSegment {
  nodeKey: string
  index?: number | null
}

export type SemanticDataPath = Array<string | number | SemanticDataPathSegment>

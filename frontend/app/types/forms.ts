import type {
  SemanticClassDescriptor,
  SemanticCondition,
  SemanticDataPath,
  SemanticLiteral,
  SemanticOwnership,
  SemanticPropertyDescriptor,
} from '~/types/semantic'

export type FormOperation = 'CREATE' | 'EDIT'
export type FormStatus = 'DRAFT' | 'PUBLISHED' | 'ARCHIVED'
export type FormNodeType = 'TAB' | 'SECTION' | 'GROUP' | 'PROPERTY' | 'RELATION'
export type FormRenderMode = 'INLINE' | 'CARDS' | 'TABLE' | 'ACCORDION' | 'MODAL'
export type FormRendererMode = 'edit' | 'read' | 'builder' | 'preview'
export type FormSaveState = 'saved' | 'pending' | 'saving' | 'error'
export type FormDropPlacement = 'before' | 'inside' | 'after'

export type FormDefaultExpressionKind =
  | 'CURRENT_YEAR'
  | 'CURRENT_DATE'
  | 'CURRENT_DATETIME'
  | 'UUID'
  | 'FIELD'
  | 'NUMERIC_OPERATION'
  | 'DATE_OPERATION'

export interface FormDefaultExpression {
  kind: FormDefaultExpressionKind
  sourcePropertyIri?: string | null
  operator?: 'ADD' | 'SUBTRACT' | 'MULTIPLY' | 'DIVIDE' | null
  operandMode?: 'FIXED' | 'FIELD' | null
  operandValue?: number | null
  operandPropertyIri?: string | null
  dateSource?: 'CURRENT' | 'FIELD' | null
  dateUnit?: 'MINUTES' | 'HOURS' | 'DAYS' | 'WEEKS' | 'MONTHS' | 'YEARS' | null
  amountMode?: 'FIXED' | 'FIELD' | null
  amountValue?: number | null
  amountPropertyIri?: string | null
  roundingMode?: 'NONE' | 'CEILING' | 'FLOOR' | 'HALF_UP' | 'DOWN' | null
}

export type FormSystemExpressionKind =
  'CURRENT_DATETIME' | 'CURRENT_DATE' | 'CURRENT_YEAR' | 'UUID' | 'CURRENT_USER'

export interface FormSystemExpression {
  kind: FormSystemExpressionKind
}

export interface FormNodeLayout {
  desktop: number
  tablet: number
  mobile: number
}

export interface FormRecommendation {
  strategy?: string | null
  targetClassIri?: string | null
  autoApply?: boolean | null
  allowManualOverride?: boolean | null
}

export interface FormNode {
  key: string
  type: FormNodeType
  propertyIri?: string | null
  title?: string | null
  titleTranslations?: Record<string, string> | null
  description?: string | null
  descriptionTranslations?: Record<string, string> | null
  icon?: string | null
  layout: FormNodeLayout
  renderMode?: FormRenderMode | null
  collapsible?: boolean
  initiallyCollapsed?: boolean
  visible?: boolean
  readOnly?: boolean
  managedBySystem?: boolean
  hiddenWhenManaged?: boolean
  condition?: SemanticCondition | null
  defaultValue?: SemanticLiteral | null
  defaultExpression?: FormDefaultExpression | null
  systemExpression?: FormSystemExpression | null
  ownership?: SemanticOwnership | null
  catalogSource?: string | null
  autoCreate?: boolean
  recommendation?: FormRecommendation | null
  itemLabel?: string | null
  itemLabelTranslations?: Record<string, string> | null
  children: FormNode[]
}

export interface CompiledFormNode extends Omit<FormNode, 'children'> {
  semantic?: SemanticPropertyDescriptor | null
  contextClassIri?: string | null
  children: CompiledFormNode[]
}

export interface CompiledForm {
  formKey: string
  formVersionId: number
  targetClassIri: string
  operation: FormOperation
  semanticModelChecksum: string
  nodes: CompiledFormNode[]
}

export interface FormVersionMetadata {
  id: number
  versionNumber: number
  status: FormStatus
  semanticModelChecksum: string
  createdAt?: string | null
  updatedAt?: string | null
  publishedAt?: string | null
}

export interface FormVersionDraft extends FormVersionMetadata {
  nodes: FormNode[]
}

export interface FormDefinitionSummary {
  id?: number
  formKey: string
  name: string
  targetClassIri: string
  operation: FormOperation
  activeVersionId?: number | null
  activeVersionNumber?: number | null
  activeVersion?: FormVersionMetadata | null
  draftVersion?: FormVersionMetadata | null
  hasDraft?: boolean
  updatedAt?: string | null
}

export interface FormDefinitionDetail extends FormDefinitionSummary {
  activeVersion: FormVersionMetadata | null
  draftVersion: FormVersionDraft
}

export interface FormDefinitionCreateRequest {
  formKey: string
  name: string
  targetClassIri: string
  operation: FormOperation
  nodes: FormNode[]
}

export interface FormIssue {
  code?: string | null
  severity: 'VIOLATION' | 'WARNING' | 'INFO'
  message: string
  nodeKey?: string | null
  dataPath?: SemanticDataPath | null
  propertyIri?: string | null
}

export interface FormRendererHandle {
  focusIssue: (issue?: FormIssue) => Promise<boolean>
}

export interface FormPreviewResponse {
  form: CompiledForm | null
  issues: FormIssue[]
}

export interface FormDraftRequest {
  nodes: FormNode[]
}

export interface SemanticRootResponse {
  roots: SemanticClassDescriptor[]
}

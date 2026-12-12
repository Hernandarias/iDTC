import type { ComputedRef } from 'vue'

import type { CompiledForm, CompiledFormNode } from '~/types/forms'
import type { SemanticOption, SemanticResourceSubmission } from '~/types/semantic'

export interface ResourceImportTarget {
  providerId: string
  nodeKey: string
  classIri: string
  fields: Record<string, string>
  options: Record<string, string[]>
}

export interface ResourceImportContext {
  form: CompiledForm
  node: CompiledFormNode
  language: string
  resources: () => SemanticResourceSubmission[]
  referenceOptions: () => Record<string, SemanticOption[]>
  isCurrent: () => boolean
}

export interface ResourceImportProvider {
  id: string
  labelKey: string
  targets: (form: CompiledForm) => Promise<ResourceImportTarget[]>
  open: (
    context: ResourceImportContext,
    target: ResourceImportTarget,
  ) => Promise<SemanticResourceSubmission[] | null>
}

export interface ResourceImportRuntime {
  form: ComputedRef<CompiledForm>
  editable: ComputedRef<boolean>
  language: ComputedRef<string>
  referenceOptions: ComputedRef<Record<string, SemanticOption[]>>
  rootIdentity: () => string | null
  actions: ComputedRef<{ provider: ResourceImportProvider; target: ResourceImportTarget }[]>
}

import type { InjectionKey, Ref } from 'vue'

export interface FormIssueNavigation {
  runtimeId: string
  request: Ref<{ nodeKey: string; resourceIds: string[] } | null>
}

export const FormIssueNavigationKey: InjectionKey<FormIssueNavigation> = Symbol('form-issue-navigation')

export function useFormIssueNavigation(): FormIssueNavigation | null {
  return inject(FormIssueNavigationKey, null)
}

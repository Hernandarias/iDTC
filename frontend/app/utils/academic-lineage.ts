import type { PlanningRevision } from '~/types/planning'

export function lineageRevisionLabel(
  revision: Pick<PlanningRevision, 'name' | 'rationale'>,
  planningName: string | null,
  defaultLabel: string,
): string {
  const customName = revision.name?.trim()
  if (customName && customName !== planningName?.trim()) {
    return customName
  }
  return revision.rationale?.trim() || customName || defaultLabel
}

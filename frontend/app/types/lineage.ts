import type { RouteLocationRaw } from 'vue-router'

export type AcademicLineageNodeKind = 'program' | 'planning' | 'revision' | 'development'

export interface AcademicLineageNode {
  id: string
  kind: AcademicLineageNodeKind
  eyebrow: string
  label: string
  tag?: string
  to?: RouteLocationRaw
  current?: boolean
  restricted?: boolean
  collapsedNodes?: AcademicLineageNode[]
}

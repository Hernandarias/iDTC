import type { AcademicAccessRole } from '~/types/collaboration'
import type { PublicationStatus } from '~/types/program'
import type { SemanticResourceSubmission } from '~/types/semantic'

export interface PlanningRevision {
  id: string
  number: number
  name: string | null
  parentRevisionId: string | null
  originDevelopmentId: string | null
  originDevelopmentName: string | null
  rationale: string | null
  createdAt: string
  createdBy: string
  formVersionId: number
}

export interface Planning {
  id: string
  name: string | null
  year: number | null
  period: string | null
  status: PublicationStatus
  ownerEmail: string
  accessRole: AcademicAccessRole
  contentVersion: number
  programId: string
  programName: string | null
  programAccessRole: AcademicAccessRole | null
  createdAt: string
  updatedAt: string
  publishedAt: string | null
  selectedRevision: PlanningRevision | null
  revisions: PlanningRevision[]
  developments: PlanningDevelopmentSummary[]
  planningFormVersionId: number
  planningRoot: SemanticResourceSubmission
  revisionFormVersionId: number | null
  revisionRoot: SemanticResourceSubmission | null
}

export interface PlanningSummary {
  id: string
  name: string | null
  year: number | null
  period: string | null
  status: PublicationStatus
  accessRole: AcademicAccessRole | null
  programId: string
  programName: string | null
  programAccessRole: AcademicAccessRole | null
  developments: PlanningDevelopmentSummary[]
  updatedAt: string
}

export interface PlanningDevelopmentSummary {
  id: string
  name: string
  status: 'DRAFT' | 'ACTIVE' | 'ARCHIVED'
  accessRole: AcademicAccessRole
  currentRevisionId: string | null
  currentRevisionNumber: number | null
  currentRevisionName: string | null
  createdAt: string | null
  updatedAt: string
}

export interface PlanningPage {
  items: PlanningSummary[]
  page: number
  size: number
  totalItems: number
  totalPages: number
}

export interface PlanningTemplate {
  programId: string
  formVersionId: number
  root: SemanticResourceSubmission
}

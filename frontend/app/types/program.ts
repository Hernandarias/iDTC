import type { AcademicAccessRole } from '~/types/collaboration'
import type { SemanticDataPath, SemanticResourceSubmission } from '~/types/semantic'

export type PublicationStatus = 'DRAFT' | 'PUBLISHED' | 'ARCHIVED'

export interface Program {
  id: string
  name: string | null
  status: PublicationStatus
  ownerEmail: string
  accessRole: AcademicAccessRole
  contentVersion: number
  createdAt: string
  updatedAt: string
  publishedAt: string | null
  formVersionId: number
  root: SemanticResourceSubmission
}

export interface ProgramSummary {
  id: string
  name: string | null
  status: PublicationStatus
  accessRole: AcademicAccessRole
  credits: number | null
  knowledgeArea: string | null
  updatedAt: string
}

export interface ProgramPage {
  items: ProgramSummary[]
  page: number
  size: number
  totalItems: number
  totalPages: number
}

export interface SemanticValidationResult {
  severity: 'VIOLATION' | 'WARNING' | 'INFO'
  message: string
  path: string | null
  focusNode: string | null
  nodeKey?: string | null
  dataPath?: SemanticDataPath | null
}

export interface SemanticValidationResponse {
  semanticRelease: string
  publishable: boolean
  results: SemanticValidationResult[]
}

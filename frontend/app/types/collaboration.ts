export type AcademicAccessRole = 'OWNER' | 'EDITOR' | 'READER'
export type AcademicCollaborationRole = 'EDITOR' | 'READER'
export type AcademicResourcePath = 'programs' | 'plannings' | 'developments'

export interface AcademicContentState {
  token: string | null
  status: string
  accessRole: AcademicAccessRole
}

export interface CollaboratorCandidate {
  userId: number
  firstName: string
  lastName: string
  email: string
}

export interface Collaborator extends CollaboratorCandidate {
  role: AcademicCollaborationRole
}

export interface CollaboratorCandidatePage {
  items: CollaboratorCandidate[]
  page: number
  size: number
  totalItems: number
  totalPages: number
}

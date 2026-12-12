import type { FormIssue } from '~/types/forms'

export interface AuthUser {
  id: number
  email: string
  document: string
  firstName: string
  lastName: string
  institution: string
  status: 'ACTIVE' | 'INACTIVE'
  preferredLocale: string
  mustChangePassword: boolean
  role: 'ADMIN' | 'TEACHER' | 'STUDENT'
}

export interface AuthenticationResponse {
  jwtToken: string
  expiresIn: number
  mustChangePassword: boolean
  sessionId: string
}

export interface ApiErrorBody {
  code?: string
  message?: string
  fieldErrors?: Record<string, string>
  issues?: FormIssue[]
}

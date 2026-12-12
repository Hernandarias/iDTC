export type UserStatus = 'ACTIVE' | 'INACTIVE'
export type UserRole = 'ADMIN' | 'TEACHER' | 'STUDENT'

export interface AdminUser {
  id: number
  email: string
  document: string
  firstName: string
  lastName: string
  institution: string
  status: UserStatus
  preferredLocale: string
  mustChangePassword: boolean
  role: UserRole
  createdAt: string
  updatedAt: string
  lastLoginAt: string | null
}

export interface UserPayload {
  email: string
  document: string
  firstName: string
  lastName: string
  institution: string
  status: UserStatus
  preferredLocale: string
  role: UserRole
  password?: string | null
}

export interface PageResponse<T> {
  items: T[]
  page: number
  size: number
  totalItems: number
  totalPages: number
}

export interface CreatedUserResponse {
  user: AdminUser
  temporaryPassword: string | null
}

export interface TemporaryPasswordResponse {
  temporaryPassword: string
}

import type { ApiErrorBody } from '~/types/auth'

export function apiErrorBody(error: unknown): ApiErrorBody | null {
  if (!error || typeof error !== 'object') {
    return null
  }
  const body =
    (error as { data?: ApiErrorBody }).data ||
    (error as { response?: { _data?: ApiErrorBody } }).response?._data
  return body || null
}

export function apiErrorCode(error: unknown): string | null {
  return apiErrorBody(error)?.code || null
}

import type { FetchOptions } from 'ofetch'
import { $fetch } from 'ofetch'

import type { AuthenticationResponse } from '~/types/auth'

let refreshPromise: Promise<AuthenticationResponse | null> | null = null

function notifyIdentityChange(): void {
  if (import.meta.client) {
    window.dispatchEvent(new Event('idtc:session-identity-changed'))
  }
}

export function useApi() {
  const config = useRuntimeConfig()
  const nuxtApp = useNuxtApp()
  const accessToken = useState<string | null>('auth.accessToken', () => null)
  const sessionId = useState<string | null>('auth.sessionId', () => null)
  const user = useState('auth.user', () => null)

  function clearSession(): void {
    accessToken.value = null
    sessionId.value = null
    user.value = null
  }

  function setAuthentication(response: AuthenticationResponse, notifyOnIdentityChange = true): void {
    const previousSessionId = sessionId.value
    accessToken.value = response.jwtToken
    sessionId.value = response.sessionId
    if (notifyOnIdentityChange && previousSessionId && previousSessionId !== response.sessionId) {
      notifyIdentityChange()
    }
  }

  async function refreshAccessToken(): Promise<AuthenticationResponse | null> {
    if (!refreshPromise) {
      const previousSessionId = sessionId.value
      const previousAccessToken = accessToken.value
      refreshPromise = $fetch<AuthenticationResponse>('/auth/refresh-token', {
        baseURL: config.public.apiBaseUrl,
        method: 'POST',
        credentials: 'include',
      })
        .then((response) => {
          if (sessionId.value === previousSessionId && accessToken.value === previousAccessToken) {
            setAuthentication(response)
          }
          return response
        })
        .catch((error: unknown) => {
          const status =
            (error as { statusCode?: number }).statusCode ||
            (error as { response?: { status?: number } }).response?.status
          if (status !== 401 && status !== 403) {
            throw error
          }
          if (sessionId.value === previousSessionId && accessToken.value === previousAccessToken) {
            clearSession()
          }
          return null
        })
        .finally(() => {
          refreshPromise = null
        })
    }

    return refreshPromise
  }

  async function request<T>(path: string, options: FetchOptions<'json'> = {}, retry = true): Promise<T> {
    const requestSessionId = sessionId.value
    const headers = new Headers(options.headers as HeadersInit | undefined)
    if (accessToken.value) {
      headers.set('Authorization', `Bearer ${accessToken.value}`)
    }
    if (!headers.has('Accept-Language')) {
      headers.set('Accept-Language', nuxtApp.$i18n.locale.value)
    }

    try {
      return await $fetch<T>(path, {
        ...options,
        baseURL: config.public.apiBaseUrl,
        credentials: 'include',
        headers,
      })
    } catch (error) {
      const status =
        (error as { statusCode?: number }).statusCode ||
        (error as { response?: { status?: number } }).response?.status

      if (status === 401 && retry && !path.startsWith('/auth/')) {
        const refreshedSession = await refreshAccessToken()
        if (
          refreshedSession &&
          requestSessionId === refreshedSession.sessionId &&
          sessionId.value === refreshedSession.sessionId
        ) {
          return request<T>(path, options, false)
        }
      }

      throw error
    }
  }

  return { accessToken, sessionId, request, refreshAccessToken, setAuthentication, clearSession }
}

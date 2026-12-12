import type { AuthenticationResponse, AuthUser } from '~/types/auth'

type SessionEvent = 'login' | 'logout'

let sessionChannel: BroadcastChannel | null = null
let sessionEventsInstalled = false
let handlingExternalSessionEvent = false
let initializationPromise: Promise<void> | null = null

function isAuthenticationFailure(error: unknown): boolean {
  const status =
    (error as { statusCode?: number }).statusCode ||
    (error as { response?: { status?: number } }).response?.status
  return status === 401 || status === 403
}

export function useAuth() {
  const config = useRuntimeConfig()
  const localePath = useLocalePath()
  const api = useApi()
  const user = useState<AuthUser | null>('auth.user', () => null)
  const initialized = useState<boolean>('auth.initialized', () => false)

  async function loadUser(): Promise<AuthUser> {
    const currentUser = await api.request<AuthUser>('/me')
    user.value = currentUser
    return currentUser
  }

  async function login(email: string, password: string): Promise<AuthUser> {
    const response = await $fetch<AuthenticationResponse>('/auth/login', {
      baseURL: config.public.apiBaseUrl,
      method: 'POST',
      credentials: 'include',
      body: { email, password },
    })
    api.setAuthentication(response, false)
    const currentUser = await loadUser()
    initialized.value = true
    broadcastSessionEvent('login')
    return currentUser
  }

  async function initialize(): Promise<void> {
    if (initialized.value) {
      return
    }
    if (!initializationPromise) {
      initializationPromise = (async () => {
        try {
          if (!api.accessToken.value) {
            const response = await api.refreshAccessToken()
            if (!response) {
              initialized.value = true
              return
            }
          }
          await loadUser()
          initialized.value = true
        } catch (error) {
          if (!isAuthenticationFailure(error)) {
            throw error
          }
          api.clearSession()
          initialized.value = true
        }
      })().finally(() => {
        initializationPromise = null
      })
    }
    return initializationPromise
  }

  async function logout(): Promise<void> {
    try {
      await $fetch('/auth/logout', {
        baseURL: config.public.apiBaseUrl,
        method: 'POST',
        credentials: 'include',
      })
    } finally {
      api.clearSession()
      initialized.value = true
      broadcastSessionEvent('logout')
      await navigateTo(localePath('/login'), { replace: true })
    }
  }

  async function switchToAuthenticatedHome(): Promise<void> {
    if (!user.value) {
      await navigateTo(localePath('/login'), { replace: true })
      return
    }
    let destination = '/'
    if (user.value.role === 'ADMIN') {
      destination = '/admin/users'
    }
    await navigateTo(localePath(destination), { replace: true })
  }

  async function handleExternalLogin(): Promise<void> {
    if (handlingExternalSessionEvent) {
      return
    }
    handlingExternalSessionEvent = true
    try {
      const response = await api.refreshAccessToken()
      if (!response) {
        initialized.value = true
        await navigateTo(localePath('/login'), { replace: true })
        return
      }
      await loadUser()
      initialized.value = true
      await switchToAuthenticatedHome()
    } catch (error) {
      if (isAuthenticationFailure(error)) {
        api.clearSession()
        initialized.value = true
        await navigateTo(localePath('/login'), { replace: true })
      } else {
        initialized.value = false
      }
    } finally {
      handlingExternalSessionEvent = false
    }
  }

  async function handleExternalLogout(): Promise<void> {
    api.clearSession()
    initialized.value = true
    await navigateTo(localePath('/login'), { replace: true })
  }

  async function handleIdentityChange(): Promise<void> {
    if (handlingExternalSessionEvent) {
      return
    }
    handlingExternalSessionEvent = true
    try {
      await loadUser()
      initialized.value = true
      await switchToAuthenticatedHome()
    } catch (error) {
      if (isAuthenticationFailure(error)) {
        api.clearSession()
        initialized.value = true
        await navigateTo(localePath('/login'), { replace: true })
      } else {
        initialized.value = false
      }
    } finally {
      handlingExternalSessionEvent = false
    }
  }

  function broadcastSessionEvent(type: SessionEvent): void {
    if (sessionChannel) {
      sessionChannel.postMessage({ type })
      return
    }
    try {
      window.localStorage.setItem('idtc-session-event', JSON.stringify({ type, nonce: crypto.randomUUID() }))
      window.localStorage.removeItem('idtc-session-event')
    } catch {
      //sin acceso al almacenamiento no se puede notificar a las otras pestañas; la sesión local sigue funcionando;
    }
  }

  if (import.meta.client && !sessionEventsInstalled) {
    sessionEventsInstalled = true
    const receiveSessionEvent = (event: { data?: { type?: SessionEvent } }) => {
      if (event.data?.type === 'login') {
        void handleExternalLogin()
      }
      if (event.data?.type === 'logout') {
        void handleExternalLogout()
      }
    }
    if (typeof window.BroadcastChannel === 'function') {
      sessionChannel = new window.BroadcastChannel('idtc-session')
      sessionChannel.onmessage = receiveSessionEvent
    } else {
      window.addEventListener('storage', (event) => {
        if (event.key !== 'idtc-session-event' || !event.newValue) {
          return
        }
        try {
          receiveSessionEvent({ data: JSON.parse(event.newValue) as { type?: SessionEvent } })
        } catch {
          //un evento de otra pestaña puede estar incompleto; no debe interrumpir la sesión actual;
        }
      })
    }
    window.addEventListener('idtc:session-identity-changed', () => {
      void handleIdentityChange()
    })
  }

  return {
    user,
    accessToken: api.accessToken,
    sessionId: api.sessionId,
    initialized,
    isAuthenticated: computed(() => Boolean(user.value)),
    isAdmin: computed(() => user.value?.role === 'ADMIN'),
    isTeacher: computed(() => user.value?.role === 'TEACHER'),
    login,
    logout,
    initialize,
    loadUser,
  }
}

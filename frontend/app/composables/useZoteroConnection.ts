import type { ZoteroStatus } from '~/types/zotero'

interface OAuthStart {
  attemptId: string
  authorizationUrl: string
}

export function useZoteroConnection() {
  const api = useApi()
  let cancelPending: (() => void) | null = null

  function cancel(): void {
    cancelPending?.()
  }

  async function connect(): Promise<ZoteroStatus> {
    cancel()
    const popup = window.open('about:blank', 'idtc-zotero-authorization', 'popup,width=640,height=760')
    if (!popup) {
      throw new Error('ZOTERO_POPUP_BLOCKED')
    }
    let start: OAuthStart | null = null
    let finished = false
    const result = new Promise<ZoteroStatus>((resolve, reject) => {
      function cleanup(): void {
        finished = true
        window.removeEventListener('message', receive)
        window.clearInterval(timer)
        cancelPending = null
        popup?.close()
      }

      function fail(): void {
        cleanup()
        reject(new Error('ZOTERO_AUTH_CANCELLED'))
      }

      async function receive(event: MessageEvent): Promise<void> {
        if (finished || !start || event.origin !== window.location.origin || event.source !== popup) {
          return
        }
        const data = event.data as Record<string, unknown> | null
        if (!data || data.type !== 'idtc:zotero-oauth' || data.attemptId !== start.attemptId) {
          return
        }
        if (
          typeof data.oauthToken !== 'string' ||
          typeof data.oauthVerifier !== 'string' ||
          !data.oauthToken ||
          !data.oauthVerifier
        ) {
          fail()
          return
        }
        const attemptId = start.attemptId
        cleanup()
        try {
          const status = await api.request<ZoteroStatus>('/teacher/integrations/zotero/oauth/complete', {
            method: 'POST',
            body: { attemptId, oauthToken: data.oauthToken, oauthVerifier: data.oauthVerifier },
          })
          resolve(status)
        } catch (error) {
          reject(error)
        }
      }

      const deadline = Date.now() + 600000
      const timer = window.setInterval(() => {
        if (popup.closed || Date.now() > deadline) {
          fail()
        }
      }, 500)
      cancelPending = fail
      window.addEventListener('message', receive)
      void api
        .request<OAuthStart>('/teacher/integrations/zotero/oauth/start', { method: 'POST' })
        .then((response) => {
          if (finished) {
            return
          }
          start = response
          const url = new URL(start.authorizationUrl)
          if (url.origin !== 'https://www.zotero.org' || url.pathname !== '/oauth/authorize') {
            throw new Error('ZOTERO_AUTH_FAILED')
          }
          popup.location.href = url.href
        })
        .catch((error) => {
          if (finished) {
            return
          }
          cleanup()
          reject(error)
        })
    })
    return result
  }

  onBeforeUnmount(cancel)
  return { connect, cancel }
}

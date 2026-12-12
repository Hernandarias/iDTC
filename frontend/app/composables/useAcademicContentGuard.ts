import type { AcademicAccessRole, AcademicContentState } from '~/types/collaboration'

interface AcademicContentBaseline {
  token: string | null
  status: string
  accessRole: AcademicAccessRole
}

interface AcademicContentGuardOptions {
  path: string
  enabled: ComputedRef<boolean>
  busy?: Readonly<Ref<boolean>>
  baseline: () => AcademicContentBaseline | null
  onConflict: () => void
}

function responseStatus(error: unknown): number | undefined {
  const direct = (error as { statusCode?: number }).statusCode
  if (direct) {
    return direct
  }
  return (error as { response?: { status?: number } }).response?.status
}

function equalBaseline(left: AcademicContentBaseline | null, right: AcademicContentBaseline | null): boolean {
  if (!left || !right) {
    return left === right
  }
  return left.token === right.token && left.status === right.status && left.accessRole === right.accessRole
}

//los cambios remotos bloquean el envío; el borrador local se conserva hasta recargar;
export function useAcademicContentGuard(options: AcademicContentGuardOptions) {
  const api = useApi()
  let interval: ReturnType<typeof setInterval> | undefined
  let requestSequence = 0
  let stopped = false

  async function check(): Promise<void> {
    if (stopped || !options.enabled.value || options.busy?.value) {
      return
    }
    if (document.visibilityState !== 'visible') {
      return
    }
    const requestedBaseline = options.baseline()
    if (!requestedBaseline) {
      return
    }
    const sequence = ++requestSequence
    try {
      const state = await api.request<AcademicContentState>(options.path)
      if (stopped || sequence !== requestSequence || options.busy?.value) {
        return
      }
      const currentBaseline = options.baseline()
      if (!equalBaseline(requestedBaseline, currentBaseline)) {
        return
      }
      if (
        state.token !== requestedBaseline.token ||
        state.status !== requestedBaseline.status ||
        state.accessRole !== requestedBaseline.accessRole
      ) {
        options.onConflict()
      }
    } catch (error) {
      if (stopped || sequence !== requestSequence || options.busy?.value) {
        return
      }
      if (!equalBaseline(requestedBaseline, options.baseline())) {
        return
      }
      const status = responseStatus(error)
      if (status === 403 || status === 404) {
        options.onConflict()
      }
    }
  }

  function onVisibilityChange(): void {
    if (document.visibilityState === 'visible') {
      void check()
    }
  }

  function onFocus(): void {
    void check()
  }

  onMounted(() => {
    interval = setInterval(() => {
      void check()
    }, 30_000)
    document.addEventListener('visibilitychange', onVisibilityChange)
    window.addEventListener('focus', onFocus)
  })

  onBeforeUnmount(() => {
    stopped = true
    requestSequence += 1
    clearInterval(interval)
    document.removeEventListener('visibilitychange', onVisibilityChange)
    window.removeEventListener('focus', onFocus)
  })

  return { check }
}

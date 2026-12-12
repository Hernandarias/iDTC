import { clonePlain } from '~/utils/clone'

interface DraftAutosaveOptions<TValue, TResult> {
  value: Ref<TValue | null>
  save: (snapshot: TValue) => Promise<TResult>
  apply: (result: TResult) => TValue
  onSaved?: () => void
  onError?: (error: unknown) => void
  delay?: number
}

interface DraftAutosaveFlushOptions {
  force?: boolean
  notify?: boolean
}

//los guardados mantienen su orden; una respuesta no reemplaza cambios posteriores al envío;
export function useDraftAutosave<TValue, TResult>(options: DraftAutosaveOptions<TValue, TResult>) {
  const enabled = ref(true)
  const saving = ref(false)
  let timer: ReturnType<typeof setTimeout> | undefined
  let revision = 0
  let persistedRevision = -1
  let started = false
  let applyingServerValue = false
  let inFlight: Promise<boolean> | null = null
  let baselineRequest = 0

  function schedule(): void {
    clearTimeout(timer)
    if (!started || !enabled.value || !options.value.value) {
      return
    }
    timer = setTimeout(() => {
      void persist(true)
    }, options.delay ?? 1000)
  }

  watch(
    options.value,
    () => {
      if (applyingServerValue) {
        return
      }
      revision += 1
      if (!started) {
        return
      }
      schedule()
    },
    { deep: true },
  )

  function start(): void {
    clearTimeout(timer)
    started = false
    const request = ++baselineRequest
    void nextTick(() => {
      if (request !== baselineRequest) {
        return
      }
      persistedRevision = revision
      started = true
    })
  }

  function stop(): void {
    clearTimeout(timer)
    baselineRequest += 1
    started = false
    persistedRevision = revision
  }

  watch(enabled, (isEnabled) => {
    if (!isEnabled) {
      clearTimeout(timer)
      return
    }
    if (started && revision > persistedRevision) {
      schedule()
    }
  })

  async function persist(notify: boolean): Promise<boolean> {
    if (!options.value.value) {
      return true
    }
    if (inFlight) {
      return inFlight
    }
    clearTimeout(timer)
    const sentRevision = revision
    const snapshot = clonePlain(options.value.value)
    let request: Promise<boolean> | null = null
    const run = async (): Promise<boolean> => {
      let saved = false
      saving.value = true
      try {
        const result = await options.save(snapshot)
        persistedRevision = sentRevision
        saved = true
        const serverValue = options.apply(result)
        if (revision === sentRevision) {
          applyingServerValue = true
          try {
            options.value.value = clonePlain(serverValue)
            await nextTick()
          } finally {
            applyingServerValue = false
          }
        }
        if (notify) {
          options.onSaved?.()
        }
        return true
      } catch (error) {
        options.onError?.(error)
        return false
      } finally {
        if (inFlight === request) {
          saving.value = false
          inFlight = null
          const hasNewerEdits = revision > sentRevision
          if (started && enabled.value && revision > persistedRevision && (saved || hasNewerEdits)) {
            schedule()
          }
        }
      }
    }
    request = run()
    inFlight = request
    return request
  }

  async function flush({ force = false, notify = false }: DraftAutosaveFlushOptions = {}): Promise<boolean> {
    clearTimeout(timer)
    started = true
    let shouldForce = force
    do {
      if (!shouldForce && revision <= persistedRevision && !inFlight) {
        return true
      }
      const successful = await persist(notify)
      if (!successful) {
        return false
      }
      shouldForce = false
    } while (revision > persistedRevision)
    return true
  }

  function dispose(): void {
    stop()
  }

  return { enabled, saving, flush, start, stop, dispose }
}

const overlayLocks = new Set<symbol>()
let previousHtmlOverflowY = ''
let previousHtmlPaddingRight = ''

export function useOverlayScrollLock(open: () => boolean): void {
  const lock = Symbol('overlay')
  function release(): void {
    if (!import.meta.client || !overlayLocks.delete(lock) || overlayLocks.size) {
      return
    }
    document.documentElement.style.overflowY = previousHtmlOverflowY
    document.documentElement.style.paddingRight = previousHtmlPaddingRight
  }
  function update(): void {
    if (!import.meta.client) {
      return
    }
    if (!open()) {
      release()
      return
    }
    if (overlayLocks.has(lock)) {
      return
    }
    if (!overlayLocks.size) {
      const root = document.documentElement
      const scrollbarWidth = window.innerWidth - root.clientWidth
      previousHtmlOverflowY = root.style.overflowY
      previousHtmlPaddingRight = root.style.paddingRight
      if (scrollbarWidth > 0) {
        root.style.paddingRight = `${scrollbarWidth}px`
      }
      root.style.overflowY = 'hidden'
    }
    overlayLocks.add(lock)
  }
  watch(open, update)
  onMounted(update)
  onBeforeUnmount(release)
}

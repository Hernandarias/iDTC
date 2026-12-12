import type { ResourceImportProvider, ResourceImportTarget } from '~/types/resource-importers'
import type { SemanticResourceSubmission } from '~/types/semantic'
import type { ZoteroImportRequest } from '~/types/zotero'

export function useZoteroImporter() {
  const api = useApi()
  const request = shallowRef<ZoteroImportRequest | null>(null)
  let resolveImport: ((resources: SemanticResourceSubmission[] | null) => void) | null = null

  function finish(resources: SemanticResourceSubmission[] | null): void {
    const resolve = resolveImport
    request.value = null
    resolveImport = null
    resolve?.(resources)
  }

  const provider: ResourceImportProvider = {
    id: 'zotero',
    labelKey: 'zotero.import',
    async targets(form) {
      const targets = await api.request<ResourceImportTarget[]>('/teacher/resource-importers', {
        query: { formKey: form.formKey, formVersionId: form.formVersionId },
      })
      return targets.filter((target) => target.providerId === 'zotero')
    },
    open(context, target) {
      finish(null)
      request.value = { context, target }
      return new Promise((resolve) => {
        resolveImport = resolve
      })
    },
  }

  watch(api.sessionId, () => finish(null))
  onBeforeUnmount(() => finish(null))
  return { provider, request, finish }
}

import type { ComputedRef, InjectionKey } from 'vue'

import type { CompiledForm } from '~/types/forms'
import type {
  ResourceImportProvider,
  ResourceImportRuntime,
  ResourceImportTarget,
} from '~/types/resource-importers'
import type { SemanticOption } from '~/types/semantic'

const ProvidersKey: InjectionKey<ResourceImportProvider[]> = Symbol('resource-import-providers')
const RuntimeKey: InjectionKey<ResourceImportRuntime> = Symbol('resource-import-runtime')

export function provideResourceImportProviders(providers: ResourceImportProvider[]): void {
  provide(ProvidersKey, providers)
}

export function provideResourceImportRuntime(
  form: ComputedRef<CompiledForm>,
  editable: ComputedRef<boolean>,
  language: ComputedRef<string>,
  referenceOptions: ComputedRef<Record<string, SemanticOption[]>>,
  rootIdentity: () => string | null,
): void {
  const providers = inject(ProvidersKey, [])
  const targets = shallowRef<{ provider: ResourceImportProvider; target: ResourceImportTarget }[]>([])
  let sequence = 0
  let loadedKey = ''

  watch(
    [() => form.value.formKey, () => form.value.formVersionId, editable],
    async () => {
      const request = ++sequence
      if (!editable.value || !import.meta.client) {
        loadedKey = ''
        targets.value = []
        return
      }
      const current = form.value
      const nextKey = `${current.formKey}:${current.formVersionId}`
      if (loadedKey === nextKey) {
        return
      }
      targets.value = []
      const results = await Promise.allSettled(
        providers.map(async (provider) => {
          const available = await provider.targets(current)
          return available.map((target) => ({ provider, target }))
        }),
      )
      if (request !== sequence) {
        return
      }
      loadedKey = nextKey
      targets.value = results.flatMap((result) => {
        if (result.status === 'fulfilled') {
          return result.value
        }
        return []
      })
    },
    { immediate: true },
  )

  onBeforeUnmount(() => {
    sequence++
  })
  provide(RuntimeKey, {
    form,
    editable,
    language,
    referenceOptions,
    rootIdentity,
    actions: computed(() => targets.value),
  })
}

export function useResourceImportRuntime(): ResourceImportRuntime | null {
  return inject(RuntimeKey, null)
}

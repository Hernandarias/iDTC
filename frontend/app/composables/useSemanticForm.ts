import type { MaybeRefOrGetter } from 'vue'

import type { CompiledForm, FormIssue } from '~/types/forms'
import type { FormSubmissionRequest, SemanticResourceSubmission } from '~/types/semantic'
import { clonePlain } from '~/utils/clone'
import { applyFormDefaults, createSemanticResource } from '~/utils/semantic-form'

export function useSemanticForm(formKey: MaybeRefOrGetter<string>) {
  const api = useApi()
  const { locale } = useI18n()
  const form = ref<CompiledForm | null>(null)
  const root = ref<SemanticResourceSubmission | null>(null)
  const issues = ref<FormIssue[]>([])
  const loading = ref(false)
  const relocalizing = ref(false)
  const error = ref<unknown>(null)
  let requestSequence = 0

  async function load(initialRoot?: SemanticResourceSubmission | null): Promise<CompiledForm> {
    const requestId = ++requestSequence
    loading.value = true
    relocalizing.value = false
    error.value = null
    try {
      const compiled = await api.request<CompiledForm>(
        `/teacher/runtime-forms/${encodeURIComponent(toValue(formKey))}`,
      )
      if (requestId === requestSequence) {
        form.value = compiled
        let initial = createSemanticResource(compiled.targetClassIri)
        if (initialRoot) {
          initial = clonePlain(initialRoot)
        }
        root.value = applyFormDefaults(initial, compiled.nodes)
      }
      return compiled
    } catch (caught) {
      if (requestId === requestSequence) {
        error.value = caught
      }
      throw caught
    } finally {
      if (requestId === requestSequence) {
        loading.value = false
      }
    }
  }

  async function reloadLocalizedForm(): Promise<void> {
    if (!form.value || !root.value || loading.value) {
      return
    }

    const requestId = ++requestSequence
    const currentForm = form.value
    relocalizing.value = true
    try {
      const compiled = await api.request<CompiledForm>(
        `/teacher/runtime-forms/${encodeURIComponent(toValue(formKey))}/versions/${currentForm.formVersionId}`,
      )
      if (requestId === requestSequence && form.value === currentForm) {
        form.value = compiled
      }
    } catch (caught) {
      if (requestId === requestSequence) {
        error.value = caught
      }
    } finally {
      if (requestId === requestSequence) {
        relocalizing.value = false
      }
    }
  }

  function submission(): FormSubmissionRequest | null {
    if (!form.value || !root.value) {
      return null
    }
    return {
      formVersionId: form.value.formVersionId,
      root: clonePlain(root.value),
    }
  }

  function replaceRoot(value: SemanticResourceSubmission | null): void {
    root.value = null
    if (value) {
      root.value = clonePlain(value)
    }
  }

  watch(locale, () => {
    void reloadLocalizedForm()
  })

  return {
    form,
    root,
    issues,
    loading,
    relocalizing,
    error,
    load,
    reloadLocalizedForm,
    submission,
    replaceRoot,
  }
}

import type { Ref } from 'vue'

import type { Development, PlanningRevisionTemplate } from '~/types/development'
import type { CompiledForm, FormIssue } from '~/types/forms'
import type { SemanticValidationResponse } from '~/types/program'
import type { SemanticResourceSubmission } from '~/types/semantic'
import { apiErrorBody, apiErrorCode } from '~/utils/api-error'
import { clonePlain } from '~/utils/clone'
import { applyFormDefaults, projectSemanticResource } from '~/utils/semantic-form'
import { mergeFormIssues } from '~/utils/semantic-validation'

interface DevelopmentRevisionOptions {
  developmentId: string
  development: Ref<Development | null>
  acting: Ref<boolean>
  contentLocked: Ref<boolean>
  errorMessage: Ref<string>
  describeError: (error: unknown) => string
  focusIssue: () => Promise<void>
  onConflict: () => void
  onCreated: () => void
}

export function useDevelopmentRevision(options: DevelopmentRevisionOptions) {
  const api = useApi()
  const { locale, t } = useI18n()
  const form = ref<CompiledForm | null>(null)
  const root = ref<SemanticResourceSubmission | null>(null)
  const template = ref<PlanningRevisionTemplate | null>(null)
  const confirmationOpen = ref(false)
  const rationale = ref('')
  const submissionIssues = ref<FormIssue[]>([])
  let localizationRequest = 0

  const editable = computed(() => {
    const current = options.development.value
    return (
      current?.status !== 'ARCHIVED' &&
      (current?.accessRole === 'OWNER' || current?.accessRole === 'EDITOR') &&
      !options.contentLocked.value
    )
  })
  const feedback = usePublicationFeedback({
    confirmationOpen,
    errorMessage: options.errorMessage,
    submissionIssues,
    reviewMessage: () => t('deliveries.detail.cannotPublishTitle'),
    focusIssue: options.focusIssue,
  })
  const runtimeIssues = computed(() =>
    mergeFormIssues(submissionIssues.value, feedback.publicationIssues.value),
  )

  async function load(current: Development): Promise<void> {
    localizationRequest++
    const canEditRole = current.accessRole === 'OWNER' || current.accessRole === 'EDITOR'
    if (current.status === 'ARCHIVED' || !canEditRole) {
      template.value = null
      let formKey = 'planning-revision'
      if (!current.currentRevision) {
        formKey = 'planning'
      }
      form.value = await api.request<CompiledForm>(
        `/teacher/runtime-forms/${formKey}/versions/${current.formVersionId}`,
      )
      root.value = applyFormDefaults(clonePlain(current.root), form.value.nodes)
      return
    }
    const loaded = await api.request<PlanningRevisionTemplate>(
      `/teacher/developments/${options.developmentId}/revision-template`,
    )
    const loadedForm = await api.request<CompiledForm>(
      `/teacher/runtime-forms/planning-revision/versions/${loaded.formVersionId}`,
    )
    template.value = loaded
    form.value = loadedForm
    root.value = applyFormDefaults(clonePlain(loaded.root), loadedForm.nodes)
  }

  function openConfirmation(): void {
    if (!editable.value || !template.value || !form.value || !root.value) {
      return
    }
    feedback.reset()
    submissionIssues.value = []
    confirmationOpen.value = true
  }

  async function create(): Promise<void> {
    if (!editable.value || options.acting.value || !template.value || !form.value || !root.value) {
      return
    }
    const body = {
      expectedRevisionId: template.value.expectedRevisionId,
      rationale: rationale.value.trim(),
      formVersionId: form.value.formVersionId,
      root: projectSemanticResource(root.value, form.value.nodes),
    }
    options.acting.value = true
    feedback.reset()
    submissionIssues.value = []
    try {
      const validation = await api.request<SemanticValidationResponse>(
        `/teacher/developments/${options.developmentId}/revisions/validate`,
        { method: 'POST', body },
      )
      if (!validation.publishable) {
        feedback.publicationIssues.value = validation.results.filter(
          (issue) => issue.severity === 'VIOLATION',
        )
        await feedback.handleFailure()
        return
      }
      const created = await api.request<Development>(
        `/teacher/developments/${options.developmentId}/revisions`,
        { method: 'POST', body },
      )
      options.development.value = created
      await load(created)
      confirmationOpen.value = false
      options.onCreated()
      rationale.value = ''
    } catch (error) {
      if (['ACADEMIC_CONTENT_STALE', 'FORM_VERSION_NOT_ACTIVE'].includes(apiErrorCode(error) || '')) {
        confirmationOpen.value = false
        options.onConflict()
      }
      options.errorMessage.value = options.describeError(error)
      submissionIssues.value = apiErrorBody(error)?.issues || []
      await feedback.handleFailure()
    } finally {
      options.acting.value = false
    }
  }

  async function reloadLanguage(): Promise<void> {
    const currentForm = form.value
    const currentDevelopment = options.development.value
    if (!currentForm || !currentDevelopment) {
      return
    }
    const request = ++localizationRequest
    let formKey = 'planning-revision'
    if (!template.value && !currentDevelopment.currentRevision) {
      formKey = 'planning'
    }
    try {
      const localized = await api.request<CompiledForm>(
        `/teacher/runtime-forms/${formKey}/versions/${currentForm.formVersionId}`,
      )
      if (request === localizationRequest && form.value === currentForm) {
        form.value = localized
      }
    } catch (error) {
      if (request === localizationRequest) {
        options.errorMessage.value = options.describeError(error)
      }
    }
  }

  watch(locale, () => {
    void reloadLanguage()
  })

  return {
    form,
    root,
    template,
    editable,
    rationale,
    confirmationOpen,
    submissionIssues,
    runtimeIssues,
    issues: feedback.publicationIssues,
    issuesOpen: feedback.issuesOpen,
    closeIssues: feedback.closeIssues,
    load,
    openConfirmation,
    create,
  }
}

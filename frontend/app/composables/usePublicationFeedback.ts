import type { FormIssue } from '~/types/forms'
import type { SemanticValidationResult } from '~/types/program'
import { formIssueToValidationResult } from '~/utils/semantic-validation'

export function usePublicationFeedback(options: {
  confirmationOpen: Ref<boolean>
  errorMessage: Ref<string>
  submissionIssues: Ref<FormIssue[]>
  reviewMessage: () => string
  focusIssue: () => Promise<void>
}) {
  const publicationIssues = ref<SemanticValidationResult[]>([])
  const issuesOpen = ref(false)

  function reset(): void {
    publicationIssues.value = []
    issuesOpen.value = false
    options.errorMessage.value = ''
  }

  async function handleFailure(): Promise<void> {
    options.confirmationOpen.value = false
    if (!options.errorMessage.value) {
      options.errorMessage.value = options.reviewMessage()
    }
    if (!publicationIssues.value.length) {
      publicationIssues.value = options.submissionIssues.value.map(formIssueToValidationResult)
    }
    issuesOpen.value = publicationIssues.value.length > 0
    if (!issuesOpen.value) {
      await nextTick()
      await options.focusIssue()
    }
  }

  async function closeIssues(): Promise<void> {
    issuesOpen.value = false
    await nextTick()
    await options.focusIssue()
  }

  return { publicationIssues, issuesOpen, reset, handleFailure, closeIssues }
}

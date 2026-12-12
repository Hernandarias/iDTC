import type { SemanticValidationResponse, SemanticValidationResult } from '~/types/program'

interface DraftPublication<T> {
  autosave: {
    flush: (options: { force: boolean }) => Promise<boolean>
    stop: () => void
  }
  validate: () => Promise<SemanticValidationResponse>
  publish: () => Promise<T>
}

type PublicationResult<T> =
  | { status: 'save-failed' }
  | { status: 'invalid'; issues: SemanticValidationResult[] }
  | { status: 'published'; value: T }

export async function publishAcademicDraft<T>(operation: DraftPublication<T>): Promise<PublicationResult<T>> {
  const saved = await operation.autosave.flush({ force: true })
  if (!saved) {
    return { status: 'save-failed' }
  }
  const validation = await operation.validate()
  if (!validation.publishable) {
    return {
      status: 'invalid',
      issues: validation.results.filter((issue) => issue.severity === 'VIOLATION'),
    }
  }
  operation.autosave.stop()
  const value = await operation.publish()
  return { status: 'published', value }
}

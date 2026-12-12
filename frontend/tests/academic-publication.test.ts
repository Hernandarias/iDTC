import { describe, expect, it, vi } from 'vitest'

import type { SemanticValidationResult } from '../app/types/program'
import { publishAcademicDraft } from '../app/utils/academic-publication'

describe('publicación de borradores académicos', () => {
  it('guarda y valida antes de detener el autoguardado y publicar', async () => {
    const steps: string[] = []
    const autosave = {
      flush: async () => {
        steps.push('save')
        return true
      },
      stop: () => {
        steps.push('stop')
      },
    }

    const result = await publishAcademicDraft({
      autosave,
      validate: async () => {
        steps.push('validate')
        return { semanticRelease: '2.0.0', publishable: true, results: [] }
      },
      publish: async () => {
        steps.push('publish')
        return { status: 'PUBLISHED' }
      },
    })

    expect(result).toEqual({ status: 'published', value: { status: 'PUBLISHED' } })
    expect(steps).toEqual(['save', 'validate', 'stop', 'publish'])
  })

  it('detiene la publicación si la validación detecta errores', async () => {
    const issue: SemanticValidationResult = {
      severity: 'VIOLATION',
      message: 'Falta completar un campo obligatorio',
      path: null,
      focusNode: null,
    }
    const autosave = { flush: async () => true, stop: vi.fn() }
    const publish = vi.fn()

    const result = await publishAcademicDraft({
      autosave,
      validate: async () => ({ semanticRelease: '2.0.0', publishable: false, results: [issue] }),
      publish,
    })

    expect(result).toEqual({ status: 'invalid', issues: [issue] })
    expect(publish).not.toHaveBeenCalled()
    expect(autosave.stop).not.toHaveBeenCalled()
  })
})

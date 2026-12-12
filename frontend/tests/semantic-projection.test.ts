import { describe, expect, it } from 'vitest'

import type { SemanticResourceSubmission } from '../app/types/semantic'
import {
  applyFormDefaults,
  changeSemanticResourceClass,
  evaluateSemanticCondition,
  projectSemanticResource,
} from '../app/utils/semantic-form'
import { field } from './fixtures/forms'

describe('formularios semánticos', () => {
  it('evalúa condiciones, aplica valores por defecto sólo a campos activos y limpia campos inactivos', () => {
    const node = field('hours', {
      condition: { operator: 'CLASS_EQUALS', value: 'urn:Online' },
      defaultValue: 1,
    })

    const active = applyFormDefaults({ classIri: 'urn:Online', properties: {} }, [node])
    expect(evaluateSemanticCondition(node.condition, active)).toBe(true)
    expect(active.properties['urn:hours']).toEqual([{ kind: 'LITERAL', literal: 1 }])

    const inactive = applyFormDefaults({ classIri: 'urn:OnSite', properties: {} }, [node])
    expect(inactive.properties['urn:hours']).toBeUndefined()

    const switched = changeSemanticResourceClass(active, 'urn:OnSite', [node])
    expect(projectSemanticResource(switched, [node]).properties['urn:hours']).toBeUndefined()
  })

  it('conserva las propiedades compatibles y descarta sólo las incompatibles al cambiar de clase', () => {
    const nodes = [
      field('hours', { applicableClassIris: ['urn:Online'] }),
      field('room', { applicableClassIris: ['urn:OnSite'] }),
    ]
    const original: SemanticResourceSubmission = {
      id: 'urn:item',
      classIri: 'urn:Item',
      properties: {
        'urn:hours': [{ kind: 'LITERAL', literal: 1 }],
        'urn:room': [{ kind: 'LITERAL', literal: 2 }],
      },
    }

    const switched = changeSemanticResourceClass(original, 'urn:Online', nodes)
    expect(switched.classIri).toBe('urn:Online')
    expect(switched.properties['urn:hours']).toEqual([{ kind: 'LITERAL', literal: 1 }])
    expect(switched.properties['urn:room']).toBeUndefined()
  })
})

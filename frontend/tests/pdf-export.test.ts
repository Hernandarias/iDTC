import { describe, expect, it } from 'vitest'

import { buildPdfDocument, formatPdfFilename } from '../app/utils/form-pdf-export'
import { field, form, item, tab } from './fixtures/forms'

describe('exportación PDF', () => {
  it('incluye los campos seleccionados, el idioma y el color principal de la instalación', () => {
    const hours = field('hours', { titleTranslations: { es: 'Horas', en: 'Hours' } })
    const document = buildPdfDocument({
      form: form([tab('details', [hours, field('excluded', { title: 'Información excluida' })])]),
      submission: item('root', 24),
      selectedNodeKeys: new Set(['details', 'hours']),
      title: 'Planificación académica',
      locale: 'en',
      t: (key: string) => key,
      appearance: { primary: '#008060' },
    })

    const content = JSON.stringify(document.content)
    expect(content).toContain('Hours')
    expect(content).toContain('24')
    expect(content).not.toContain('Información excluida')
    expect(content).toContain('#008060')
  })

  it('normaliza el título y usa el nombre alternativo si queda vacío', () => {
    const date = new Date(2026, 9, 11, 12, 34, 56)
    expect(formatPdfFilename('Planificación académica', 'Documento', date)).toBe(
      'Planificacion-academica_20261011_123456.pdf',
    )
    expect(formatPdfFilename('***', 'Documento', date)).toBe('Documento_20261011_123456.pdf')
  })
})

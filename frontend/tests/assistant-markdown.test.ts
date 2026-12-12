// @vitest-environment jsdom

import { describe, expect, it } from 'vitest'

import { renderAssistantMarkdown } from '../app/utils/assistant-markdown'

describe('renderizado de respuestas del asistente', () => {
  it('elimina etiquetas y atributos ejecutables conservando el texto', async () => {
    const html = await renderAssistantMarkdown(
      '<script>alert(1)</script><a href="javascript:alert(1)" onclick="alert(1)">contenido</a>',
    )
    const container = document.createElement('div')
    container.innerHTML = html

    expect(container.textContent).toContain('contenido')
    expect(container.querySelector('script, [onclick], [href^="javascript:"]')).toBeNull()
  })

  it('mantiene código literal y renderiza fórmulas y citas', async () => {
    const html = await renderAssistantMarkdown(
      '`$literal$`\n\n$x^2$\n\n[E1, CONOCIMIENTO_GENERAL]',
      'conocimiento general',
    )
    const container = document.createElement('div')
    container.innerHTML = html

    expect(container.querySelector('code')?.textContent).toBe('$literal$')
    expect(container.querySelector('.katex')).not.toBeNull()
    expect([...container.querySelectorAll('.chat-citation-badge')].map((badge) => badge.textContent)).toEqual(
      ['E1', 'conocimiento general'],
    )
  })
})

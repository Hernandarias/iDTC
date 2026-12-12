import { describe, expect, it } from 'vitest'

import { appearanceStyles, resolveAppearance } from '../shared/appearance'

describe('apariencia por instalación', () => {
  it('conserva la marca predeterminada y acepta sobrescrituras parciales', () => {
    const appearance = resolveAppearance({ lightText: '#222222' })
    expect(appearance.primary).toBe('#6849f2')
    expect(appearance.light.Text).toBe('#222222')
    expect(appearance.dark.Text).toBe('#f7f7ff')
    const css = appearanceStyles({})
    expect(css).toContain('--line-soft:#eeebfb')
    expect(css).toContain('--line-soft:#2b2d43')
    expect(css).toContain('--assistant-gradient-end:#8b5cf6')
    expect(css).toContain('--control:rgb(32 34 54 / 92%)')
  })

  it('propaga colores personalizados a ambos temas y admite colores funcionales', () => {
    const appearance = resolveAppearance({ primary: '#008060', accent: '#dc8200' })
    expect(appearance.primaryDark).not.toBe('#5035d7')
    expect(appearance.light.Line).not.toBe('#dedaf8')
    expect(appearance.dark.Background).not.toBe('#10111b')

    const css = appearanceStyles({ primary: '#008060', lightControl: 'rgb(255 255 255 / 88%)' })
    expect(css).toContain('--brand-primary:#008060')
    expect(css).toContain('--control:rgb(255 255 255 / 88%)')
    expect(css).toContain('html[data-theme="dark"]')
    expect(css).not.toContain('#6849f2')
    expect(css).not.toContain('#8b5cf6')
  })

  it('descarta valores inválidos o inseguros', () => {
    expect(resolveAppearance({ primary: 'invalid' }).primary).toBe('#6849f2')
    expect(resolveAppearance({ primary: '#12345' }).primary).toBe('#6849f2')
    expect(appearanceStyles({ fontFamily: '</style><script>alert(1)</script>' })).not.toContain('</style>')
  })
})

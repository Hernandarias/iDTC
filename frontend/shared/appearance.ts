export const appearanceDefaults = {
  fontFamily: "'Nunito', system-ui, -apple-system, BlinkMacSystemFont, 'Segoe UI', sans-serif",
  headingFontFamily: '',
  primary: '#6849f2',
  primaryDark: '',
  accent: '#11a9c7',
  lightBackground: '',
  lightBackgroundSecondary: '',
  lightPanel: '',
  lightControl: '',
  lightText: '',
  lightMuted: '',
  lightLine: '',
  darkBackground: '',
  darkBackgroundSecondary: '',
  darkPanel: '',
  darkControl: '',
  darkText: '',
  darkMuted: '',
  darkLine: '',
}

export type InstallationAppearance = Partial<Record<keyof typeof appearanceDefaults, unknown>>

const HEX_COLOR_PATTERN = /^#(?:[a-f\d]{3}|[a-f\d]{6})$/i
const SAFE_CSS_COLOR_PATTERN =
  /^(?:#(?:[a-f\d]{3}|[a-f\d]{4}|[a-f\d]{6}|[a-f\d]{8})|(?:rgba?|hsla?)\(\s*[\d.\s,%/-]+\s*\))$/i

function hexColor(value: unknown, fallback: string): string {
  if (typeof value !== 'string') {
    return fallback
  }
  const normalized = value.trim()
  if (HEX_COLOR_PATTERN.test(normalized)) {
    return normalized
  }
  return fallback
}

function cssColor(value: unknown, fallback: string): string {
  if (typeof value !== 'string') {
    return fallback
  }
  const normalized = value.trim()
  if (SAFE_CSS_COLOR_PATTERN.test(normalized)) {
    return normalized
  }
  return fallback
}

function font(value: unknown, fallback: string): string {
  if (typeof value !== 'string' || !value.trim() || value.length > 240 || /[;{}<>\\]/.test(value)) {
    return fallback
  }
  return value.trim()
}

function mix(hex: string, base: string, weight: number): string {
  function channels(value: string): number[] {
    let digits = value.slice(1)
    if (digits.length === 3) {
      digits = [...digits].map((digit) => digit + digit).join('')
    }
    return [0, 2, 4].map((offset) => Number.parseInt(digits.slice(offset, offset + 2), 16))
  }
  const background = channels(base)
  return (
    '#' +
    channels(hex)
      .map((channel, index) => {
        const other = background[index] ?? 0
        return Math.round(channel * weight + other * (1 - weight))
          .toString(16)
          .padStart(2, '0')
      })
      .join('')
  )
}

export function resolveAppearance(input: InstallationAppearance = {}) {
  const primary = hexColor(input.primary, appearanceDefaults.primary)
  const originalBrand = primary.toLowerCase() === appearanceDefaults.primary
  const fontFamily = font(input.fontFamily, appearanceDefaults.fontFamily)
  let primaryDark = mix(primary, '#000000', 0.82)
  let light = {
    Background: mix(primary, '#ffffff', 0.04),
    BackgroundSecondary: mix(primary, '#ffffff', 0.08),
    Panel: '#ffffff',
    Control: '#ffffff',
    Text: mix(primary, '#111111', 0.15),
    Muted: mix(primary, '#777777', 0.15),
    Line: mix(primary, '#ffffff', 0.19),
  }
  let dark = {
    Background: mix(primary, '#101010', 0.04),
    BackgroundSecondary: mix(primary, '#171717', 0.06),
    Panel: mix(primary, '#181818', 0.07),
    Control: mix(primary, '#202020', 0.1),
    Text: mix(primary, '#ffffff', 0.025),
    Muted: mix(primary, '#b7b7b7', 0.12),
    Line: mix(primary, '#383838', 0.15),
  }
  if (originalBrand) {
    primaryDark = '#5035d7'
    light = {
      Background: '#f5f7ff',
      BackgroundSecondary: '#edf3ff',
      Panel: '#ffffff',
      Control: 'rgb(255 255 255 / 88%)',
      Text: '#111536',
      Muted: '#69718f',
      Line: '#dedaf8',
    }
    dark = {
      Background: '#10111b',
      BackgroundSecondary: '#171827',
      Panel: '#181a29',
      Control: 'rgb(32 34 54 / 92%)',
      Text: '#f7f7ff',
      Muted: '#a7adc6',
      Line: '#383a55',
    }
  }
  for (const key of Object.keys(light) as (keyof typeof light)[]) {
    light[key] = cssColor(input[`light${key}`], light[key])
    dark[key] = cssColor(input[`dark${key}`], dark[key])
  }
  return {
    primary,
    primaryDark: cssColor(input.primaryDark, primaryDark),
    accent: cssColor(input.accent, appearanceDefaults.accent),
    fontFamily,
    headingFontFamily: font(input.headingFontFamily, fontFamily),
    light,
    dark,
  }
}

export function appearanceStyles(input: InstallationAppearance): string {
  const appearance = resolveAppearance(input)
  const originalBrand = appearance.primary.toLowerCase() === appearanceDefaults.primary
  const shared = {
    '--brand-primary': appearance.primary,
    '--brand-primary-strong': appearance.primaryDark,
    '--accent': appearance.accent,
    '--font-sans': appearance.fontFamily,
    '--font-heading': appearance.headingFontFamily,
  }
  function paletteTokens(palette: typeof appearance.light, controlOpacity: number) {
    let control = palette.Control
    if (HEX_COLOR_PATTERN.test(palette.Control)) {
      control = `color-mix(in srgb, ${palette.Control} ${controlOpacity}%, transparent)`
    }
    return {
      '--bg': palette.Background,
      '--bg-secondary': palette.BackgroundSecondary,
      '--panel': palette.Panel,
      '--control': control,
      '--text': palette.Text,
      '--muted': palette.Muted,
      '--line': palette.Line,
    }
  }
  function declarations(tokens: Record<string, string>): string {
    return Object.entries(tokens)
      .map(([name, value]) => `${name}:${value}`)
      .join(';')
  }
  const light: Record<string, string> = { ...shared, ...paletteTokens(appearance.light, 88) }
  const dark: Record<string, string> = paletteTokens(appearance.dark, 92)
  if (originalBrand && appearance.accent.toLowerCase() === appearanceDefaults.accent) {
    light['--avatar-background'] = 'linear-gradient(135deg, #6849f22e, #11a9c726)'
  }
  if (originalBrand) {
    light['--line-soft'] = '#eeebfb'
    light['--particle'] = '#8f7af8'
    light['--shadow-tint'] = '#362d87'
    light['--shadow-strong-tint'] = '#2c2078'
    light['--assistant-gradient-end'] = '#8b5cf6'
    light['--assistant-ring'] = '#b19aff'
    light['--assistant-glow'] = '#a98cff'
    light['--assistant-hover'] = '#402daa'
    dark['--line-soft'] = '#2b2d43'
    dark['--particle'] = '#a997ff'
  } else {
    light['--line-soft'] = 'color-mix(in srgb, var(--line) 48%, var(--panel))'
    light['--particle'] = 'color-mix(in srgb, var(--brand-primary) 75%, white)'
  }
  if (appearance.light.Panel === '#ffffff' && appearance.dark.Panel === '#181a29') {
    light['--panel-overlay'] = 'rgb(255 255 255 / 78%)'
    dark['--panel-overlay'] = 'rgb(24 26 41 / 78%)'
  }
  return `:root{${declarations(light)}}html[data-theme="dark"]{${declarations(dark)}}`
}

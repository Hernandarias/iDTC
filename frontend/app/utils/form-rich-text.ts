export type RichTextSegment = { kind: 'text'; text: string } | { kind: 'link'; text: string; href: string }

const INLINE_LINK_PATTERN = /\[([^\]\r\n]+)\]\((https?:\/\/[^\s)]+)\)/g

function safeHttpHref(raw: string): string | null {
  try {
    const parsed = new URL(raw)
    if (parsed.protocol === 'https:' || parsed.protocol === 'http:') {
      return parsed.toString()
    }
    return null
  } catch {
    return null
  }
}

export function parseInlineMarkdownLinks(value: string | null | undefined): RichTextSegment[] {
  if (!value) {
    return []
  }
  const segments: RichTextSegment[] = []
  let lastIndex = 0
  INLINE_LINK_PATTERN.lastIndex = 0
  let match = INLINE_LINK_PATTERN.exec(value)
  while (match !== null) {
    const [full, rawLabel = '', rawUrl = ''] = match
    const start = match.index
    if (start > lastIndex) {
      segments.push({ kind: 'text', text: value.slice(lastIndex, start) })
    }
    const href = safeHttpHref(rawUrl.trim())
    const label = rawLabel.trim()
    if (href && label) {
      segments.push({ kind: 'link', text: label, href })
    } else {
      segments.push({ kind: 'text', text: full })
    }
    lastIndex = start + full.length
    match = INLINE_LINK_PATTERN.exec(value)
  }
  if (lastIndex < value.length) {
    segments.push({ kind: 'text', text: value.slice(lastIndex) })
  }
  return segments
}

export function stripInlineMarkdownLinks(value: string | null | undefined): string {
  if (!value) {
    return ''
  }
  return parseInlineMarkdownLinks(value)
    .map((segment) => segment.text)
    .join('')
}

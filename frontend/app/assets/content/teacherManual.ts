import { Marked, type Token } from 'marked'

import source from './manual-docente.md?raw'

export const manualLanguage = 'es-UY'

const markdown = new Marked({
  renderer: {
    html() {
      return ''
    },
    link({ href, tokens }) {
      if (/^https?:\/\//i.test(href)) {
        return false
      }
      return this.parser.parseInline(tokens)
    },
    image({ href }) {
      if (isCapture(href)) {
        return false
      }
      return ''
    },
  },
})

export function normalizeManualText(value: string): string {
  return value.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase()
}

function manualId(title: string): string {
  return normalizeManualText(title)
    .replace(/[^\p{L}\p{N}]+/gu, '-')
    .replace(/^-|-$/g, '')
}

type DraftSection = { id: string; title: string; tokens: Token[] }
type DraftChapter = DraftSection & { topics: DraftSection[] }
type ManualCapture = { src: string; description: string }

function isCapture(href: string): boolean {
  return /^\/help\/[\w-]+\.webp$/.test(href)
}

function renderSection(section: DraftSection) {
  let locationHtml = ''
  let locationCapture: ManualCapture | undefined
  const body: Token[] = []
  const captures: ManualCapture[] = []

  for (const token of section.tokens) {
    if (token.type === 'paragraph') {
      const location = token.text.match(/^\*\*Dónde está:\*\*\s+(.+)$/s)
      if (!locationHtml && location?.[1]) {
        locationHtml = markdown.parseInline(location[1], { async: false })
        continue
      }

      const image = token.tokens?.[0]
      if (token.tokens?.length === 1 && image?.type === 'image' && isCapture(image.href)) {
        if (image.text.startsWith('Ubicación: ')) {
          locationCapture = { src: image.href, description: image.text.slice('Ubicación: '.length) }
        } else {
          captures.push({ src: image.href, description: image.text })
        }
        continue
      }
    }
    body.push(token)
  }

  return {
    id: section.id,
    title: section.title,
    locationHtml,
    locationCapture,
    html: markdown.parser(body),
    captures,
    searchText: normalizeManualText([section.title, ...section.tokens.map((token) => token.raw)].join(' ')),
  }
}

function readManual() {
  const chapters: DraftChapter[] = []
  let chapter: DraftChapter | undefined
  let section: DraftSection | undefined

  for (const token of markdown.lexer(source)) {
    if (token.type === 'heading') {
      if (token.depth === 1) {
        continue
      }
      if (token.depth === 2) {
        chapter = { title: token.text, id: manualId(token.text), tokens: [], topics: [] }
        chapters.push(chapter)
        section = chapter
        continue
      }
      if (token.depth === 3 && chapter) {
        section = { title: token.text, id: manualId(token.text), tokens: [] }
        chapter.topics.push(section)
        continue
      }
    }
    section?.tokens.push(token)
  }

  return chapters.map((item) => ({ ...renderSection(item), topics: item.topics.map(renderSection) }))
}

export const manualChapters = readManual()

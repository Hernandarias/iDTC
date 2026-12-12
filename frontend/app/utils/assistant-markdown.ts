export async function renderAssistantMarkdown(
  text: string,
  generalKnowledgeLabel = 'Conocimiento general',
): Promise<string> {
  if (!import.meta.client) {
    return ''
  }
  const [{ marked }, { default: DOMPurify }, { default: katex }] = await Promise.all([
    import('marked'),
    import('dompurify'),
    import('katex'),
  ])

  //el código conserva su contenido literal; no se procesa como fórmula ni como cita
  const codeBlocks: string[] = []
  const inlineCodes: string[] = []

  let prepared = text
    .replace(
      /`(\[(?:E\d+|CONOCIMIENTO[\s_-]*GENERAL)(?:\s*[,;]\s*(?:E\d+|CONOCIMIENTO[\s_-]*GENERAL))*\])`/gi,
      '$1',
    )
    .replace(/(```[\s\S]*?```|~~~[\s\S]*?~~~)/g, (match: string) => {
      codeBlocks.push(match)
      return `IDTCCODEBLOCK${codeBlocks.length - 1}END`
    })
    .replace(/(`[^`\n]+?`)/g, (match: string) => {
      inlineCodes.push(match)
      return `IDTCINLINECODE${inlineCodes.length - 1}END`
    })

  const math: string[] = []
  const token = (formula: string, displayMode: boolean): string => {
    try {
      const rendered = katex.renderToString(formula.trim(), {
        displayMode,
        throwOnError: false,
        trust: false,
      })
      math.push(rendered)
      return `IDTCMATHTOKEN${math.length - 1}END`
    } catch (error) {
      console.debug('Failed to render math formula', error)
      return formula
    }
  }

  prepared = prepared
    .replace(/\$\$([\s\S]+?)\$\$/g, (_, formula: string) => token(formula, true))
    .replace(/\\\[([\s\S]+?)\\\]/g, (_, formula: string) => token(formula, true))
    .replace(/\\\((.+?)\\\)/g, (_, formula: string) => token(formula, false))
    .replace(/(?<!\\)\$([^$\n]+?)\$/g, (_, formula: string) => token(formula, false))

  prepared = prepared.replace(/([^\n])\n([ \t]*(?:---|\*\*\*|___)[ \t]*)(?=\n|$)/g, '$1\n\n$2\n')

  //las cursivas entre comillas se expresan con guiones bajos para evitar ambigüedad dentro de negritas
  prepared = prepared.replace(/(?<!\*)\*([“"'«][^*\n]+?[”"'»])\*(?!\*)/g, '_$1_')

  const escapeLabel = (value: string): string =>
    value.replaceAll('&', '&amp;').replaceAll('<', '&lt;').replaceAll('>', '&gt;')
  prepared = prepared.replace(
    /\[\s*((?:(?:E\d+|CONOCIMIENTO[\s_-]*GENERAL)(?:\s*[,;]\s*(?:E\d+|CONOCIMIENTO[\s_-]*GENERAL))*))\s*\]/gi,
    (_, inner: string) => {
      const tokens = inner.split(/\s*[,;]\s*/)
      return tokens
        .map((token) => {
          if (/^E\d+$/i.test(token)) {
            return `<span class="chat-citation-badge">${token.toUpperCase()}</span>`
          }
          if (/^CONOCIMIENTO[\s_-]*GENERAL$/i.test(token)) {
            return `<span class="chat-citation-badge">${escapeLabel(generalKnowledgeLabel)}</span>`
          }
          return token
        })
        .join(' ')
    },
  )

  codeBlocks.forEach((block, index) => {
    prepared = prepared.replace(`IDTCCODEBLOCK${index}END`, () => block)
  })
  inlineCodes.forEach((code, index) => {
    prepared = prepared.replace(`IDTCINLINECODE${index}END`, () => code)
  })

  const raw = String(await marked.parse(prepared, { gfm: true, breaks: true }))

  //se limpia el HTML del mensaje antes de insertar las fórmulas generadas por KaTeX con trust deshabilitado
  let safe = DOMPurify.sanitize(raw, {
    FORBID_TAGS: ['img', 'style', 'script', 'iframe'],
    ALLOW_DATA_ATTR: false,
  })

  math.forEach((rendered, index) => {
    safe = safe.replaceAll(`IDTCMATHTOKEN${index}END`, () => rendered)
  })

  return safe
}

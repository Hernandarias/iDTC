import type { CompiledFormNode } from '~/types/forms'

type LocalizedNodeText = Pick<
  CompiledFormNode,
  | 'title'
  | 'titleTranslations'
  | 'description'
  | 'descriptionTranslations'
  | 'itemLabel'
  | 'itemLabelTranslations'
>

export function localizedNodeTitle(node: LocalizedNodeText, locale: string): string {
  return localizedNodeText(node.titleTranslations, node.title, locale)
}

export function localizedNodeDescription(node: LocalizedNodeText, locale: string): string {
  return localizedNodeText(node.descriptionTranslations, node.description, locale)
}

export function localizedNodeItemLabel(node: LocalizedNodeText, locale: string): string {
  return localizedNodeText(node.itemLabelTranslations, node.itemLabel, locale)
}

function localizedNodeText(
  translations: Record<string, string> | null | undefined,
  fallback: string | null | undefined,
  locale: string,
): string {
  const entries = Object.entries(translations || {})
    .map(([key, value]) => [normalizeLocale(key), value.trim()] as const)
    .filter(([, value]) => Boolean(value))
  const requested = normalizeLocale(locale)
  const language = requested.split('-')[0]

  return (
    entries.find(([key]) => key === requested)?.[1] ||
    entries.find(([key]) => key === language)?.[1] ||
    entries.find(([key]) => key.split('-')[0] === language)?.[1] ||
    fallback?.trim() ||
    entries[0]?.[1] ||
    ''
  )
}

function normalizeLocale(value: string): string {
  return value.trim().replace('_', '-').toLocaleLowerCase()
}

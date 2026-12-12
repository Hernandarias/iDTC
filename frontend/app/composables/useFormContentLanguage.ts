import type { ComputedRef, InjectionKey } from 'vue'

const FormContentLanguageKey: InjectionKey<ComputedRef<string>> = Symbol('form-content-language')

export function provideFormContentLanguage(language: ComputedRef<string>): void {
  provide(FormContentLanguageKey, language)
}

export function useFormContentLanguage(): ComputedRef<string> {
  const { locale } = useI18n()
  return inject(
    FormContentLanguageKey,
    computed(() => locale.value),
  )
}

export function useFormRuntimeTranslation(language = useFormContentLanguage()) {
  const { availableLocales, locale, localeCodes, loadLocaleMessages, t } = useI18n()

  watchEffect(() => {
    const targetLocale = matchingLocale(localeCodes.value, primaryLanguage(language.value))
    if (targetLocale && !availableLocales.includes(targetLocale)) {
      void loadLocaleMessages(targetLocale)
    }
  })

  return (key: string, values: Record<string, unknown> = {}): string => {
    const requested = primaryLanguage(language.value)
    const targetLocale = matchingLocale(localeCodes.value, requested)
    if (targetLocale) {
      const translated = t(key, values, { locale: targetLocale })
      if (translated !== key) {
        return translated
      }
    }
    return t(key, values, { locale: locale.value })
  }
}

function matchingLocale<TLocale extends string>(
  locales: readonly TLocale[],
  requested: string,
): TLocale | null {
  for (const candidate of locales) {
    if (primaryLanguage(candidate) === requested) {
      return candidate
    }
  }
  return null
}

function primaryLanguage(value: string): string {
  return value.trim().toLocaleLowerCase().split(/[-_]/)[0] || ''
}

import { appearanceStyles } from '#shared/appearance'

export default defineNuxtPlugin(() => {
  const appearance = useRuntimeConfig().public.appearance
  useHead({ style: [{ key: 'installation-appearance', textContent: appearanceStyles(appearance) }] })
})

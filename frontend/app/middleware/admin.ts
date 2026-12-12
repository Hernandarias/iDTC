export default defineNuxtRouteMiddleware(() => {
  if (import.meta.server) {
    return
  }
  const auth = useAuth()
  if (!auth.isAdmin.value) {
    return abortNavigation(
      createError({ statusCode: 403, statusMessage: useNuxtApp().$i18n.t('errors.ACCESS_DENIED') }),
    )
  }
})

export default defineNuxtRouteMiddleware(async (to) => {
  if (import.meta.server) {
    return
  }
  const auth = useAuth()
  await auth.initialize()
  if (!auth.isAuthenticated.value) {
    const localePath = useLocalePath()
    return navigateTo({ path: localePath('/login'), query: { redirect: to.fullPath } })
  }
})

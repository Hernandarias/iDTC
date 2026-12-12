export default defineNuxtRouteMiddleware(async () => {
  if (import.meta.server) {
    return
  }
  const auth = useAuth()
  await auth.initialize()
  if (auth.isAuthenticated.value) {
    const localePath = useLocalePath()
    let destination = '/'
    if (auth.isAdmin.value) {
      destination = '/admin/users'
    }
    return navigateTo(localePath(destination))
  }
})

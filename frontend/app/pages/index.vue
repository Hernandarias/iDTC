<script setup lang="ts">
const auth = useAuth()
const localePath = useLocalePath()

const destination = computed(() => {
  if (auth.user.value?.role === 'ADMIN') {
    return localePath('/admin/users')
  }
  if (auth.user.value?.role === 'TEACHER') {
    return localePath('/teacher/programs')
  }
  return ''
})

onMounted(async () => {
  try {
    await auth.initialize()
    const path = destination.value
    await navigateTo(path || { path: localePath('/login'), query: { redirect: '/' } }, { replace: true })
  } catch (error) {
    showError(error as Error)
  }
})
</script>

<template>
  <main class="simple-page">
    <div class="courses-loading">
      <span class="spinner brand" />
      {{ $t('common.loading') }}
    </div>
  </main>
</template>

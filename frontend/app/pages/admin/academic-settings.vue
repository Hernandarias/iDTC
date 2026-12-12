<script setup lang="ts">
definePageMeta({ middleware: ['auth', 'admin'] })

const localePath = useLocalePath()

await navigateTo(localePath('/admin/forms'), { replace: true })
</script>

<template>
  <div />
</template>

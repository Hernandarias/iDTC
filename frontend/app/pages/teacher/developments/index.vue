<script setup lang="ts">
definePageMeta({ layout: 'teacher', middleware: ['auth', 'teacher'] })

const localePath = useLocalePath()
await navigateTo(localePath('/teacher/plannings'), { replace: true })
</script>

<template>
  <span />
</template>

<script setup lang="ts">
import type { AcademicAccessRole } from '~/types/collaboration'

const props = defineProps<{
  role: AcademicAccessRole | null
}>()

const { t } = useI18n()

const label = computed(() => {
  if (props.role === 'OWNER') {
    return t('collaboration.own')
  }
  if (props.role === 'EDITOR') {
    return t('collaboration.sharedEditor')
  }
  if (props.role === 'READER') {
    return t('collaboration.sharedReader')
  }
  return t('collaboration.contextOnly')
})
</script>

<template>
  <AppBadge variant="surface">{{ label }}</AppBadge>
</template>

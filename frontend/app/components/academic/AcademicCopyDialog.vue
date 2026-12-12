<script setup lang="ts">
defineProps<{
  open: boolean
  busy: boolean
  title: string
  description: string
  confirmLabel: string
}>()

const emit = defineEmits<{ close: []; confirm: [] }>()
</script>

<template>
  <AppDialog
    :open="open"
    size="small"
    variant="confirmation"
    icon="content_copy"
    :title="title"
    :description="description"
    :close-disabled="busy"
    @close="emit('close')"
  >
    <template #footer>
      <button
        class="secondary-btn"
        type="button"
        :disabled="busy"
        @click="emit('close')"
      >
        {{ $t('common.cancel') }}
      </button>
      <button
        class="primary-btn"
        type="button"
        :disabled="busy"
        @click="emit('confirm')"
      >
        {{ confirmLabel }}
      </button>
    </template>
  </AppDialog>
</template>

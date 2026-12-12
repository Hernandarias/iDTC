<script setup lang="ts">
defineProps<{
  open: boolean
  title: string
  description: string
  confirmLabel: string
  messages: string[]
}>()
const emit = defineEmits<{ close: [] }>()
</script>

<template>
  <AppDialog
    :open="open"
    class="publication-issues"
    variant="confirmation"
    size="medium"
    role="alertdialog"
    tone="danger"
    icon="assignment_late"
    :title="title"
    :description="description"
    @close="emit('close')"
  >
    <ul>
      <li
        v-for="(message, index) in messages"
        :key="index"
      >
        {{ message }}
      </li>
    </ul>
    <template #footer>
      <button
        class="primary-btn"
        type="button"
        @click="emit('close')"
      >
        {{ confirmLabel }}
      </button>
    </template>
  </AppDialog>
</template>

<script setup lang="ts">
defineProps<{ title: string; description: string; embedded?: boolean }>()
const open = ref(false)
</script>

<template>
  <span
    class="action-info"
    :class="{ 'is-embedded': embedded }"
  >
    <button
      class="icon-btn"
      :class="{ 'action-info-embedded-btn': embedded }"
      type="button"
      :aria-label="title"
      :title="title"
      @click.stop="open = true"
    >
      <span
        class="material-symbols-rounded"
        aria-hidden="true"
      >
        info
      </span>
    </button>
    <AppDialog
      :open="open"
      size="small"
      :title="title"
      @close="open = false"
    >
      <p class="action-info-description">{{ description }}</p>
      <template #footer>
        <button
          class="secondary-btn"
          type="button"
          @click="open = false"
        >
          {{ $t('common.close') }}
        </button>
      </template>
    </AppDialog>
  </span>
</template>

<style scoped>
.action-info {
  display: inline-flex;
  vertical-align: middle;
  flex: 0 0 auto;
}

.action-info.is-embedded {
  align-self: stretch;
  align-items: stretch;
}

.action-info-embedded-btn {
  width: 34px;
  height: auto;
  min-height: 100%;
  border-radius: 0;
  color: inherit;
  opacity: 0.88;
}

.action-info-embedded-btn:hover {
  background: color-mix(in srgb, var(--on-brand) 16%, transparent);
  color: inherit;
  opacity: 1;
}

.action-info-embedded-btn .material-symbols-rounded {
  font-size: 18px;
}

.action-info-description {
  margin: 0;
  color: var(--text);
  line-height: 1.7;
  overflow-wrap: anywhere;
}
</style>

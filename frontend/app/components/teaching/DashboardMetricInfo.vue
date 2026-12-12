<script setup lang="ts">
defineProps<{ topic: string }>()
const open = ref(false)
</script>

<template>
  <span class="metric-info">
    <button
      class="icon-btn"
      type="button"
      :aria-label="$t('deliveries.detail.dashboard.explain')"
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
      :title="$t(`deliveries.detail.dashboard.definitions.${topic}.title`)"
      @close="open = false"
    >
      <p class="metric-definition">{{ $t(`deliveries.detail.dashboard.definitions.${topic}.text`) }}</p>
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
.metric-info {
  display: inline-flex;
  vertical-align: middle;
  flex: 0 0 auto;
}

.metric-info .icon-btn {
  width: 28px;
  height: 28px;
  min-height: 28px;
  color: var(--brand-primary);
}

.metric-info .material-symbols-rounded {
  font-size: 18px;
}

.metric-definition {
  margin: 0;
  color: var(--text);
  line-height: 1.7;
  overflow-wrap: anywhere;
}
</style>

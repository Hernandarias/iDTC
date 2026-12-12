<script setup lang="ts">
const props = defineProps<{ page: number; pageSize: number; total: number; busy?: boolean }>()
const emit = defineEmits<{ 'update:page': [page: number] }>()
const pages = computed(() => Math.max(1, Math.ceil(props.total / props.pageSize)))
</script>

<template>
  <nav
    v-if="total > pageSize"
    class="course-pagination app-pagination"
    :aria-label="$t('common.pagination.label')"
  >
    <button
      class="icon-btn"
      type="button"
      :disabled="busy || page === 0"
      :aria-label="$t('deliveries.list.previous')"
      @click="emit('update:page', page - 1)"
    >
      <span
        class="material-symbols-rounded"
        aria-hidden="true"
      >
        chevron_left
      </span>
    </button>
    <span>{{ $t('common.pagination.page', { page: page + 1, pages }) }}</span>
    <button
      class="icon-btn"
      type="button"
      :disabled="busy || page + 1 >= pages"
      :aria-label="$t('deliveries.list.next')"
      @click="emit('update:page', page + 1)"
    >
      <span
        class="material-symbols-rounded"
        aria-hidden="true"
      >
        chevron_right
      </span>
    </button>
  </nav>
</template>

<style scoped>
.app-pagination {
  margin-top: 12px;
  gap: 10px;
}

.app-pagination .icon-btn {
  flex: 0 0 34px;
}

.app-pagination .icon-btn:disabled {
  opacity: 0.4;
  cursor: default;
}
</style>

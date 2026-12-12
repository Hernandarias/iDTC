<script setup lang="ts">
const props = withDefaults(defineProps<{ from?: string; to?: string; busy?: boolean }>(), {
  from: '',
  to: '',
  busy: false,
})
const emit = defineEmits<{ apply: [from: string, to: string] }>()
const start = ref(props.from)
const end = ref(props.to)
watch(
  () => [props.from, props.to],
  () => {
    start.value = props.from
    end.value = props.to
  },
)
function reset(): void {
  start.value = ''
  end.value = ''
  emit('apply', '', '')
}
</script>

<template>
  <form
    class="dashboard-filter-bar"
    @submit.prevent="emit('apply', start, end)"
  >
    <label class="field">
      <span>{{ $t('deliveries.detail.dashboard.filters.from') }}</span>
      <input
        v-model="start"
        class="input"
        type="date"
        :max="end || undefined"
      />
    </label>
    <label class="field">
      <span>{{ $t('deliveries.detail.dashboard.filters.to') }}</span>
      <input
        v-model="end"
        class="input"
        type="date"
        :min="start || undefined"
      />
    </label>
    <button
      class="primary-btn compact"
      type="submit"
      :disabled="busy || Boolean(start && end && start > end)"
    >
      <span
        v-if="busy"
        class="spinner"
        aria-hidden="true"
      />
      {{ $t('deliveries.detail.dashboard.filters.apply') }}
    </button>
    <button
      class="secondary-btn compact"
      type="button"
      :disabled="busy"
      @click="reset"
    >
      {{ $t('deliveries.detail.dashboard.filters.reset') }}
    </button>
  </form>
</template>

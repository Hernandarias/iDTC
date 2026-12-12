<script setup lang="ts" generic="T extends string = string">
export interface StatusMultiOption<V extends string = string> {
  value: V
  label: string
}

const props = defineProps<{
  modelValue: T[]
  options: StatusMultiOption<T>[]
  label: string
  prefix?: string
}>()

const emit = defineEmits<{
  'update:modelValue': [value: T[]]
}>()

const { t } = useI18n()
const open = ref(false)
const rootRef = ref<HTMLElement | null>(null)

const summaryLabel = computed(() => {
  if (props.modelValue.length === 0) {
    return t('common.none')
  }
  if (props.modelValue.length === props.options.length) {
    return t('common.all')
  }
  const labels: string[] = []
  for (const option of props.options) {
    if (props.modelValue.includes(option.value)) {
      labels.push(option.label)
    }
  }
  return labels.join(', ')
})

function isSelected(value: T): boolean {
  return props.modelValue.includes(value)
}

function toggle(value: T): void {
  const next = new Set<T>(props.modelValue)
  if (next.has(value)) {
    next.delete(value)
  } else {
    next.add(value)
  }
  const ordered: T[] = []
  for (const option of props.options) {
    if (next.has(option.value)) {
      ordered.push(option.value)
    }
  }
  emit('update:modelValue', ordered)
}

function onPointerDown(event: PointerEvent): void {
  if (!open.value || !rootRef.value) {
    return
  }
  if (event.target instanceof Node && !rootRef.value.contains(event.target)) {
    open.value = false
  }
}

function onKeyDown(event: KeyboardEvent): void {
  if (open.value && event.key === 'Escape') {
    open.value = false
  }
}

onMounted(() => {
  document.addEventListener('pointerdown', onPointerDown)
  document.addEventListener('keydown', onKeyDown)
})

onBeforeUnmount(() => {
  document.removeEventListener('pointerdown', onPointerDown)
  document.removeEventListener('keydown', onKeyDown)
})
</script>

<template>
  <div
    ref="rootRef"
    class="status-multi-filter"
    :class="{ open }"
  >
    <button
      type="button"
      class="input status-multi-trigger"
      :aria-label="label"
      :aria-expanded="open"
      aria-haspopup="listbox"
      @click="open = !open"
    >
      <span
        class="material-symbols-rounded status-multi-leading"
        aria-hidden="true"
      >
        filter_alt
      </span>
      <span
        v-if="prefix"
        class="status-multi-prefix"
      >
        {{ prefix }}:
      </span>
      <span class="status-multi-label">{{ summaryLabel }}</span>
      <span
        class="material-symbols-rounded status-multi-caret"
        aria-hidden="true"
      >
        expand_more
      </span>
    </button>

    <div
      v-if="open"
      class="status-multi-menu"
      role="listbox"
      aria-multiselectable="true"
      :aria-label="label"
    >
      <label
        v-for="option in options"
        :key="option.value"
        class="status-multi-option"
        :class="{ selected: isSelected(option.value) }"
      >
        <input
          type="checkbox"
          :checked="isSelected(option.value)"
          @change="toggle(option.value)"
        />
        <span>{{ option.label }}</span>
      </label>
    </div>
  </div>
</template>

<style scoped>
.status-multi-filter {
  position: relative;
  min-width: 215px;
}

.status-multi-trigger {
  display: flex;
  width: 100%;
  min-height: 44px;
  align-items: center;
  gap: 6px;
  padding: 0 12px;
  cursor: pointer;
  text-align: left;
}

.status-multi-filter.open .status-multi-trigger {
  border-color: var(--brand-primary);
  box-shadow: 0 0 0 3px color-mix(in srgb, var(--brand-primary) 12%, transparent);
}

.status-multi-leading,
.status-multi-caret {
  flex: 0 0 auto;
  color: var(--muted);
  font-size: 20px;
}

.status-multi-prefix {
  flex: 0 0 auto;
  color: var(--muted);
  font-size: 0.78rem;
  font-weight: 800;
  white-space: nowrap;
}

.status-multi-label {
  overflow: hidden;
  flex: 1 1 auto;
  min-width: 0;
  font-weight: 700;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.status-multi-caret {
  transition: transform 0.18s ease;
}

.status-multi-filter.open .status-multi-caret {
  transform: rotate(180deg);
}

.status-multi-menu {
  position: absolute;
  z-index: 30;
  top: calc(100% + 6px);
  right: 0;
  left: 0;
  display: grid;
  gap: 2px;
  min-width: 215px;
  padding: 6px;
  border: 1px solid var(--line);
  border-radius: 14px;
  background: var(--panel);
  box-shadow: 0 18px 42px color-mix(in srgb, var(--shadow-color) 16%, transparent);
}

.status-multi-option {
  display: flex;
  min-height: 38px;
  align-items: center;
  gap: 10px;
  padding: 6px 10px;
  border-radius: 10px;
  color: var(--text);
  cursor: pointer;
  font-size: 0.86rem;
  font-weight: 750;
}

.status-multi-option:hover {
  background: color-mix(in srgb, var(--brand-primary) 8%, transparent);
}

.status-multi-option.selected {
  color: var(--brand-primary);
}

.status-multi-option input[type='checkbox'] {
  width: 16px;
  height: 16px;
  margin: 0;
  accent-color: var(--brand-primary);
  cursor: pointer;
}

@media (width <= 760px) {
  .status-multi-filter {
    flex: 1 1 auto;
    min-width: 180px;
  }
}
</style>

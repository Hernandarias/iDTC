<script setup lang="ts">
type BadgeVariant = 'neutral' | 'primary' | 'surface'

withDefaults(
  defineProps<{
    variant?: BadgeVariant
  }>(),
  {
    variant: 'neutral',
  },
)
</script>

<template>
  <span
    class="app-badge"
    :class="`app-badge--${variant}`"
  >
    <slot />
  </span>
</template>

<style scoped>
.app-badge {
  display: inline-flex;
  min-height: 30px;
  align-items: center;
  gap: 6px;
  padding: 4px 10px;
  border: 1px solid var(--line);
  border-radius: 999px;
  background: var(--bg-secondary);
  color: var(--muted);
  font-size: 0.8rem;
  font-weight: 900;
  white-space: nowrap;
}

.app-badge--primary {
  background: color-mix(in srgb, var(--brand-primary) 10%, transparent);
  color: var(--brand-primary);
}

.app-badge--surface {
  border-color: var(--on-brand);
  background: var(--on-brand);
  color: var(--badge-text);
}

.app-badge.active {
  background: color-mix(in srgb, var(--success) 11%, transparent);
  color: var(--success);
}

.app-badge.inactive,
.app-badge.archived {
  background: color-mix(in srgb, var(--muted) 12%, transparent);
  color: var(--muted);
}

:deep(.status-dot) {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: currentcolor;
}
</style>

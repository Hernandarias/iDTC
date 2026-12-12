<script setup lang="ts">
import type { PlanningRevision } from '~/types/planning'

const props = withDefaults(
  defineProps<{
    open: boolean
    planningName: string
    revisions: PlanningRevision[]
    modelValue: string | null
    loading?: boolean
    pending?: boolean
  }>(),
  {
    loading: false,
    pending: false,
  },
)

const emit = defineEmits<{
  'update:modelValue': [value: string | null]
  close: []
  confirm: []
}>()

const PAGE_SIZE = 3
const { locale, t } = useI18n()
const page = ref(0)
const orderedRevisions = computed(() =>
  [...props.revisions].sort(
    (left, right) => new Date(right.createdAt).getTime() - new Date(left.createdAt).getTime(),
  ),
)
const totalPages = computed(() => Math.max(1, Math.ceil(orderedRevisions.value.length / PAGE_SIZE)))
const visibleRevisions = computed(() => {
  const start = page.value * PAGE_SIZE
  return orderedRevisions.value.slice(start, start + PAGE_SIZE)
})

function updateSelection(value: string | null): void {
  emit('update:modelValue', value)
}

function revisionDescription(revision: PlanningRevision): string {
  if (revision.rationale?.trim()) {
    return revision.rationale
  }
  if (revision.originDevelopmentName?.trim()) {
    return t('deliveries.planning.origin', { name: revision.originDevelopmentName })
  }
  return t('deliveries.planning.revisionWithoutComment')
}

function formatDate(value: string): string {
  return new Intl.DateTimeFormat(locale.value, { dateStyle: 'medium' }).format(new Date(value))
}

watch(
  () => props.open,
  (open) => {
    if (open) {
      page.value = 0
    }
  },
)
</script>

<template>
  <AppDialog
    :open="open"
    variant="confirmation"
    size="medium"
    icon="play_circle"
    :title="$t('deliveries.planning.createDevelopment')"
    :description="$t('deliveries.planning.selectDevelopmentRevision', { planning: planningName })"
    :close-disabled="pending"
    @close="emit('close')"
  >
    <div
      v-if="loading"
      class="courses-loading revision-picker-loading"
    >
      <span class="spinner brand" />
      {{ $t('common.loading') }}
    </div>
    <fieldset
      v-else
      class="revision-choice-list"
    >
      <legend>{{ $t('deliveries.planning.revisionField') }}</legend>
      <label class="revision-choice">
        <input
          type="radio"
          :checked="modelValue === null"
          @change="updateSelection(null)"
        />
        <span>
          <strong>{{ $t('deliveries.planning.original') }}</strong>
          <small>{{ $t('deliveries.planning.originalHelp') }}</small>
        </span>
      </label>
      <label
        v-for="revision in visibleRevisions"
        :key="revision.id"
        class="revision-choice"
      >
        <input
          type="radio"
          :checked="modelValue === revision.id"
          @change="updateSelection(revision.id)"
        />
        <span>
          <strong>{{ $t('deliveries.planning.revision', { number: revision.number }) }}</strong>
          <small>{{ revisionDescription(revision) }} · {{ formatDate(revision.createdAt) }}</small>
        </span>
      </label>
    </fieldset>

    <nav
      v-if="totalPages > 1"
      class="revision-dialog-pagination"
      :aria-label="$t('deliveries.planning.revisionField')"
    >
      <button
        class="secondary-btn compact"
        type="button"
        :disabled="page === 0"
        @click="page--"
      >
        {{ $t('deliveries.list.previous') }}
      </button>
      <span>{{ page + 1 }} / {{ totalPages }}</span>
      <button
        class="secondary-btn compact"
        type="button"
        :disabled="page + 1 >= totalPages"
        @click="page++"
      >
        {{ $t('deliveries.list.next') }}
      </button>
    </nav>

    <template #footer>
      <button
        class="secondary-btn"
        type="button"
        :disabled="pending"
        @click="emit('close')"
      >
        {{ $t('common.cancel') }}
      </button>
      <button
        class="primary-btn"
        type="button"
        :disabled="pending || loading"
        @click="emit('confirm')"
      >
        <span
          v-if="pending"
          class="spinner"
        />
        {{ $t('deliveries.planning.createDevelopmentConfirm') }}
      </button>
    </template>
  </AppDialog>
</template>

<style scoped>
.revision-picker-loading {
  min-height: 120px;
}

.revision-choice-list {
  display: grid;
  width: 100%;
  max-height: 320px;
  gap: 9px;
  overflow: auto;
  padding: 0;
  border: 0;
  text-align: left;
}

.revision-choice-list legend {
  margin-bottom: 8px;
  font-size: 0.84rem;
  font-weight: 850;
}

.revision-choice {
  display: grid;
  align-items: center;
  gap: 11px;
  padding: 12px;
  border: 1px solid var(--line-soft);
  border-radius: 13px;
  background: var(--bg-secondary);
  grid-template-columns: auto minmax(0, 1fr);
  cursor: pointer;
}

.revision-choice:has(input:checked) {
  border-color: var(--brand-primary);
  box-shadow: 0 0 0 2px color-mix(in srgb, var(--brand-primary) 8%, transparent);
}

.revision-choice span {
  display: grid;
  gap: 3px;
}

.revision-choice small {
  color: var(--muted);
  line-height: 1.35;
}

.revision-dialog-pagination {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 12px;
}
</style>

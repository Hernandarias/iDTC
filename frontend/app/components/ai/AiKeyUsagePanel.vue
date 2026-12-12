<script setup lang="ts">
import type { AiKeyUsageHistory } from '~/types/ai'
import { apiErrorCode } from '~/utils/api-error'

const props = defineProps<{ revision: number }>()
const api = useApi()
const { locale, t, te } = useI18n()
const history = ref<AiKeyUsageHistory>()
const from = ref('')
const to = ref('')
const loading = ref(true)
const errorMessage = ref('')
const colors = ['primary', 'accent', 'warning', 'contrast', 'success', 'neutral'] as const
const dayMs = 86_400_000
const maxRangeDays = 30
const rangeTooLong = computed(() => (Date.parse(to.value) - Date.parse(from.value)) / dayMs >= maxRangeDays)
const days = computed(() => {
  if (!history.value) {
    return []
  }
  const first = Date.parse(history.value.from)
  const last = Date.parse(history.value.to)
  const dates: Date[] = []
  for (let day = first; day <= last; day += dayMs) {
    dates.push(new Date(day))
  }
  return dates
})
const labels = computed(() => {
  const format = new Intl.DateTimeFormat(locale.value, { day: 'numeric', month: 'short', timeZone: 'UTC' })
  return days.value.map((day) => format.format(day))
})
const axisLabels = computed(() => {
  if (days.value.length <= 4) {
    return labels.value
  }
  const format = new Intl.DateTimeFormat(locale.value, { day: 'numeric', month: 'numeric', timeZone: 'UTC' })
  return days.value.map((day) => format.format(day))
})
const charts = computed(() => {
  const indexes = new Map(days.value.map((day, index) => [day.toISOString().slice(0, 10), index]))
  return (['models', 'keys'] as const).map((dimension) => ({
    dimension,
    series: groupUsage(history.value?.rows ?? [], indexes, dimension),
  }))
})

function groupUsage(
  rows: AiKeyUsageHistory['rows'],
  indexes: Map<string, number>,
  dimension: 'models' | 'keys',
) {
  const series = new Map<
    string,
    {
      id: string
      label: string
      color: (typeof colors)[number]
      values: number[]
      details: { id: string; label: string; value: number }[][]
    }
  >()
  for (const row of rows) {
    const index = indexes.get(row.date)
    if (index === undefined) {
      continue
    }
    const modelLabel = `${row.providerModel} · ${row.providerName}`
    const keyLabel = `${row.keyLabel} · ${row.maskedKey}`
    const modelId = `${row.providerId}/${row.providerModel}`
    let id = row.keyId
    let label = keyLabel
    let detailId = modelId
    let detailLabel = modelLabel
    if (dimension === 'models') {
      id = modelId
      label = modelLabel
      detailId = row.keyId
      detailLabel = keyLabel
    }
    let item = series.get(id)
    if (!item) {
      item = {
        id,
        label,
        color: colors[series.size % colors.length] ?? colors[0],
        values: Array<number>(indexes.size).fill(0),
        details: Array.from({ length: indexes.size }, () => []),
      }
      series.set(id, item)
    }
    item.values[index] = (item.values[index] ?? 0) + row.count
    item.details[index]?.push({ id: detailId, label: detailLabel, value: row.count })
  }
  return Array.from(series.values())
}

let requestId = 0
async function load(start?: string, end?: string): Promise<void> {
  const id = ++requestId
  loading.value = true
  errorMessage.value = ''
  try {
    const response = await api.request<AiKeyUsageHistory>('/admin/ai/keys/usage', {
      query: { from: start, to: end },
    })
    if (id !== requestId) {
      return
    }
    history.value = response
    from.value = response.from
    to.value = response.to
  } catch (error) {
    if (id !== requestId) {
      return
    }
    const key = `errors.${apiErrorCode(error)}`
    errorMessage.value = t('ai.settings.usage.error')
    if (te(key)) {
      errorMessage.value = t(key)
    }
  } finally {
    if (id === requestId) {
      loading.value = false
    }
  }
}

function applyRange(): void {
  if (loading.value || rangeTooLong.value) {
    return
  }
  void load(from.value, to.value)
}

watch(
  () => props.revision,
  () => load(history.value?.from, history.value?.to),
)
onMounted(() => load())
</script>

<template>
  <section
    class="usage-panel"
    aria-labelledby="ai-usage-title"
    :aria-busy="loading"
  >
    <header>
      <h2 id="ai-usage-title">{{ $t('ai.settings.usage.title') }}</h2>
      <p>{{ $t('ai.settings.usage.help') }}</p>
    </header>
    <form
      class="usage-dates"
      @submit.prevent="applyRange"
    >
      <label class="field">
        <span>{{ $t('ai.settings.usage.from') }}</span>
        <input
          v-model="from"
          class="input"
          type="date"
          required
          :max="to || undefined"
          :disabled="loading"
        />
      </label>
      <label class="field">
        <span>{{ $t('ai.settings.usage.to') }}</span>
        <input
          v-model="to"
          class="input"
          type="date"
          required
          :min="from || undefined"
          :disabled="loading"
        />
      </label>
      <button
        class="secondary-btn"
        type="submit"
        :disabled="loading || rangeTooLong"
      >
        {{ $t('ai.settings.usage.apply') }}
      </button>
    </form>
    <p
      v-if="rangeTooLong"
      class="usage-error"
      role="alert"
    >
      {{ $t('errors.AI_USAGE_DATE_RANGE_INVALID') }}
    </p>
    <p
      v-if="loading"
      role="status"
    >
      {{ $t('common.loading') }}
    </p>
    <p
      v-else-if="errorMessage"
      class="usage-error"
      role="alert"
    >
      {{ errorMessage }}
    </p>
    <p
      v-else-if="!history?.rows.length"
      class="usage-empty"
    >
      {{ $t('ai.settings.usage.empty') }}
    </p>
    <template v-else>
      <div class="usage-charts-grid">
        <section
          v-for="chart in charts"
          :key="chart.dimension"
          class="usage-chart"
        >
          <h3>{{ $t(`ai.settings.usage.${chart.dimension}`) }}</h3>
          <DashboardLineChart
            :labels="labels"
            :axis-labels="axisLabels"
            :series="chart.series"
            :accessible-label="$t(`ai.settings.usage.${chart.dimension}`)"
            :x-axis-label="$t('ai.settings.usage.day')"
            :y-axis-label="$t('ai.settings.usage.calls')"
            compact
            integer-values
          />
        </section>
      </div>
    </template>
  </section>
</template>

<style scoped>
.usage-panel,
.usage-panel header,
.usage-chart {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 12px;
  min-width: 0;
}

.usage-charts-grid {
  display: grid;
  gap: 16px;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  align-items: start;
}

.usage-panel h2,
.usage-panel h3,
.usage-panel p {
  margin: 0;
}

.usage-panel h2 {
  font-size: 1.12rem;
}

.usage-panel h3 {
  font-size: 0.94rem;
}

.usage-panel p {
  color: var(--muted);
  font-size: 0.84rem;
  line-height: 1.5;
}

.usage-dates {
  display: flex;
  flex-wrap: wrap;
  align-items: end;
  gap: 8px;
}

.usage-dates .field {
  flex: 1 1 130px;
  max-width: 220px;
  min-width: 0;
}

.usage-dates .input {
  min-width: 0;
}

.usage-empty,
.usage-error {
  padding: 14px;
  border: 1px dashed var(--line);
  border-radius: 14px;
  background: var(--bg-secondary);
  text-align: center;
}

.usage-panel .usage-error {
  color: var(--danger);
}

@media (width <= 960px) {
  .usage-charts-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}

@media (width <= 560px) {
  .usage-dates .field {
    max-width: none;
  }
}
</style>

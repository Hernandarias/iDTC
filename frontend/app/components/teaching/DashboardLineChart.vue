<script setup lang="ts">
type ChartColor = 'primary' | 'accent' | 'warning' | 'contrast' | 'success' | 'neutral'

interface ChartSeries {
  id: string
  label: string
  color: ChartColor
  values: Array<number | null>
  details?: Array<Array<{ id?: string; label: string; value: number }>>
}

interface HoveredPoint {
  seriesIndex: number
  pointIndex: number
}

const props = withDefaults(
  defineProps<{
    labels: string[]
    axisLabels?: string[]
    series: ChartSeries[]
    accessibleLabel: string
    xAxisLabel: string
    yAxisLabel: string
    percentage?: boolean
    compact?: boolean
    integerValues?: boolean
  }>(),
  {
    axisLabels: undefined,
    percentage: false,
  },
)

const { locale } = useI18n()
const hoveredPoint = ref<HoveredPoint | null>(null)
const pinnedPoint = ref<HoveredPoint | null>(null)
const activePoint = computed(() => pinnedPoint.value || hoveredPoint.value)

const chartWidth = 660
const viewport = ref<HTMLElement | null>(null)
const viewportWidth = ref(chartWidth)
watchEffect((onCleanup) => {
  const element = viewport.value
  if (!props.compact || !element) {
    return
  }
  if (element.clientWidth > 0) {
    viewportWidth.value = element.clientWidth
  }
  if (typeof ResizeObserver === 'undefined') {
    return
  }
  const observer = new ResizeObserver(([entry]) => {
    if (entry && entry.contentRect.width > 0) {
      viewportWidth.value = entry.contentRect.width
    }
  })
  observer.observe(element)
  onCleanup(() => observer.disconnect())
})

const compactDateStyle = computed(() => {
  if (!props.compact) {
    return undefined
  }
  const size = Math.max(14, (10 * chartWidth) / viewportWidth.value)
  return { '--chart-date-size': `${size}px` }
})
const layout = computed(() => {
  if (props.compact) {
    return { height: 178, top: 14, bottom: 127, right: 56, dateOffset: 22 }
  }
  return { height: 320, top: 48, bottom: 250, right: 30, dateOffset: 18 }
})
const plotLeft = 58
const plotWidth = computed(() => chartWidth - plotLeft - layout.value.right)
const plotHeight = computed(() => layout.value.bottom - layout.value.top)
const tooltipWidth = 190
const xTickIndexes = computed(() => {
  const count = props.labels.length
  if (!props.compact || count <= 4) {
    return props.labels.map((_, index) => index)
  }
  const plotScreenWidth = (plotWidth.value * viewportWidth.value) / chartWidth
  const dayStep = Math.max(1, Math.ceil((36 * (count - 1)) / plotScreenWidth))
  const intervals = Math.max(1, Math.floor((count - 1) / dayStep))
  return Array.from({ length: intervals + 1 }, (_, index) => Math.round((index * (count - 1)) / intervals))
})

const maximum = computed(() => {
  if (props.percentage) {
    return 100
  }
  let highest = 0
  for (const series of props.series) {
    for (const value of series.values) {
      if (value !== null && Number.isFinite(value)) {
        highest = Math.max(highest, value)
      }
    }
  }
  if (props.integerValues) {
    highest = Math.max(4, highest)
  }
  return niceMaximum(highest)
})

const yTicks = computed(() => {
  const ticks: number[] = []
  for (let index = 0; index <= 4; index++) {
    ticks.push((maximum.value / 4) * index)
  }
  return ticks.reverse()
})

const hoveredDetail = computed(() => {
  const hovered = activePoint.value
  if (!hovered) {
    return null
  }
  const series = props.series[hovered.seriesIndex]
  if (!series) {
    return null
  }
  const value = series.values[hovered.pointIndex]
  if (value === null || value === undefined) {
    return null
  }
  return {
    label: series.label,
    color: series.color,
    value,
    period: props.labels[hovered.pointIndex] || '',
    details: series.details?.[hovered.pointIndex] || [],
    x: xPosition(hovered.pointIndex),
    y: yPosition(value),
  }
})

const coincidentDetails = computed(() => {
  const point = activePoint.value
  const detail = hoveredDetail.value
  if (!point || !detail) {
    return []
  }
  return props.series
    .filter((series) => series.values[point.pointIndex] === detail.value)
    .map((series) => ({
      id: series.id,
      label: series.label,
      color: series.color,
      value: detail.value,
      details: series.details?.[point.pointIndex] || [],
    }))
})
const breakdownDetails = computed(() => {
  if (props.compact) {
    return coincidentDetails.value
  }
  return coincidentDetails.value.filter((series) => series.details.length)
})
const hasBreakdownSlot = computed(() => {
  if (props.compact) {
    return true
  }
  return props.series.some((series) => Boolean(series.details?.some((items) => items.length > 0)))
})
const tooltipHeight = computed(() => 28 + coincidentDetails.value.length * 20)

const tooltipTransform = computed(() => {
  const detail = hoveredDetail.value
  if (!detail) {
    return ''
  }
  let x = detail.x - tooltipWidth / 2
  x = Math.max(plotLeft, Math.min(chartWidth - layout.value.right - tooltipWidth, x))
  let y = detail.y - tooltipHeight.value - 14
  if (y < layout.value.top) {
    y = detail.y + 14
  }
  y = Math.min(layout.value.height - tooltipHeight.value - 6, y)
  return `translate(${x} ${y})`
})

function niceMaximum(value: number): number {
  if (value <= 0) {
    return 1
  }
  const roughStep = value / 4
  const magnitude = 10 ** Math.floor(Math.log10(roughStep))
  const fraction = roughStep / magnitude
  let niceFraction = 10
  if (fraction <= 1) {
    niceFraction = 1
  } else if (fraction <= 2) {
    niceFraction = 2
  } else if (fraction <= 5) {
    niceFraction = 5
  }
  return niceFraction * magnitude * 4
}

function xPosition(index: number): number {
  if (props.labels.length <= 1) {
    return plotLeft + plotWidth.value / 2
  }
  return plotLeft + (plotWidth.value * index) / (props.labels.length - 1)
}

function yPosition(value: number): number {
  return layout.value.bottom - (value / maximum.value) * plotHeight.value
}

function dateLabelTransform(index: number): string | undefined {
  if (props.compact) {
    return
  }
  return `rotate(-32 ${xPosition(index)} ${layout.value.bottom + layout.value.dateOffset})`
}

function linePath(series: ChartSeries): string {
  let path = ''
  let segmentStarted = false
  for (let index = 0; index < props.labels.length; index++) {
    const value = series.values[index]
    if (value === null || value === undefined || !Number.isFinite(value)) {
      segmentStarted = false
      continue
    }
    const point = `${xPosition(index)} ${yPosition(value)}`
    if (segmentStarted) {
      path += ` L ${point}`
    } else {
      path += ` M ${point}`
      segmentStarted = true
    }
  }
  return path.trim()
}

function formatValue(value: number): string {
  if (props.percentage) {
    return new Intl.NumberFormat(locale.value, {
      style: 'percent',
      maximumFractionDigits: 1,
    }).format(value / 100)
  }
  return new Intl.NumberFormat(locale.value, { maximumFractionDigits: 1 }).format(value)
}

function axisLabel(value: number): string {
  if (props.percentage) {
    return `${Math.round(value)}%`
  }
  return new Intl.NumberFormat(locale.value, { maximumFractionDigits: 1 }).format(value)
}

function shortLabel(value: string, maximumLength = 13): string {
  if (value.length <= maximumLength) {
    return value
  }
  return `${value.slice(0, maximumLength - 1)}…`
}

function showPoint(seriesIndex: number, pointIndex: number): void {
  hoveredPoint.value = { seriesIndex, pointIndex }
}

function hidePoint(): void {
  hoveredPoint.value = null
}

function togglePoint(seriesIndex: number, pointIndex: number): void {
  if (pinnedPoint.value?.seriesIndex === seriesIndex && pinnedPoint.value.pointIndex === pointIndex) {
    clearPoint()
    return
  }
  pinnedPoint.value = { seriesIndex, pointIndex }
}

function clearPoint(): void {
  pinnedPoint.value = null
  hoveredPoint.value = null
}

function isPinned(seriesIndex: number, pointIndex: number): boolean {
  return pinnedPoint.value?.seriesIndex === seriesIndex && pinnedPoint.value.pointIndex === pointIndex
}

watch(() => [props.labels, props.series], clearPoint)

function pointLabel(series: ChartSeries, pointIndex: number, value: number): string {
  const period = props.labels[pointIndex] || ''
  return `${series.label}, ${period}: ${formatValue(value)}`
}
</script>

<template>
  <div
    class="line-chart"
    :class="{ 'line-chart-compact': compact }"
  >
    <div
      class="chart-legend"
      aria-hidden="true"
    >
      <span
        v-for="item in series"
        :key="item.id"
      >
        <i :class="`is-${item.color}`" />
        {{ item.label }}
      </span>
    </div>
    <div
      ref="viewport"
      class="chart-viewport"
    >
      <svg
        class="chart-svg"
        :viewBox="`0 0 ${chartWidth} ${layout.height}`"
        :style="compactDateStyle"
        role="group"
        :aria-label="accessibleLabel"
        @keydown.esc="clearPoint"
      >
        <title>{{ accessibleLabel }}</title>
        <rect
          class="chart-frame"
          :x="plotLeft"
          :y="layout.top"
          :width="plotWidth"
          :height="plotHeight"
        />

        <g
          v-for="tick in yTicks"
          :key="`y-${tick}`"
        >
          <line
            class="grid-line"
            :x1="plotLeft"
            :x2="plotLeft + plotWidth"
            :y1="yPosition(tick)"
            :y2="yPosition(tick)"
          />
          <text
            class="axis-text y-tick"
            :x="plotLeft - 9"
            :y="yPosition(tick) + 4"
          >
            {{ axisLabel(tick) }}
          </text>
        </g>

        <g
          v-for="index in xTickIndexes"
          :key="index"
        >
          <line
            class="vertical-grid"
            :x1="xPosition(index)"
            :x2="xPosition(index)"
            :y1="layout.top"
            :y2="layout.bottom"
          />
          <text
            class="axis-text x-tick"
            :x="xPosition(index)"
            :y="layout.bottom + layout.dateOffset"
            :transform="dateLabelTransform(index)"
          >
            {{ shortLabel(axisLabels?.[index] ?? labels[index] ?? '') }}
          </text>
        </g>

        <g
          v-for="(item, seriesIndex) in series"
          :key="item.id"
          :class="`series is-${item.color}`"
        >
          <path
            class="series-line"
            :d="linePath(item)"
          />
          <template
            v-for="(value, pointIndex) in item.values"
            :key="`${item.id}-${pointIndex}`"
          >
            <g
              v-if="value !== null"
              class="chart-point"
              :class="{ 'is-selected': isPinned(seriesIndex, pointIndex) }"
              tabindex="0"
              role="button"
              :aria-label="pointLabel(item, pointIndex, value)"
              :aria-pressed="isPinned(seriesIndex, pointIndex)"
              @mouseenter="showPoint(seriesIndex, pointIndex)"
              @mouseleave="hidePoint"
              @focus="showPoint(seriesIndex, pointIndex)"
              @click="togglePoint(seriesIndex, pointIndex)"
              @keydown.enter.prevent="togglePoint(seriesIndex, pointIndex)"
              @keydown.space.prevent="togglePoint(seriesIndex, pointIndex)"
              @blur="hidePoint"
            >
              <circle
                class="point-hit"
                :cx="xPosition(pointIndex)"
                :cy="yPosition(value)"
                r="12"
              />
              <circle
                class="point-mark"
                :cx="xPosition(pointIndex)"
                :cy="yPosition(value)"
                r="4.5"
              />
            </g>
          </template>
        </g>

        <g
          v-if="hoveredDetail && !compact"
          class="chart-tooltip"
          :transform="tooltipTransform"
          aria-hidden="true"
        >
          <rect
            :width="tooltipWidth"
            :height="tooltipHeight"
            rx="9"
          />
          <text
            class="tooltip-label"
            x="13"
            y="18"
          >
            {{ hoveredDetail.period }}
          </text>
          <g
            v-for="(detail, index) in coincidentDetails"
            :key="detail.id"
          >
            <circle
              :class="`tooltip-swatch is-${detail.color}`"
              cx="13"
              :cy="36 + index * 20"
              r="4"
            />
            <text
              class="tooltip-value"
              x="23"
              :y="39 + index * 20"
            >
              {{ shortLabel(detail.label, 18) }}: {{ formatValue(detail.value) }}
            </text>
          </g>
        </g>

        <text
          class="axis-title x-title"
          :x="plotLeft + plotWidth / 2"
          :y="layout.height - 5"
        >
          {{ xAxisLabel }}
        </text>
        <text
          class="axis-title y-title"
          :transform="`translate(14 ${layout.top + plotHeight / 2}) rotate(-90)`"
        >
          {{ yAxisLabel }}
        </text>
      </svg>
    </div>
    <div
      v-if="hasBreakdownSlot"
      class="chart-breakdown"
      :class="{ 'is-empty': !(hoveredDetail && breakdownDetails.length) }"
      role="status"
    >
      <div
        v-if="pinnedPoint"
        class="chart-selection"
      >
        <button
          class="secondary-btn compact"
          type="button"
          @click="clearPoint"
        >
          {{ $t('common.close') }}
        </button>
      </div>
      <template v-if="hoveredDetail && breakdownDetails.length">
        <section
          v-for="item in breakdownDetails"
          :key="item.id"
        >
          <strong>{{ hoveredDetail.period }} · {{ item.label }}: {{ formatValue(item.value) }}</strong>
          <ul v-if="item.details.length">
            <li
              v-for="detail in item.details"
              :key="detail.id || detail.label"
            >
              <span>{{ detail.label }}</span>
              <strong>{{ formatValue(detail.value) }}</strong>
            </li>
          </ul>
        </section>
      </template>
      <p
        v-else
        class="chart-breakdown-placeholder"
      >
        {{ $t('ai.settings.usage.hoverHint') }}
      </p>
    </div>
  </div>
</template>

<style scoped>
.line-chart {
  position: relative;
  width: 100%;
  max-width: min(660px, 100%);
  min-width: 0;
  margin-inline: auto;
  overflow: hidden;
  border: 1px solid var(--line-soft);
  border-radius: 18px;
  background: var(--panel);
}

.chart-viewport {
  width: 100%;
  max-width: 100%;
  min-width: 0;
  overflow: hidden;
}

.chart-svg {
  display: block;
  width: 100%;
  height: auto;
  min-height: 290px;
  font-family: var(--font-sans);
}

.chart-frame {
  fill: transparent;
  stroke: none;
}

.grid-line {
  stroke: var(--line);
  stroke-width: 1;
}

.vertical-grid {
  stroke: var(--line);
  stroke-width: 1;
  opacity: 0.72;
}

.axis-text {
  fill: var(--muted);
  font-size: 12px;
  font-weight: 700;
}

.y-tick {
  text-anchor: end;
}

.x-tick {
  text-anchor: end;
}

.axis-title {
  fill: var(--muted);
  font-size: 11px;
  font-weight: 850;
  text-anchor: middle;
}

.series-line {
  fill: none;
  stroke: var(--series-color);
  stroke-linecap: round;
  stroke-linejoin: round;
  stroke-width: 3;
  filter: drop-shadow(0 4px 5px color-mix(in srgb, var(--brand-primary-strong) 10%, transparent));
}

.point-hit {
  fill: transparent;
  cursor: pointer;
}

.point-mark {
  fill: var(--panel);
  stroke: var(--series-color);
  stroke-width: 3;
  pointer-events: none;
}

.chart-point:focus {
  outline: none;
}

.chart-point:focus .point-mark,
.chart-point.is-selected .point-mark {
  stroke-width: 5;
}

.chart-legend {
  position: relative;
  padding: 12px 16px 0;
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 7px 14px;
}

.chart-legend span {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--muted);
  font-size: 0.7rem;
  font-weight: 800;
}

.chart-legend i {
  width: 20px;
  height: 3px;
  border-radius: 999px;
  background: var(--series-color);
}

.chart-tooltip {
  pointer-events: none;
}

.chart-tooltip rect {
  fill: color-mix(in srgb, var(--tooltip-surface) 92%, transparent);
  filter: drop-shadow(0 8px 12px color-mix(in srgb, var(--shadow-color) 22%, transparent));
}

.tooltip-label,
.tooltip-value {
  fill: var(--on-brand);
  font-size: 11px;
  font-weight: 800;
}

.tooltip-value {
  font-weight: 700;
}

.tooltip-swatch {
  fill: var(--series-color);
}

.is-primary {
  --series-color: var(--chart-primary);
}

.is-accent {
  --series-color: var(--chart-accent);
}

.is-warning {
  --series-color: var(--chart-warning);
}

.is-contrast {
  --series-color: var(--chart-contrast);
}

.is-success {
  --series-color: var(--chart-success);
}

.is-neutral {
  --series-color: var(--chart-neutral);
}

.chart-selection {
  display: flex;
  justify-content: flex-end;
}

.chart-breakdown {
  display: grid;
  align-content: start;
  gap: 10px;
  height: 116px;
  overflow-y: auto;
  overflow-anchor: none;
  padding: 12px;
  border-top: 1px solid var(--line-soft);
  font-size: 0.75rem;
  background: var(--bg-secondary);
}

.chart-breakdown.is-empty {
  align-content: center;
  justify-items: center;
}

.chart-breakdown-placeholder {
  margin: 0;
  color: var(--muted);
  font-size: 0.74rem;
  text-align: center;
}

.chart-breakdown ul {
  display: grid;
  gap: 5px;
  margin: 8px 0 0;
  padding: 0;
  list-style: none;
}

.chart-breakdown li {
  display: flex;
  align-items: start;
  justify-content: space-between;
  gap: 12px;
}

.chart-breakdown li span {
  overflow-wrap: anywhere;
}

.line-chart-compact .chart-svg {
  min-height: 0;
}

.line-chart-compact .chart-legend span {
  overflow-wrap: anywhere;
  min-width: 0;
}

.line-chart-compact .chart-legend i {
  flex: 0 0 20px;
}

.line-chart-compact .axis-text {
  font-size: 20px;
}

.line-chart-compact .axis-title {
  font-size: 18px;
}

.line-chart-compact .x-tick {
  text-anchor: middle;
  font-size: var(--chart-date-size, 14px);
}

.line-chart-compact .x-title {
  font-size: var(--chart-date-size, 14px);
}

@media (width <= 640px) {
  .line-chart-compact .chart-svg {
    min-width: 0;
  }

  .chart-viewport {
    overflow-x: auto;
  }

  .chart-svg {
    min-width: 480px;
    min-height: 0;
  }

  .axis-text {
    font-size: 16px;
  }

  .axis-title {
    font-size: 14px;
  }
}
</style>

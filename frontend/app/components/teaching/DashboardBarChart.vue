<script setup lang="ts">
type ValueFormat = 'integer' | 'decimal' | 'percentage'

interface HoveredBar {
  index: number
}

const props = withDefaults(
  defineProps<{
    labels: string[]
    values: number[]
    details?: string[]
    accessibleLabel: string
    xAxisLabel: string
    yAxisLabel: string
    valueFormat?: ValueFormat
  }>(),
  {
    details: () => [],
    valueFormat: 'integer',
  },
)

const { locale } = useI18n()
const hoveredBar = ref<HoveredBar | null>(null)

const chartWidth = 660
const chartHeight = 320
const plotLeft = 58
const plotRight = 30
const plotTop = 32
const plotBottom = 270
const plotWidth = chartWidth - plotLeft - plotRight
const plotHeight = plotBottom - plotTop
const tooltipWidth = 156
const chartColors = [
  'var(--chart-primary)',
  'var(--chart-warning)',
  'var(--chart-accent)',
  'var(--chart-success)',
  'var(--chart-contrast)',
]

const maximum = computed(() => {
  let highest = 0
  for (const value of props.values) {
    if (Number.isFinite(value)) {
      highest = Math.max(highest, value)
    }
  }
  if (props.valueFormat === 'percentage') {
    return 100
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
  const hovered = hoveredBar.value
  if (!hovered) {
    return null
  }
  const value = props.values[hovered.index]
  if (value === undefined) {
    return null
  }
  return {
    index: hovered.index,
    label: props.labels[hovered.index] || '',
    text: props.details?.[hovered.index] || '',
    value,
    color: barColor(hovered.index),
    x: barCenter(hovered.index),
    y: yPosition(value),
  }
})

const tooltipTransform = computed(() => {
  const detail = hoveredDetail.value
  if (!detail) {
    return ''
  }
  let x = detail.x - tooltipWidth / 2
  x = Math.max(plotLeft, Math.min(chartWidth - plotRight - tooltipWidth, x))
  let y = detail.y - 70
  if (y < 8) {
    y = 8
  }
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

function bandWidth(): number {
  if (!props.labels.length) {
    return plotWidth
  }
  return plotWidth / props.labels.length
}

function barWidth(): number {
  return Math.max(12, Math.min(72, bandWidth() * 0.63))
}

function barCenter(index: number): number {
  return plotLeft + bandWidth() * index + bandWidth() / 2
}

function barX(index: number): number {
  return barCenter(index) - barWidth() / 2
}

function yPosition(value: number): number {
  return plotBottom - (value / maximum.value) * plotHeight
}

function barHeight(value: number): number {
  return Math.max(0, plotBottom - yPosition(value))
}

function barColor(index: number): string {
  return chartColors[index % chartColors.length] || chartColors[0]!
}

function formatValue(value: number): string {
  if (props.valueFormat === 'percentage') {
    return new Intl.NumberFormat(locale.value, {
      style: 'percent',
      maximumFractionDigits: 1,
    }).format(value / 100)
  }
  let digits = 0
  if (props.valueFormat === 'decimal') {
    digits = 1
  }
  return new Intl.NumberFormat(locale.value, { maximumFractionDigits: digits }).format(value)
}

function shortLabel(value: string, maximumLength = 10): string {
  if (value.length <= maximumLength) {
    return value
  }
  return `${value.slice(0, maximumLength - 1)}…`
}

function showBar(index: number): void {
  hoveredBar.value = { index }
}

function hideBar(): void {
  hoveredBar.value = null
}

function barLabel(index: number, value: number): string {
  return `${props.labels[index] || ''}: ${formatValue(value)}`
}
</script>

<template>
  <div class="bar-chart">
    <div class="chart-viewport">
      <svg
        class="chart-svg"
        :viewBox="`0 0 ${chartWidth} ${chartHeight}`"
        role="img"
        :aria-label="accessibleLabel"
      >
        <title>{{ accessibleLabel }}</title>
        <rect
          class="chart-frame"
          :x="plotLeft"
          :y="plotTop"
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
            {{ formatValue(tick) }}
          </text>
        </g>

        <line
          v-for="boundary in labels.length + 1"
          :key="`vertical-${boundary}`"
          class="vertical-grid"
          :x1="plotLeft + (boundary - 1) * bandWidth()"
          :x2="plotLeft + (boundary - 1) * bandWidth()"
          :y1="plotTop"
          :y2="plotBottom"
        />

        <g
          v-for="(label, index) in labels"
          :key="`${label}-${index}`"
        >
          <g
            class="bar-group"
            tabindex="0"
            role="img"
            :aria-label="barLabel(index, values[index] || 0)"
            @mouseenter="showBar(index)"
            @mouseleave="hideBar"
            @focus="showBar(index)"
            @blur="hideBar"
          >
            <rect
              class="bar-hit"
              :x="plotLeft + bandWidth() * index"
              :y="plotTop"
              :width="bandWidth()"
              :height="plotHeight"
            />
            <rect
              class="bar-mark"
              :x="barX(index)"
              :y="yPosition(values[index] || 0)"
              :width="barWidth()"
              :height="barHeight(values[index] || 0)"
              :fill="barColor(index)"
              rx="13"
            />
          </g>
          <text
            class="axis-text x-tick"
            :x="barCenter(index)"
            y="299"
          >
            {{ shortLabel(label) }}
          </text>
        </g>

        <g
          v-if="hoveredDetail"
          class="chart-tooltip"
          :transform="tooltipTransform"
          aria-hidden="true"
        >
          <rect
            :width="tooltipWidth"
            height="58"
            rx="10"
          />
          <text
            class="tooltip-label"
            x="12"
            y="22"
          >
            {{ shortLabel(hoveredDetail.label, 20) }}
          </text>
          <circle
            cx="16"
            cy="42"
            r="5"
            :fill="hoveredDetail.color"
          />
          <text
            class="tooltip-value"
            x="27"
            y="46"
          >
            {{ formatValue(hoveredDetail.value) }}
          </text>
        </g>

        <text
          class="axis-title x-title"
          :x="plotLeft + plotWidth / 2"
          :y="chartHeight - 5"
        >
          {{ xAxisLabel }}
        </text>
        <text
          class="axis-title y-title"
          :transform="`translate(14 ${plotTop + plotHeight / 2}) rotate(-90)`"
        >
          {{ yAxisLabel }}
        </text>
      </svg>
    </div>
    <div
      v-if="hoveredDetail?.text"
      class="bar-detail"
      role="status"
    >
      <strong>{{ hoveredDetail.label }}</strong>
      <p>{{ hoveredDetail.text }}</p>
    </div>
  </div>
</template>

<style scoped>
.bar-chart {
  width: 100%;
  max-width: min(660px, 100%);
  min-width: 0;
  overflow: hidden;
  margin-inline: auto;
}

.chart-viewport {
  position: relative;
  width: 100%;
  max-width: 100%;
  min-width: 0;
  overflow: hidden;
  border: 1px solid var(--line-soft);
  border-radius: 18px;
  background: var(--panel);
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

.grid-line,
.vertical-grid {
  stroke: var(--line);
  stroke-width: 1;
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
  font-weight: 850;
  text-anchor: middle;
}

.axis-title {
  fill: var(--muted);
  font-size: 11px;
  font-weight: 850;
  text-anchor: middle;
}

.bar-hit {
  fill: transparent;
  cursor: pointer;
}

.bar-mark {
  filter: drop-shadow(0 7px 8px color-mix(in srgb, var(--brand-primary-strong) 10%, transparent));
  pointer-events: none;
  transition:
    filter 0.18s ease,
    opacity 0.18s ease;
}

.bar-group:focus {
  outline: none;
}

.bar-group:hover .bar-mark,
.bar-group:focus .bar-mark {
  filter: drop-shadow(0 9px 10px color-mix(in srgb, var(--brand-primary-strong) 18%, transparent));
  opacity: 0.9;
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
  font-weight: 750;
}

.tooltip-label {
  font-size: 14px;
  font-weight: 900;
}

.bar-detail {
  display: grid;
  gap: 6px;
  margin-top: 12px;
  padding: 12px;
  border: 1px solid var(--line-soft);
  border-radius: 14px;
  background: var(--panel);
  font-size: 0.75rem;
  line-height: 1.5;
  overflow-wrap: anywhere;
}

.bar-detail p {
  margin: 0;
  white-space: pre-line;
}

@media (width <= 640px) {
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

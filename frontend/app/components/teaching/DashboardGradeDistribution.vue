<script setup lang="ts">
import type { DashboardActivitySummary, DashboardStudent } from '~/types/development'
import { moodleActivityReference } from '~/utils/moodle-activity'

interface GradeChartBar {
  index: number
  label: string
  count: number
  color: string
  x: number
  y: number
  width: number
  height: number
}

const props = defineProps<{ students: DashboardStudent[]; activities: DashboardActivitySummary[] }>()
const { t } = useI18n()
const gradeDistributionActivityId = ref('')
const hoveredGradeBin = ref<number | null>(null)

const gradeDistributionActivities = computed(() =>
  props.activities.filter((activity) => activity.averageGrade !== null),
)
const gradeDistributionText = computed(() => {
  if (gradeDistributionActivityId.value) {
    return t('deliveries.detail.dashboard.analytics.distributionActivityText')
  }
  return t('deliveries.detail.dashboard.analytics.distributionText')
})
watch(gradeDistributionActivityId, () => {
  hoveredGradeBin.value = null
})
watch(
  () => props.activities,
  () => {
    if (
      !gradeDistributionActivities.value.some((activity) => activity.id === gradeDistributionActivityId.value)
    ) {
      gradeDistributionActivityId.value = ''
    }
  },
)
const gradeDistribution = computed(() => {
  const bins = [
    { minimum: 0, maximum: 19, count: 0 },
    { minimum: 20, maximum: 39, count: 0 },
    { minimum: 40, maximum: 59, count: 0 },
    { minimum: 60, maximum: 79, count: 0 },
    { minimum: 80, maximum: 100, count: 0 },
  ]
  for (const student of props.students) {
    let value = student.averageGrade
    if (gradeDistributionActivityId.value) {
      value =
        student.activities.find((activity) => activity.activityId === gradeDistributionActivityId.value)
          ?.gradePercentage ?? null
    }
    if (value === null || !Number.isFinite(value)) {
      continue
    }
    const grade = Math.max(0, Math.min(100, value))
    const binIndex = Math.min(bins.length - 1, Math.floor(grade / 20))
    bins[binIndex]!.count++
  }
  return bins
})

const gradeDistributionTotal = computed(() => {
  return gradeDistribution.value.reduce((total, bin) => total + bin.count, 0)
})
const gradeDistributionCountLabel = computed(() => {
  if (gradeDistributionActivityId.value) {
    return t('deliveries.detail.dashboard.analytics.studentGradeCount', {
      count: gradeDistributionTotal.value,
    })
  }
  return t('deliveries.detail.dashboard.analytics.studentAverageCount', {
    count: gradeDistributionTotal.value,
  })
})

const gradeChartStep = computed(() => {
  const maximum = Math.max(1, ...gradeDistribution.value.map((bin) => bin.count))
  const roughStep = maximum / 6
  const magnitude = 10 ** Math.floor(Math.log10(roughStep))
  const normalized = roughStep / magnitude
  let factor = 1
  if (normalized > 1.5 && normalized <= 3) {
    factor = 2
  } else if (normalized > 3 && normalized <= 7) {
    factor = 5
  } else if (normalized > 7) {
    factor = 10
  }
  return Math.max(1, factor * magnitude)
})

const gradeChartMaximum = computed(() => {
  const maximum = Math.max(1, ...gradeDistribution.value.map((bin) => bin.count))
  return Math.ceil(maximum / gradeChartStep.value) * gradeChartStep.value
})

const gradeChartTicks = computed(() => {
  const ticks: number[] = []
  for (let value = 0; value <= gradeChartMaximum.value; value += gradeChartStep.value) {
    ticks.push(value)
  }
  return ticks
})

const gradeChartBars = computed<GradeChartBar[]>(() => {
  const colors = [
    'var(--chart-primary)',
    'var(--chart-warning)',
    'var(--chart-accent)',
    'var(--chart-success)',
    'var(--chart-contrast)',
  ]
  const plotLeft = 58
  const plotWidth = 572
  const plotBottom = 270
  const plotHeight = 238
  const bandWidth = plotWidth / gradeDistribution.value.length
  const barWidth = 72
  return gradeDistribution.value.map((bin, index) => {
    const height = (bin.count / gradeChartMaximum.value) * plotHeight
    return {
      index,
      label: `${bin.minimum}–${bin.maximum}`,
      count: bin.count,
      color: colors[index]!,
      x: plotLeft + bandWidth * index + (bandWidth - barWidth) / 2,
      y: plotBottom - height,
      width: barWidth,
      height,
    }
  })
})

const hoveredGradeBar = computed(() => {
  if (hoveredGradeBin.value === null) {
    return null
  }
  return gradeChartBars.value[hoveredGradeBin.value] || null
})

function gradeChartY(value: number): number {
  return 270 - (value / gradeChartMaximum.value) * 238
}

function gradeTooltipX(bar: GradeChartBar): number {
  return Math.max(62, Math.min(474, bar.x + bar.width / 2 - 78))
}

function gradeTooltipY(bar: GradeChartBar): number {
  return Math.max(8, bar.y - 70)
}
</script>

<template>
  <article class="evaluation-detail-card analytics-card grade-distribution-card">
    <header class="evaluation-detail-heading">
      <div>
        <h4>
          {{ $t('deliveries.detail.dashboard.analytics.distributionTitle') }}
          <DashboardMetricInfo topic="gradeDistribution" />
        </h4>
        <p>{{ gradeDistributionText }}</p>
      </div>
      <span
        v-if="gradeDistributionTotal"
        class="dashboard-count"
      >
        {{ gradeDistributionCountLabel }}
      </span>
    </header>
    <label class="field distribution-activity-picker">
      <span>{{ $t('deliveries.detail.dashboard.analytics.activityLabel') }}</span>
      <select
        v-model="gradeDistributionActivityId"
        class="select"
      >
        <option value="">
          {{ $t('deliveries.detail.dashboard.analytics.allActivitiesAverage') }}
        </option>
        <option
          v-for="activity in gradeDistributionActivities"
          :key="activity.id"
          :value="activity.id"
        >
          {{ activity.name }}{{ moodleActivityReference(activity.id) }}
        </option>
      </select>
    </label>
    <div
      v-if="gradeDistributionTotal"
      class="distribution-chart"
    >
      <svg
        viewBox="0 0 660 345"
        role="img"
        :aria-label="$t('deliveries.detail.dashboard.analytics.distributionChartLabel')"
      >
        <g
          class="distribution-grid"
          aria-hidden="true"
        >
          <line
            v-for="tick in gradeChartTicks"
            :key="`horizontal-${tick}`"
            x1="58"
            x2="630"
            :y1="gradeChartY(tick)"
            :y2="gradeChartY(tick)"
          />
          <line
            v-for="boundary in 6"
            :key="`vertical-${boundary}`"
            :x1="58 + (boundary - 1) * 114.4"
            :x2="58 + (boundary - 1) * 114.4"
            y1="32"
            y2="270"
          />
        </g>

        <g
          class="distribution-axis-labels"
          aria-hidden="true"
        >
          <text
            v-for="tick in gradeChartTicks"
            :key="`label-${tick}`"
            x="47"
            :y="gradeChartY(tick) + 5"
            text-anchor="end"
          >
            {{ tick }}
          </text>
          <text
            class="distribution-axis-title"
            x="344"
            y="332"
            text-anchor="middle"
          >
            {{ $t('deliveries.detail.dashboard.analytics.axisGradeRange') }}
          </text>
          <text
            class="distribution-axis-title"
            transform="translate(16 151) rotate(-90)"
            text-anchor="middle"
          >
            {{ $t('deliveries.detail.dashboard.analytics.axisStudentCount') }}
          </text>
        </g>

        <g
          v-for="bar in gradeChartBars"
          :key="bar.label"
          class="distribution-bar"
          tabindex="0"
          @mouseenter="hoveredGradeBin = bar.index"
          @mouseleave="hoveredGradeBin = null"
          @focus="hoveredGradeBin = bar.index"
          @blur="hoveredGradeBin = null"
        >
          <title>{{ bar.label }}: {{ bar.count }}</title>
          <rect
            :x="bar.x"
            :y="bar.y"
            :width="bar.width"
            :height="bar.height"
            :fill="bar.color"
            rx="13"
          />
          <text
            :x="bar.x + bar.width / 2"
            y="299"
            text-anchor="middle"
          >
            {{ bar.label }}
          </text>
        </g>

        <g
          v-if="hoveredGradeBar"
          class="distribution-tooltip"
          aria-hidden="true"
        >
          <rect
            :x="gradeTooltipX(hoveredGradeBar)"
            :y="gradeTooltipY(hoveredGradeBar)"
            width="156"
            height="58"
            rx="10"
          />
          <text
            class="tooltip-range"
            :x="gradeTooltipX(hoveredGradeBar) + 12"
            :y="gradeTooltipY(hoveredGradeBar) + 22"
          >
            {{ hoveredGradeBar.label }}
          </text>
          <circle
            :cx="gradeTooltipX(hoveredGradeBar) + 16"
            :cy="gradeTooltipY(hoveredGradeBar) + 42"
            r="5"
            :fill="hoveredGradeBar.color"
          />
          <text
            class="tooltip-value"
            :x="gradeTooltipX(hoveredGradeBar) + 27"
            :y="gradeTooltipY(hoveredGradeBar) + 46"
          >
            {{
              $t('deliveries.detail.dashboard.analytics.distributionTooltip', {
                count: hoveredGradeBar.count,
              })
            }}
          </text>
        </g>
      </svg>
    </div>
    <div
      v-else
      class="analytics-empty"
    >
      <span
        class="material-symbols-rounded"
        aria-hidden="true"
      >
        bar_chart_off
      </span>
      <p>{{ $t('deliveries.detail.dashboard.analytics.noGrades') }}</p>
    </div>
  </article>
</template>

<style scoped>
.distribution-chart {
  position: relative;
  width: 100%;
  overflow: hidden;
  border: 1px solid var(--line-soft);
  border-radius: 18px;
  background: var(--panel);
}

.distribution-activity-picker {
  min-width: 0;
  margin-bottom: 12px;
}

.distribution-chart svg {
  display: block;
  width: 100%;
  height: auto;
  min-height: 290px;
}

.distribution-grid line {
  stroke: var(--line);
  stroke-width: 1;
}

.distribution-axis-labels text {
  fill: var(--muted);
  font-size: 13px;
  font-weight: 700;
}

.distribution-axis-labels .distribution-axis-title {
  fill: var(--text);
  font-size: 12px;
  font-weight: 900;
}

.distribution-bar {
  outline: none;
  cursor: default;
}

.distribution-bar rect {
  filter: drop-shadow(0 7px 8px color-mix(in srgb, var(--brand-primary-strong) 10%, transparent));
  transition:
    filter 0.18s ease,
    opacity 0.18s ease;
}

.distribution-bar:hover rect,
.distribution-bar:focus rect {
  filter: drop-shadow(0 9px 10px color-mix(in srgb, var(--brand-primary-strong) 18%, transparent));
  opacity: 0.9;
}

.distribution-bar > text {
  fill: var(--muted);
  font-size: 12px;
  font-weight: 850;
}

.distribution-tooltip {
  pointer-events: none;
}

.distribution-tooltip > rect {
  fill: color-mix(in srgb, var(--tooltip-surface) 92%, transparent);
  filter: drop-shadow(0 8px 12px color-mix(in srgb, var(--shadow-color) 22%, transparent));
}

.distribution-tooltip text {
  fill: var(--tooltip-text);
}

.distribution-tooltip .tooltip-range {
  font-size: 14px;
  font-weight: 900;
}

.distribution-tooltip .tooltip-value {
  font-size: 11px;
  font-weight: 750;
}
</style>

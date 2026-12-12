<script setup lang="ts">
import type {
  DashboardActivityInsight,
  DashboardActivitySummary,
  DashboardEngagement,
} from '~/types/development'

type ChartColor = 'primary' | 'accent' | 'warning' | 'contrast' | 'success' | 'neutral'

interface LineChartSeries {
  id: string
  label: string
  color: ChartColor
  values: Array<number | null>
}

const props = defineProps<{
  developmentId: string
  engagement: DashboardEngagement
  activitySummaries: DashboardActivitySummary[]
}>()

const emit = defineEmits<{ studentGroup: [group: string] }>()
const { locale, t } = useI18n()
const weeks = computed(() => props.engagement.weekly)

const participationOrder = ['FORUM', 'CHAT', 'ASSIGNMENT', 'QUIZ', 'CHOICE', 'WIKI']
const participationColors: Record<string, ChartColor> = {
  FORUM: 'primary',
  CHAT: 'accent',
  ASSIGNMENT: 'warning',
  QUIZ: 'contrast',
  CHOICE: 'success',
  WIKI: 'neutral',
}

const eventTypes = computed(() => {
  const types: string[] = []
  for (const type of participationOrder) {
    const present = props.engagement.weeklyParticipationByType.some((event) => event.eventType === type)
    if (present) {
      types.push(type)
    }
  }
  for (const event of props.engagement.weeklyParticipationByType) {
    if (!types.includes(event.eventType)) {
      types.push(event.eventType)
    }
  }
  return types
})

const socialParticipation = computed(() => props.engagement.socialParticipation)

const socialDistribution = computed(() => {
  const bins = [
    { label: t('deliveries.detail.dashboard.engagement.socialRanges.none'), count: 0 },
    { label: t('deliveries.detail.dashboard.engagement.socialRanges.low'), count: 0 },
    { label: t('deliveries.detail.dashboard.engagement.socialRanges.medium'), count: 0 },
    { label: t('deliveries.detail.dashboard.engagement.socialRanges.high'), count: 0 },
  ]
  for (const student of socialParticipation.value) {
    if (student.interventions === 0) {
      bins[0]!.count++
    } else if (student.interventions <= 3) {
      bins[1]!.count++
    } else if (student.interventions <= 6) {
      bins[2]!.count++
    } else {
      bins[3]!.count++
    }
  }
  return bins
})

const resubmissions = computed(() => props.engagement.resubmissions)
const consultations = computed(() => props.engagement.consultations)

const gradeDispersion = computed(() => {
  return [...props.activitySummaries]
    .filter((activity) => activity.gradeStandardDeviation !== null)
    .sort((first, second) => (second.gradeStandardDeviation || 0) - (first.gradeStandardDeviation || 0))
})

const weekLabels = computed(() => weeks.value.map((week) => formatWeek(week.weekStart)))

const participationSeries = computed<LineChartSeries[]>(() => {
  return eventTypes.value.map((type) => {
    let color: ChartColor = 'neutral'
    const mappedColor = participationColors[type]
    if (mappedColor) {
      color = mappedColor
    }
    return {
      id: type,
      label: eventLabel(type),
      color,
      values: weeks.value.map((week) => participationCount(week.weekStart, type)),
      details: weeks.value.map((week) =>
        Object.entries(
          props.engagement.weeklyParticipationByType.find(
            (event) => event.weekStart === week.weekStart && event.eventType === type,
          )?.activities || {},
        )
          .map(([label, value]) => ({ label, value }))
          .sort((first, second) => second.value - first.value),
      ),
    }
  })
})

const activeSeries = computed<LineChartSeries[]>(() => [
  {
    id: 'active',
    label: t('deliveries.detail.dashboard.engagement.activeLegend'),
    color: 'accent',
    values: weeks.value.map((week) => week.activePercentage),
  },
])

const teachingSeries = computed<LineChartSeries[]>(() => [
  {
    id: 'teaching-actions',
    label: t('deliveries.detail.dashboard.engagement.interactions'),
    color: 'primary',
    values: weeks.value.map((week) => week.teachingActions),
  },
  {
    id: 'announcements',
    label: t('deliveries.detail.dashboard.engagement.announcements'),
    color: 'success',
    values: weeks.value.map((week) => week.announcements),
  },
])

const socialLabels = computed(() => socialDistribution.value.map((bin) => bin.label))
const socialValues = computed(() => socialDistribution.value.map((bin) => bin.count))
const concentrationPercentiles = [0, 20, 40, 60, 80, 100]

const concentrationLabels = computed(() => {
  return concentrationPercentiles.map((value) => formatPercentage(value))
})

const concentrationValues = computed(() => {
  const ordered = [...socialParticipation.value].sort(
    (first, second) => second.interventions - first.interventions,
  )
  const totalInterventions = ordered.reduce((total, student) => total + student.interventions, 0)
  if (!ordered.length || totalInterventions <= 0) {
    return []
  }
  return concentrationPercentiles.map((percentile) => {
    const studentCount = Math.ceil((ordered.length * percentile) / 100)
    let accumulated = 0
    for (let index = 0; index < studentCount; index++) {
      accumulated += ordered[index]?.interventions || 0
    }
    return (accumulated / totalInterventions) * 100
  })
})

const concentrationSeries = computed<LineChartSeries[]>(() => [
  {
    id: 'observed-concentration',
    label: t('deliveries.detail.dashboard.engagement.concentrationObserved'),
    color: 'primary',
    values: concentrationValues.value,
  },
  {
    id: 'equal-distribution',
    label: t('deliveries.detail.dashboard.engagement.concentrationEquality'),
    color: 'neutral',
    values: concentrationPercentiles,
  },
])
const dispersionLabels = computed(() => gradeDispersion.value.map((activity) => activity.name))
const dispersionValues = computed(() =>
  gradeDispersion.value.map((activity) => {
    if (activity.gradeStandardDeviation === null) {
      return 0
    }
    return activity.gradeStandardDeviation
  }),
)

const hasParticipationData = computed(() => {
  return props.engagement.participationImported && weeks.value.some((week) => week.participationActions > 0)
})

const hasCommitmentData = computed(() => {
  return props.engagement.participationImported && weeks.value.some((week) => week.activePercentage !== null)
})

const hasSocialData = computed(() => {
  return props.engagement.participationImported && socialParticipation.value.length > 0
})

const hasConcentrationData = computed(() => concentrationValues.value.length > 0)

const hasTeachingData = computed(() => {
  const imported = props.engagement.participationImported || props.engagement.teachingImported
  return imported && weeks.value.some((week) => week.teachingActions > 0 || week.announcements > 0)
})

function formatInteger(value: number | null): string {
  if (value === null) {
    return t('deliveries.detail.dashboard.noData')
  }
  return new Intl.NumberFormat(locale.value, { maximumFractionDigits: 0 }).format(value)
}

function formatDecimal(value: number | null): string {
  if (value === null) {
    return t('deliveries.detail.dashboard.noData')
  }
  return new Intl.NumberFormat(locale.value, { maximumFractionDigits: 1 }).format(value)
}

function formatPercentage(value: number | null): string {
  if (value === null) {
    return t('deliveries.detail.dashboard.noData')
  }
  return new Intl.NumberFormat(locale.value, {
    style: 'percent',
    maximumFractionDigits: 1,
  }).format(value / 100)
}

function formatWeek(value: string): string {
  const date = new Date(`${value}T12:00:00`)
  if (Number.isNaN(date.getTime())) {
    return value
  }
  return new Intl.DateTimeFormat(locale.value, { day: '2-digit', month: 'short' }).format(date)
}

function barWidth(value: number | null, maximum = 100): string {
  if (value === null || maximum <= 0) {
    return '0%'
  }
  return `${Math.max(0, Math.min(100, (value / maximum) * 100))}%`
}

function eventLabel(type: string): string {
  return t(`deliveries.detail.dashboard.engagement.eventTypes.${type.toLowerCase()}`)
}

function participationCount(weekStart: string, eventType: string): number {
  const event = props.engagement.weeklyParticipationByType.find(
    (item) => item.weekStart === weekStart && item.eventType === eventType,
  )
  if (!event) {
    return 0
  }
  return event.count
}

function insightWidth(item: DashboardActivityInsight): string {
  return barWidth(item.percentage)
}
</script>

<template>
  <section
    class="tracking-section"
    :aria-label="$t('deliveries.detail.dashboard.engagement.regionLabel')"
  >
    <article class="academic-panel commitment-card">
      <header class="card-heading">
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          partner_exchange
        </span>
        <div>
          <h3>{{ $t('deliveries.detail.dashboard.engagement.commitmentTitle') }}</h3>
          <p>{{ $t('deliveries.detail.dashboard.engagement.commitmentText') }}</p>
        </div>
      </header>

      <div class="indicator-strip">
        <div class="indicator-card">
          <DashboardMetricInfo
            class="indicator-info"
            topic="active"
          />
          <small>{{ $t('deliveries.detail.dashboard.engagement.activeWeek') }}</small>
          <strong>{{ formatPercentage(engagement.activeStudentsPercentage) }}</strong>
        </div>
        <div class="indicator-card">
          <DashboardMetricInfo
            class="indicator-info"
            topic="declining"
          />
          <button
            class="indicator-toggle"
            type="button"
            :disabled="engagement.decliningStudents === null"
            @click="emit('studentGroup', 'declining')"
          >
            <small>{{ $t('deliveries.detail.dashboard.engagement.declining') }}</small>
            <strong>{{ formatInteger(engagement.decliningStudents) }}</strong>
            <span>
              {{ $t('deliveries.detail.dashboard.engagement.viewStudents') }}
              <span
                class="material-symbols-rounded"
                aria-hidden="true"
              >
                expand_more
              </span>
            </span>
          </button>
        </div>
        <div class="indicator-card">
          <DashboardMetricInfo
            class="indicator-info"
            topic="inactive"
          />
          <button
            class="indicator-toggle"
            type="button"
            :disabled="engagement.inactiveStudents === null"
            @click="emit('studentGroup', 'inactive')"
          >
            <small>
              {{
                $t('deliveries.detail.dashboard.engagement.inactive', {
                  days: engagement.inactivityWindowDays,
                })
              }}
            </small>
            <strong>{{ formatInteger(engagement.inactiveStudents) }}</strong>
            <span>
              {{ $t('deliveries.detail.dashboard.engagement.viewStudents') }}
              <span
                class="material-symbols-rounded"
                aria-hidden="true"
              >
                expand_more
              </span>
            </span>
          </button>
        </div>
      </div>

      <div class="section-chart-grid">
        <section class="chart-subsection">
          <h4>{{ $t('deliveries.detail.dashboard.engagement.activeLegend') }}</h4>
          <DashboardLineChart
            v-if="hasCommitmentData"
            :labels="weekLabels"
            :series="activeSeries"
            :accessible-label="$t('deliveries.detail.dashboard.engagement.commitmentChartLabel')"
            :x-axis-label="$t('deliveries.detail.dashboard.engagement.axisWeek')"
            :y-axis-label="$t('deliveries.detail.dashboard.engagement.axisStudentsPercentage')"
            percentage
          />
          <p
            v-else
            class="chart-empty"
          >
            {{ $t('deliveries.detail.dashboard.engagement.noCommitment') }}
          </p>
        </section>
        <section class="chart-subsection">
          <h4>
            {{ $t('deliveries.detail.dashboard.engagement.participationTitle') }}
            <DashboardMetricInfo topic="weeklyParticipation" />
          </h4>
          <DashboardLineChart
            v-if="hasParticipationData"
            :labels="weekLabels"
            :series="participationSeries"
            :accessible-label="$t('deliveries.detail.dashboard.engagement.participationChartLabel')"
            :x-axis-label="$t('deliveries.detail.dashboard.engagement.axisWeek')"
            :y-axis-label="$t('deliveries.detail.dashboard.engagement.axisActions')"
          />
          <p
            v-else
            class="chart-empty"
          >
            {{ $t('deliveries.detail.dashboard.engagement.noParticipation') }}
          </p>
        </section>
      </div>
      <DashboardTeacherNoticing
        :development-id="developmentId"
        :questions="[
          $t('deliveries.detail.dashboard.noticing.commitmentFirst'),
          $t('deliveries.detail.dashboard.noticing.commitmentSecond'),
        ]"
      />
    </article>

    <slot name="progress" />

    <article class="academic-panel tracking-card social-card">
      <header class="card-heading">
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          forum
        </span>
        <div>
          <h3>{{ $t('deliveries.detail.dashboard.engagement.socialTitle') }}</h3>
          <p>{{ $t('deliveries.detail.dashboard.engagement.socialText') }}</p>
        </div>
      </header>
      <div class="mini-kpis">
        <div class="indicator-card">
          <DashboardMetricInfo
            class="indicator-info"
            topic="social"
          />
          <button
            class="indicator-toggle"
            type="button"
            :disabled="engagement.isolatedStudents === null"
            @click="emit('studentGroup', 'isolated')"
          >
            <small>{{ $t('deliveries.detail.dashboard.engagement.isolated') }}</small>
            <strong>{{ formatInteger(engagement.isolatedStudents) }}</strong>
            <span>
              {{ $t('deliveries.detail.dashboard.engagement.viewStudents') }}
              <span
                class="material-symbols-rounded"
                aria-hidden="true"
              >
                expand_more
              </span>
            </span>
          </button>
        </div>
        <div class="indicator-card">
          <DashboardMetricInfo
            class="indicator-info"
            topic="concentration"
          />
          <small>{{ $t('deliveries.detail.dashboard.engagement.concentration') }}</small>
          <strong>{{ formatPercentage(engagement.topParticipationShare) }}</strong>
        </div>
      </div>

      <div class="section-chart-grid">
        <section class="chart-subsection">
          <h4>{{ $t('deliveries.detail.dashboard.engagement.socialDistributionTitle') }}</h4>
          <p>{{ $t('deliveries.detail.dashboard.engagement.socialDistributionText') }}</p>
          <DashboardBarChart
            v-if="hasSocialData"
            :labels="socialLabels"
            :values="socialValues"
            :accessible-label="$t('deliveries.detail.dashboard.engagement.socialChartLabel')"
            :x-axis-label="$t('deliveries.detail.dashboard.engagement.axisContributionRange')"
            :y-axis-label="$t('deliveries.detail.dashboard.engagement.axisStudentCount')"
            value-format="integer"
          />
          <p
            v-else
            class="chart-empty"
          >
            {{ $t('deliveries.detail.dashboard.engagement.noSocial') }}
          </p>
        </section>
        <section class="chart-subsection">
          <h4>
            {{ $t('deliveries.detail.dashboard.engagement.concentrationTitle') }}
            <DashboardMetricInfo topic="concentration" />
          </h4>
          <p>{{ $t('deliveries.detail.dashboard.engagement.concentrationText') }}</p>
          <DashboardLineChart
            v-if="hasConcentrationData"
            :labels="concentrationLabels"
            :series="concentrationSeries"
            :accessible-label="$t('deliveries.detail.dashboard.engagement.concentrationChartLabel')"
            :x-axis-label="$t('deliveries.detail.dashboard.engagement.axisTopStudentsPercentage')"
            :y-axis-label="$t('deliveries.detail.dashboard.engagement.axisCumulativeInterventions')"
            percentage
          />
          <p
            v-else
            class="chart-empty"
          >
            {{ $t('deliveries.detail.dashboard.engagement.noConcentration') }}
          </p>
        </section>
      </div>
      <DashboardTeacherNoticing
        :development-id="developmentId"
        :questions="[
          $t('deliveries.detail.dashboard.noticing.socialFirst'),
          $t('deliveries.detail.dashboard.noticing.socialSecond'),
        ]"
      />
    </article>

    <section class="formative-section">
      <article class="academic-panel formative-card">
        <header class="card-heading">
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            model_training
          </span>
          <div>
            <h3>{{ $t('deliveries.detail.dashboard.engagement.formativeTitle') }}</h3>
            <p>{{ $t('deliveries.detail.dashboard.engagement.formativeText') }}</p>
          </div>
        </header>

        <div class="formative-grid">
          <section>
            <h4>
              {{ $t('deliveries.detail.dashboard.engagement.resubmissions') }}
              <DashboardMetricInfo topic="resubmissions" />
            </h4>
            <div
              v-if="resubmissions.length"
              class="insight-list"
            >
              <div
                v-for="item in resubmissions"
                :key="item.activityName"
              >
                <span :title="item.activityName">{{ item.activityName }}</span>
                <strong>{{ formatPercentage(item.percentage) }}</strong>
                <div class="trend-track">
                  <i
                    class="resubmission-bar"
                    :style="{ width: insightWidth(item) }"
                  />
                </div>
              </div>
            </div>
            <p
              v-else
              class="chart-empty compact"
            >
              {{ $t('deliveries.detail.dashboard.engagement.noResubmissions') }}
            </p>
          </section>
          <section>
            <h4>
              {{ $t('deliveries.detail.dashboard.engagement.consultations') }}
              <DashboardMetricInfo topic="consultations" />
            </h4>
            <div
              v-if="consultations.length"
              class="insight-list"
            >
              <div
                v-for="item in consultations"
                :key="item.activityName"
              >
                <span :title="item.activityName">{{ item.activityName }}</span>
                <strong>{{ formatInteger(item.count) }}</strong>
                <div class="trend-track">
                  <i
                    class="consultation-bar"
                    :style="{ width: insightWidth(item) }"
                  />
                </div>
              </div>
            </div>
            <p
              v-else
              class="chart-empty compact"
            >
              {{ $t('deliveries.detail.dashboard.engagement.noConsultations') }}
            </p>
          </section>
          <section class="dispersion-chart-section">
            <h4>
              {{ $t('deliveries.detail.dashboard.engagement.dispersion') }}
              <DashboardMetricInfo topic="dispersion" />
            </h4>
            <DashboardBarChart
              v-if="gradeDispersion.length"
              :labels="dispersionLabels"
              :values="dispersionValues"
              :accessible-label="$t('deliveries.detail.dashboard.engagement.dispersionChartLabel')"
              :x-axis-label="$t('deliveries.detail.dashboard.engagement.axisActivity')"
              :y-axis-label="$t('deliveries.detail.dashboard.engagement.axisStandardDeviation')"
              value-format="decimal"
            />
            <p
              v-else
              class="chart-empty compact"
            >
              {{ $t('deliveries.detail.dashboard.engagement.noDispersion') }}
            </p>
          </section>
        </div>
        <slot name="evaluation" />
        <DashboardTeacherNoticing
          :development-id="developmentId"
          :questions="[
            $t('deliveries.detail.dashboard.noticing.formativeFirst'),
            $t('deliveries.detail.dashboard.noticing.formativeSecond'),
          ]"
        />
      </article>
    </section>

    <article class="academic-panel teaching-card">
      <header class="card-heading">
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          support_agent
        </span>
        <div>
          <h3>{{ $t('deliveries.detail.dashboard.engagement.teachingTitle') }}</h3>
          <p>{{ $t('deliveries.detail.dashboard.engagement.teachingText') }}</p>
        </div>
      </header>

      <div class="indicator-strip teaching-kpis">
        <div class="indicator-card">
          <DashboardMetricInfo
            class="indicator-info"
            topic="responseTime"
          />
          <small>{{ $t('deliveries.detail.dashboard.engagement.responseTime') }}</small>
          <strong>
            {{ formatDecimal(engagement.averageResponseHours) }}
            <em v-if="engagement.averageResponseHours !== null">
              {{ $t('deliveries.detail.dashboard.engagement.hoursUnit') }}
            </em>
          </strong>
        </div>
        <div class="indicator-card">
          <DashboardMetricInfo
            class="indicator-info"
            topic="pendingEvaluation"
          />
          <small>{{ $t('deliveries.detail.dashboard.engagement.pendingEvaluation') }}</small>
          <button
            class="dashboard-detail-link"
            type="button"
            @click="emit('studentGroup', 'ungraded')"
          >
            <strong>{{ formatInteger(engagement.pendingEvaluations) }}</strong>
            <span
              class="material-symbols-rounded"
              aria-hidden="true"
            >
              arrow_forward
            </span>
          </button>
        </div>
      </div>
      <DashboardLineChart
        v-if="hasTeachingData"
        :labels="weekLabels"
        :series="teachingSeries"
        :accessible-label="$t('deliveries.detail.dashboard.engagement.teachingChartLabel')"
        :x-axis-label="$t('deliveries.detail.dashboard.engagement.axisWeek')"
        :y-axis-label="$t('deliveries.detail.dashboard.engagement.axisActions')"
      />
      <p
        v-else
        class="chart-empty"
      >
        {{ $t('deliveries.detail.dashboard.engagement.noTeaching') }}
      </p>
      <DashboardTeacherNoticing
        :development-id="developmentId"
        :questions="[
          $t('deliveries.detail.dashboard.noticing.teachingFirst'),
          $t('deliveries.detail.dashboard.noticing.teachingSecond'),
        ]"
      />
    </article>
  </section>
</template>

<style scoped>
.tracking-section {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  min-width: 0;
  gap: 18px;
}

.tracking-title {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 20px;
  padding: 2px 2px 0;
}

.tracking-title h2 {
  margin: 3px 0 4px;
  font-size: 1.45rem;
  letter-spacing: -0.035em;
}

.tracking-title p {
  max-width: 720px;
  margin: 0;
  color: var(--muted);
  font-size: 0.86rem;
  line-height: 1.5;
}

.file-only-badge {
  display: inline-flex;
  flex: 0 0 auto;
  align-items: center;
  gap: 6px;
  padding: 7px 10px;
  border: 1px solid color-mix(in srgb, var(--brand-primary) 20%, transparent);
  border-radius: 999px;
  background: color-mix(in srgb, var(--brand-primary) 8%, transparent);
  color: var(--brand-primary);
  font-size: 0.73rem;
  font-weight: 900;
}

.file-only-badge span {
  font-size: 17px;
}

.tracking-card,
.commitment-card,
.formative-card,
.teaching-card {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  min-width: 0;
  align-content: start;
  gap: 18px;
}

.card-heading {
  display: flex;
  align-items: flex-start;
  gap: 11px;
}

.card-heading > span {
  display: grid;
  width: 40px;
  height: 40px;
  flex: 0 0 auto;
  border-radius: 13px;
  background: color-mix(in srgb, var(--brand-primary) 10%, transparent);
  color: var(--brand-primary);
  place-items: center;
}

.card-heading > div {
  min-width: 0;
}

.card-heading h3,
.card-heading p {
  margin: 0;
}

.card-heading h3 {
  font-size: 1rem;
  letter-spacing: -0.02em;
}

.card-heading p {
  margin-top: 3px;
  color: var(--muted);
  font-size: 0.76rem;
  line-height: 1.45;
}

.section-chart-grid {
  display: grid;
  align-items: stretch;
  gap: 18px;
  grid-template-columns: repeat(2, minmax(0, 1fr));
}

.chart-subsection {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  min-width: 0;
  align-content: start;
  gap: 12px;
  padding: 14px;
  border: 1px solid var(--line-soft);
  border-radius: 16px;
  background: var(--bg-secondary);
}

.chart-subsection h4,
.chart-subsection p {
  margin: 0;
}

.chart-subsection h4 {
  font-size: 0.82rem;
}

.chart-subsection > p:not(.chart-empty) {
  color: var(--muted);
  font-size: 0.72rem;
  line-height: 1.4;
}

.insight-list {
  display: grid;
  gap: 10px;
}

.trend-track {
  display: flex;
  height: 10px;
  overflow: hidden;
  border-radius: 999px;
  background: var(--bg-secondary);
}

.trend-track i {
  display: block;
  height: 100%;
}

.chart-empty {
  display: grid;
  min-height: 95px;
  margin: 0;
  color: var(--muted);
  font-size: 0.78rem;
  line-height: 1.45;
  text-align: center;
  place-items: center;
}

.chart-empty.compact {
  min-height: 78px;
}

.indicator-strip {
  display: grid;
  gap: 10px;
  grid-template-columns: repeat(3, minmax(0, 1fr));
}

.indicator-strip > div,
.indicator-strip > button,
.mini-kpis > div,
.mini-kpis > button {
  display: grid;
  gap: 4px;
  padding: 13px;
  border: 1px solid var(--line-soft);
  border-radius: 14px;
  background: var(--bg-secondary);
  text-align: left;
}

.indicator-strip small,
.mini-kpis small {
  color: var(--muted);
  font-size: 0.7rem;
  font-weight: 800;
  line-height: 1.3;
}

.indicator-strip strong,
.mini-kpis strong {
  color: var(--text);
  font-size: 1.35rem;
  line-height: 1;
}

.indicator-card {
  position: relative;
  min-width: 0;
  transition:
    border-color 0.18s ease,
    background 0.18s ease;
}

.indicator-info {
  position: absolute;
  top: 5px;
  right: 5px;
}

.indicator-card > small,
.indicator-toggle > small {
  padding-right: 24px;
}

.indicator-card > .indicator-toggle {
  display: grid;
  gap: 4px;
  min-width: 0;
  width: 100%;
  padding: 0;
  text-align: left;
}

.indicator-toggle {
  color: var(--text);
  cursor: pointer;
  font: inherit;
  transition:
    border-color 0.18s ease,
    background 0.18s ease,
    transform 0.18s ease;
}

.indicator-card:has(> .indicator-toggle:hover:not(:disabled)),
.indicator-card:has(> .indicator-toggle:focus-visible) {
  border-color: color-mix(in srgb, var(--brand-primary) 32%, transparent);
  background: color-mix(in srgb, var(--brand-primary) 7%, transparent);
}

.indicator-card > .indicator-toggle:hover:not(:disabled) {
  background: transparent;
  transform: none;
}

.indicator-toggle:disabled {
  cursor: default;
  opacity: 0.68;
}

.indicator-toggle > span:last-child {
  display: flex;
  align-items: center;
  gap: 2px;
  margin-top: 5px;
  color: var(--brand-primary);
  font-size: 0.68rem;
  font-weight: 900;
}

.indicator-toggle > span:last-child > span {
  font-size: 16px;
  transition: transform 0.18s ease;
}

.mini-kpis {
  display: grid;
  width: 100%;
  gap: 10px;
  grid-template-columns: repeat(2, minmax(0, 1fr));
}

.formative-section {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  min-width: 0;
  gap: 18px;
}

.formative-grid {
  display: grid;
  gap: 14px;
  grid-template-columns: repeat(2, minmax(0, 1fr));
}

.dispersion-chart-section {
  grid-column: 1 / -1;
}

.formative-grid > section {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  align-content: start;
  min-width: 0;
  padding: 14px;
  border: 1px solid var(--line-soft);
  border-radius: 16px;
  background: var(--bg-secondary);
}

.formative-grid h4 {
  margin: 0 0 13px;
  font-size: 0.78rem;
}

.insight-list > div {
  display: grid;
  min-width: 0;
  align-items: center;
  gap: 5px 8px;
  grid-template-columns: minmax(0, 1fr) auto;
}

.insight-list span {
  overflow: hidden;
  font-size: 0.7rem;
  font-weight: 800;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.insight-list strong {
  font-size: 0.7rem;
}

.insight-list .trend-track {
  height: 7px;
  grid-column: 1 / -1;
}

.resubmission-bar {
  border-radius: inherit;
  background: var(--chart-contrast);
}

.consultation-bar {
  border-radius: inherit;
  background: var(--chart-accent);
}

.teaching-kpis {
  max-width: 540px;
  grid-template-columns: repeat(2, minmax(0, 1fr));
}

.teaching-kpis em {
  font-size: 0.7rem;
  font-style: normal;
}

.analytics-note {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  margin: -3px 2px 0;
  color: var(--muted);
  font-size: 0.72rem;
  line-height: 1.45;
}

.analytics-note span {
  color: var(--brand-primary);
  font-size: 18px;
}

@media (width <= 980px) {
  .section-chart-grid,
  .formative-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}

@media (width <= 620px) {
  .tracking-title {
    align-items: flex-start;
    flex-direction: column;
  }

  .indicator-strip,
  .mini-kpis,
  .teaching-kpis {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>

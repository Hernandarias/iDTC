<script setup lang="ts">
import type { DashboardStudent, DashboardStudentEventPage } from '~/types/development'
import { apiErrorCode } from '~/utils/api-error'
import { moodleActivityReference } from '~/utils/moodle-activity'

const props = defineProps<{
  student: DashboardStudent | null
  developmentId: string
  from: string
  to: string
}>()
const emit = defineEmits<{ close: [] }>()
const api = useApi()
const { t, te, locale } = useI18n()
const events = ref<DashboardStudentEventPage | null>(null)
const loading = ref(false)
const error = ref('')
const start = ref(props.from)
const end = ref(props.to)
const eventType = ref('all')
const activitySearch = ref('')
const activityState = ref('delivered')
const activityPage = ref(0)
let loadVersion = 0
const activities = computed(() =>
  (props.student?.activities || [])
    .filter((row) => {
      if (
        !row.activityName
          .toLocaleLowerCase(locale.value)
          .includes(activitySearch.value.toLocaleLowerCase(locale.value))
      ) {
        return false
      }
      if (activityState.value === 'delivered') {
        return row.delivered
      }
      if (activityState.value === 'pending') {
        return row.deliveryKnown && !row.delivered
      }
      if (activityState.value === 'visible') {
        return row.visible === true
      }
      if (activityState.value === 'hidden') {
        return row.visible === false
      }
      return true
    })
    .sort(
      (first, second) =>
        Date.parse(second.gradedAt || second.occurredAt || '1970-01-01') -
        Date.parse(first.gradedAt || first.occurredAt || '1970-01-01'),
    ),
)
const pagedActivities = computed(() =>
  activities.value.slice(activityPage.value * 5, (activityPage.value + 1) * 5),
)
watch([activitySearch, activityState, () => props.student?.id], () => {
  activityPage.value = 0
})
const displayedEvents = computed(() =>
  (events.value?.items || []).filter((row) => {
    if (eventType.value === 'participation') {
      return row.participation
    }
    if (eventType.value === 'social') {
      return row.social
    }
    if (eventType.value === 'active') {
      return row.active
    }
    return true
  }),
)

async function loadEvents(page = 0): Promise<void> {
  if (!props.student) {
    return
  }
  const version = ++loadVersion
  loading.value = true
  error.value = ''
  const query = new URLSearchParams({ page: String(page), size: '5' })
  if (start.value) {
    query.set('from', start.value)
  }
  if (end.value) {
    query.set('to', end.value)
  }
  query.set('eventType', eventType.value)
  try {
    const result = await api.request<DashboardStudentEventPage>(
      `/teacher/developments/${props.developmentId}/dashboard/students/${encodeURIComponent(props.student.id)}/events?${query}`,
    )
    if (version === loadVersion) {
      events.value = result
    }
  } catch (failure) {
    if (version !== loadVersion) {
      return
    }
    const code = apiErrorCode(failure)
    if (code && te(`errors.${code}`)) {
      error.value = t(`errors.${code}`)
    } else {
      error.value = t('errors.generic')
    }
  } finally {
    if (version === loadVersion) {
      loading.value = false
    }
  }
}
function applyPeriod(from: string, to: string): void {
  start.value = from
  end.value = to
  void loadEvents()
}
function formatDate(value: string | null): string {
  if (!value) {
    return t('deliveries.detail.dashboard.noData')
  }
  return new Intl.DateTimeFormat(locale.value, { dateStyle: 'medium', timeStyle: 'short' }).format(
    new Date(value),
  )
}
function grade(value: number | null): string {
  if (value === null) {
    return t('deliveries.detail.dashboard.noData')
  }
  return new Intl.NumberFormat(locale.value, { maximumFractionDigits: 2 }).format(value)
}
function eventLabel(value: string): string {
  if (!value) {
    return t('deliveries.detail.dashboard.noData')
  }
  const key = `deliveries.detail.dashboard.events.${value.replaceAll(' ', '_')}`
  if (te(key)) {
    return t(key)
  }
  return value
}
function statusLabel(value: string | null): string {
  if (!value) {
    return ''
  }
  const key = `deliveries.detail.dashboard.details.statusValues.${value.replaceAll(' ', '_')}`
  if (te(key)) {
    return t(key)
  }
  return value
}
watch(
  () => props.student?.id,
  () => {
    start.value = props.from
    end.value = props.to
    eventType.value = 'all'
    activitySearch.value = ''
    activityState.value = 'delivered'
    events.value = null
    void loadEvents()
  },
  { immediate: true },
)
</script>

<template>
  <AppDialog
    :open="Boolean(student)"
    size="wide"
    :title="student?.name || ''"
    :eyebrow="$t('deliveries.detail.dashboard.studentFile')"
    @close="emit('close')"
  >
    <div
      v-if="student"
      class="student-file"
    >
      <p class="field-hint">{{ [student.email, student.groupName].filter(Boolean).join(' · ') }}</p>
      <div class="student-file-summary">
        <div>
          <small>
            {{ $t('deliveries.detail.dashboard.metrics.average') }}
            <DashboardMetricInfo topic="studentAverage" />
          </small>
          <strong>{{ grade(student.averageGrade) }}</strong>
        </div>
        <div>
          <small>
            {{ $t('deliveries.detail.dashboard.studentColumns.delivered') }}
            <DashboardMetricInfo topic="submissions" />
          </small>
          <strong>{{ student.deliveredActivities ?? '—' }}</strong>
        </div>
        <div>
          <small>
            {{ $t('deliveries.detail.dashboard.studentColumns.pending') }}
            <DashboardMetricInfo topic="pending" />
          </small>
          <strong>{{ student.pendingActivities ?? '—' }}</strong>
        </div>
      </div>
      <section>
        <h3>
          {{ $t('deliveries.detail.dashboard.details.grades') }}
          <DashboardMetricInfo topic="grades" />
        </h3>
        <div class="student-activity-filters">
          <label class="field">
            <span>{{ $t('deliveries.detail.dashboard.filters.activitySearch') }}</span>
            <input
              v-model="activitySearch"
              class="input"
              type="search"
            />
          </label>
          <label class="field">
            <span>{{ $t('deliveries.detail.dashboard.details.status') }}</span>
            <select
              v-model="activityState"
              class="select"
            >
              <option value="delivered">{{ $t('deliveries.detail.dashboard.details.delivered') }}</option>
              <option value="pending">{{ $t('deliveries.detail.dashboard.studentColumns.pending') }}</option>
              <option value="visible">{{ $t('deliveries.detail.dashboard.details.visible') }}</option>
              <option value="hidden">{{ $t('deliveries.detail.dashboard.details.hidden') }}</option>
              <option value="all">{{ $t('deliveries.detail.dashboard.filters.all') }}</option>
            </select>
          </label>
        </div>
        <div class="dashboard-table-scroll">
          <table class="dashboard-detail-table">
            <thead>
              <tr>
                <th>{{ $t('deliveries.detail.dashboard.details.activity') }}</th>
                <th>{{ $t('deliveries.detail.dashboard.details.status') }}</th>
                <th>{{ $t('deliveries.detail.dashboard.details.grade') }}</th>
                <th>{{ $t('deliveries.detail.dashboard.details.normalized') }}</th>
                <th>{{ $t('deliveries.detail.dashboard.details.date') }}</th>
              </tr>
            </thead>
            <tbody>
              <tr
                v-for="row in pagedActivities"
                :key="row.activityId"
              >
                <td>
                  <strong>{{ row.activityName }}</strong>
                  <small>
                    {{ $t(`deliveries.detail.dashboard.progress.${row.activityType.toLowerCase()}`)
                    }}{{ moodleActivityReference(row.activityId) }}
                  </small>
                  <small>
                    {{ $t('deliveries.detail.dashboard.details.opens') }}: {{ formatDate(row.opensAt) }}
                  </small>
                  <small>
                    {{ $t('deliveries.detail.dashboard.details.due') }}: {{ formatDate(row.dueAt) }}
                  </small>
                </td>
                <td>
                  <span v-if="row.visible === false">
                    {{ $t('deliveries.detail.dashboard.details.hidden') }} ·
                  </span>
                  <span v-if="row.restricted">
                    {{ $t('deliveries.detail.dashboard.details.restricted') }} ·
                  </span>
                  <span v-if="row.overdue">{{ $t('deliveries.detail.dashboard.details.overdue') }}</span>
                  <span v-else-if="row.delivered">
                    {{ $t('deliveries.detail.dashboard.details.delivered') }}
                  </span>
                  <span v-else-if="row.deliveryKnown">
                    {{ $t('deliveries.detail.dashboard.details.notSubmitted') }}
                  </span>
                  <span v-else>{{ $t('deliveries.detail.dashboard.noData') }}</span>
                  <small>{{ statusLabel(row.status) }}</small>
                </td>
                <td>
                  {{ grade(row.grade) }} / {{ grade(row.maximumGrade) }}
                  <details
                    v-if="row.questions?.length"
                    class="student-question-details"
                  >
                    <summary>{{ $t('deliveries.detail.dashboard.analytics.questionsTitle') }}</summary>
                    <ul>
                      <li
                        v-for="question in row.questions"
                        :key="question.label"
                      >
                        <strong>{{ question.label }}</strong>
                        <span>
                          {{ grade(question.score) }} / {{ grade(question.maximum) }} ·
                          {{ grade(question.percentage) }}
                          <template v-if="question.percentage !== null">%</template>
                        </span>
                      </li>
                    </ul>
                  </details>
                </td>
                <td>{{ grade(row.gradePercentage) }}</td>
                <td>{{ formatDate(row.gradedAt || row.occurredAt) }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <AppPagination
          v-model:page="activityPage"
          :page-size="5"
          :total="activities.length"
        />
        <p
          v-if="!activities.length"
          class="field-hint"
        >
          {{ $t('deliveries.detail.dashboard.details.empty') }}
        </p>
      </section>
      <section>
        <h3>
          {{ $t('deliveries.detail.dashboard.details.events') }}
          <DashboardMetricInfo topic="weeklyParticipation" />
        </h3>
        <DashboardDateFilter
          :from="start"
          :to="end"
          :busy="loading"
          @apply="applyPeriod"
        />
        <label class="field">
          <span>{{ $t('deliveries.detail.dashboard.filters.eventType') }}</span>
          <select
            v-model="eventType"
            class="select"
            @change="loadEvents()"
          >
            <option value="all">{{ $t('deliveries.detail.dashboard.filters.all') }}</option>
            <option value="active">{{ $t('deliveries.detail.dashboard.definitions.active.title') }}</option>
            <option value="participation">
              {{ $t('deliveries.detail.dashboard.metrics.weeklyParticipation') }}
            </option>
            <option value="social">{{ $t('deliveries.detail.dashboard.engagement.socialTitle') }}</option>
          </select>
        </label>
        <p
          v-if="error"
          class="form-error"
          role="alert"
        >
          {{ error }}
        </p>
        <p
          v-else-if="loading"
          class="field-hint"
        >
          {{ $t('deliveries.detail.dashboard.loading') }}
        </p>
        <div
          v-else
          class="event-history"
        >
          <article
            v-for="row in displayedEvents"
            :key="`${row.sourceFile}-${row.sourceRow}`"
            class="event-row"
          >
            <div>
              <strong>{{ eventLabel(row.event) }}</strong>
              <time>{{ formatDate(row.occurredAt) }}</time>
            </div>
            <p>
              {{ row.activity }}
              <span v-if="row.context && row.context !== row.activity">· {{ row.context }}</span>
            </p>
            <small>
              {{ row.component }} · {{ row.sourceFile }} ·
              {{ $t('deliveries.detail.dashboard.moodle.files.row', { row: row.sourceRow }) }}
            </small>
          </article>
          <p
            v-if="!displayedEvents.length"
            class="field-hint"
          >
            {{ $t('deliveries.detail.dashboard.details.empty') }}
          </p>
        </div>
        <AppPagination
          v-if="events"
          :page="events.page"
          :page-size="5"
          :total="events.totalItems"
          :busy="loading"
          @update:page="loadEvents"
        />
      </section>
    </div>
  </AppDialog>
</template>

<style scoped>
.student-file {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 22px;
  min-width: 0;
}

.student-file section {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 12px;
  min-width: 0;
}

.student-file h3,
.student-file p {
  margin: 0;
}

.student-file h3 {
  font-size: 1rem;
}

.student-activity-filters {
  display: grid;
  gap: 12px;
  grid-template-columns: repeat(2, minmax(0, 1fr));
}

.student-activity-filters > .field {
  min-width: 0;
}

.student-file-summary {
  display: grid;
  gap: 12px;
  grid-template-columns: repeat(3, minmax(0, 1fr));
}

.student-file-summary > div {
  display: grid;
  gap: 8px;
  padding: 14px;
  border: 1px solid var(--line-soft);
  border-radius: 14px;
  background: var(--bg-secondary);
}

.student-file-summary strong {
  font-size: 1.4rem;
}

.student-file-summary small {
  display: flex;
  align-items: center;
  justify-content: space-between;
  color: var(--muted);
}

.student-question-details {
  margin-top: 8px;
  min-width: 180px;
}

.student-question-details summary {
  cursor: pointer;
  color: var(--brand-primary);
}

.student-question-details ul {
  display: grid;
  gap: 8px;
  padding: 0;
  list-style: none;
}

.student-question-details li {
  display: grid;
  gap: 4px;
}

.event-history {
  display: grid;
  gap: 10px;
}

.event-row {
  display: grid;
  gap: 6px;
  padding: 12px;
  border: 1px solid var(--line-soft);
  border-radius: 12px;
  overflow-wrap: anywhere;
}

.event-row > div {
  display: flex;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.event-row small,
.event-row time {
  color: var(--muted);
  font-size: 0.75rem;
}

@media (width <= 620px) {
  .student-file-summary,
  .student-activity-filters {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>

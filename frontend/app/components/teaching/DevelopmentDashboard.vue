<script setup lang="ts">
import { useDevelopmentDashboard } from '~/composables/teaching/useDevelopmentDashboard'
import type { DashboardFinding, DashboardStudent } from '~/types/development'
import { moodleActivityReference } from '~/utils/moodle-activity'

interface DashboardMetric {
  key: string
  icon: string
  label: string
  value: number | null
  formattedValue: string
  support: string | null
}

const props = defineProps<{
  developmentId: string
  canManageMoodle: boolean
}>()

const teacherAssistant = useTeacherAssistant()
const { locale, t, te } = useI18n()
const selectedActivityId = ref('')
const selectedStudent = ref<DashboardStudent | null>(null)
const fileImportDialogOpen = ref(false)
const alertsExpanded = ref(false)
const from = ref('')
const to = ref('')
const { dashboard, loading, errorMessage, loadDashboard } = useDevelopmentDashboard({
  developmentId: () => props.developmentId,
  period: () => ({ from: from.value, to: to.value }),
})
const studentSearch = ref('')
const studentGroupFilter = ref('')
const progressType = ref('all')
const progressState = ref('visible')
const progressPage = ref(0)
const progressActivity = ref('')
const detailKind = ref<string | null>(null)
const detailSubjectId = ref('')
const detailTitle = ref('')
const detailExplanation = computed(() => {
  if (!detailKind.value) {
    return ''
  }
  let topic = detailKind.value
  if (topic === 'performance') {
    topic = 'lowPerformance'
  }
  if (topic === 'submissions') {
    topic = 'pending'
  }
  if (topic === 'activity' || topic === 'overdue') {
    topic = 'progress'
  }
  if (topic === 'lowActivityPerformance') {
    topic = 'lowPerformance'
  }
  if (topic === 'ungraded') {
    topic = 'pendingEvaluation'
  }
  return t(`deliveries.detail.dashboard.definitions.${topic}.text`)
})

const progressActivities = computed(() =>
  (dashboard.value?.activitySummaries || []).filter((activity) => {
    if (progressType.value !== 'all' && activity.type !== progressType.value) {
      return false
    }
    if (progressActivity.value && activity.id !== progressActivity.value) {
      return false
    }
    if (progressState.value === 'overdue' && activity.overdueStudents === 0) {
      return false
    }
    if (progressState.value === 'visible' && activity.visible !== true) {
      return false
    }
    if (progressState.value === 'hidden' && activity.visible !== false) {
      return false
    }
    return true
  }),
)
const pagedProgressActivities = computed(() =>
  progressActivities.value.slice(progressPage.value * 6, (progressPage.value + 1) * 6),
)
watch([progressType, progressActivity, progressState, dashboard], () => {
  progressPage.value = 0
})
const selectedProgressIds = computed(() => new Set(progressActivities.value.map((row) => row.id)))
const isActivityDetail = computed(() =>
  ['activity', 'overdue', 'lowActivityPerformance'].includes(detailKind.value || ''),
)
const detailGradeLabel = computed(() => {
  if (isActivityDetail.value) {
    return t('deliveries.detail.dashboard.details.activityGrade')
  }
  return t('deliveries.detail.dashboard.metrics.average')
})
const detailStudents = computed(() => {
  const students = (dashboard.value?.students || []).filter((student) => {
    if (detailKind.value === 'inactive') {
      return dashboard.value?.engagement.inactiveStudentNames.includes(student.name)
    }
    if (detailKind.value === 'declining') {
      return dashboard.value?.engagement.decliningStudentNames.includes(student.name)
    }
    if (detailKind.value === 'isolated') {
      return socialParticipation(student) === 0
    }
    if (detailKind.value === 'performance') {
      return student.averageGrade !== null && student.averageGrade < 60
    }
    if (detailKind.value === 'submissions') {
      return student.deliveredActivities === 0 && student.pendingActivities !== null
    }
    if (detailKind.value === 'overdue') {
      return student.activities.some((row) => row.activityId === detailSubjectId.value && row.overdue)
    }
    if (detailKind.value === 'lowActivityPerformance') {
      return student.activities.some(
        (row) =>
          row.activityId === detailSubjectId.value &&
          row.gradePercentage !== null &&
          row.gradePercentage < 60,
      )
    }
    if (detailKind.value === 'ungraded') {
      return dashboard.value?.engagement.pendingEvaluationDetails.some((row) => row.studentId === student.id)
    }
    if (detailKind.value === 'activity') {
      return student.activities.some((row) => row.activityId === detailSubjectId.value)
    }
    return true
  })
  if (isActivityDetail.value) {
    students.sort((first, second) => {
      const firstGrade = detailGrade(first)
      const secondGrade = detailGrade(second)
      if (firstGrade === null && secondGrade !== null) {
        return 1
      }
      if (secondGrade === null && firstGrade !== null) {
        return -1
      }
      if (firstGrade !== null && secondGrade !== null && firstGrade !== secondGrade) {
        return secondGrade - firstGrade
      }
      return first.name.localeCompare(second.name, locale.value)
    })
  }
  return students
})
const studentGroups = computed(() => [
  ...new Set(
    (dashboard.value?.students || [])
      .map((row) => row.groupName)
      .filter((name): name is string => Boolean(name)),
  ),
])

function pendingForStudent(id: string) {
  if (detailKind.value !== 'ungraded') {
    return []
  }
  return dashboard.value?.engagement.pendingEvaluationDetails.filter((row) => row.studentId === id) || []
}
function detailGrade(student: DashboardStudent): number | null {
  if (isActivityDetail.value) {
    return student.activities.find((row) => row.activityId === detailSubjectId.value)?.gradePercentage ?? null
  }
  return student.averageGrade
}
function eventLabel(label?: string): string {
  if (!label) {
    return t('deliveries.detail.dashboard.noData')
  }
  const key = `deliveries.detail.dashboard.events.${label.replaceAll(' ', '_')}`
  if (te(key)) {
    return t(key)
  }
  return label
}
function detailStatus(student: DashboardStudent): string {
  const row = student.activities.find((item) => item.activityId === detailSubjectId.value)
  if (!row) {
    return ''
  }
  if (row.overdue) {
    return t('deliveries.detail.dashboard.details.overdue')
  }
  if (row.delivered) {
    return t('deliveries.detail.dashboard.details.delivered')
  }
  if (!row.deliveryKnown) {
    return t('deliveries.detail.dashboard.noData')
  }
  return t('deliveries.detail.dashboard.details.notSubmitted')
}
function showDetail(kind: string, title: string): void {
  detailKind.value = kind
  detailTitle.value = title
}
function openActivity(id: string): void {
  const activity = dashboard.value?.activitySummaries.find((row) => row.id === id)
  if (!activity) {
    return
  }
  detailSubjectId.value = id
  showDetail('activity', activity.name)
}
function openMetric(key: string): void {
  if (key === 'alerts') {
    alertsExpanded.value = !alertsExpanded.value
    return
  }
  if (key === 'students') {
    document
      .getElementById('dashboard-students-title')
      ?.scrollIntoView({ behavior: 'smooth', block: 'start' })
    return
  }
  if (key === 'activities' || key === 'evaluations') {
    if (key === 'activities') {
      progressType.value = 'ASSIGNMENT'
    } else {
      progressType.value = 'QUIZ'
    }
    progressActivity.value = ''
    document
      .getElementById('dashboard-progress-title')
      ?.scrollIntoView({ behavior: 'smooth', block: 'start' })
    return
  }
  showDetail(key, t(`deliveries.detail.dashboard.metrics.${key}`))
}
function showStudentGroup(group: string): void {
  let topic = group
  if (group === 'isolated') {
    topic = 'social'
  }
  if (group === 'ungraded') {
    topic = 'pendingEvaluation'
  }
  showDetail(group, t(`deliveries.detail.dashboard.definitions.${topic}.title`))
}
function applyPeriod(start: string, end: string): void {
  from.value = start
  to.value = end
  void loadDashboard()
}

const STUDENT_TABLE_PAGE_SIZE = 20
const visibleStudentCount = ref(STUDENT_TABLE_PAGE_SIZE)

const activeMoodleConnection = computed(() => dashboard.value?.moodle || null)

const modalOpen = computed(() => {
  return selectedStudent.value !== null || detailKind.value !== null || fileImportDialogOpen.value
})

const moodleStatusLabel = computed(() => {
  const status = activeMoodleConnection.value?.status.toLowerCase() || 'disconnected'
  return t(`deliveries.detail.dashboard.moodle.status.${status}`)
})

const moodleStatusText = computed(() => {
  const connection = activeMoodleConnection.value
  if (connection?.status === 'CONNECTED') {
    if (connection.lastImportedAt) {
      return t('deliveries.detail.dashboard.moodle.files.importedStatusText', {
        date: formatDate(connection.lastImportedAt),
      })
    }
    return t('deliveries.detail.dashboard.moodle.files.readyText')
  }
  return t('deliveries.detail.dashboard.moodle.disconnectedText')
})

const moodleStatusIcon = computed(() => {
  if (activeMoodleConnection.value?.status === 'CONNECTED') {
    return 'task_alt'
  }
  return 'upload_file'
})

const moodleHasGeneralTrackingData = computed(() => {
  const connection = activeMoodleConnection.value
  if (!connection || connection.status !== 'CONNECTED') {
    return false
  }
  return Boolean(connection.lastImportedAt)
})

const hasMoodleData = computed(() => {
  return Boolean(dashboard.value && dashboard.value.availability !== 'NONE')
})

const activityIndicatorSource = computed<string | null>(() => {
  if (moodleHasGeneralTrackingData.value) {
    return t('deliveries.detail.dashboard.moodleSource')
  }
  return null
})

const weeklyParticipationPerStudent = computed(() => {
  const current = dashboard.value
  if (!current?.engagement.participationImported) {
    return null
  }
  const studentCount = current.general.studentCount
  if (studentCount === null || studentCount <= 0) {
    return null
  }
  const latestWeek = current.engagement.weekly.at(-1)
  if (!latestWeek) {
    return null
  }
  return latestWeek.participationActions / studentCount
})

const visibleStudents = computed(() => {
  const search = studentSearch.value.trim().toLocaleLowerCase()
  return (dashboard.value?.students || []).filter((student) => {
    if (studentGroupFilter.value && student.groupName !== studentGroupFilter.value) {
      return false
    }
    return (
      !search || [student.name, student.email].filter(Boolean).join(' ').toLocaleLowerCase().includes(search)
    )
  })
})

const displayedStudents = computed(() => {
  return visibleStudents.value.slice(0, visibleStudentCount.value)
})

const remainingStudentCount = computed(() => {
  return Math.max(0, visibleStudents.value.length - displayedStudents.value.length)
})

const nextStudentCount = computed(() => {
  return Math.min(STUDENT_TABLE_PAGE_SIZE, remainingStudentCount.value)
})

const openAlertCount = computed(() => dashboard.value?.general.openAlertCount ?? null)
function findingTopic(finding: DashboardFinding): string {
  const topics: Record<string, string> = {
    STUDENTS_WITHOUT_SUBMISSIONS: 'pending',
    DECLINING_ACTIVITY: 'declining',
    NO_RECENT_ACTIVITY: 'inactive',
    LOW_STUDENT_PERFORMANCE: 'lowPerformance',
    NO_SOCIAL_PARTICIPATION: 'social',
    ACTIVITY_PENDING_SUBMISSIONS: 'progress',
    ACTIVITY_LOW_AVERAGE: 'lowPerformance',
    MODULE_LOW_AVERAGE: 'lowPerformance',
    MODULE_WITHOUT_PARTICIPATION: 'weeklyParticipation',
    MODULE_INSUFFICIENT_DATA: 'alerts',
    PENDING_EVALUATIONS: 'pendingEvaluation',
  }
  return topics[finding.type] || 'alerts'
}
function openFinding(finding: DashboardFinding): void {
  detailSubjectId.value = finding.subjectId || ''
  const kinds: Record<string, string> = {
    STUDENTS_WITHOUT_SUBMISSIONS: 'submissions',
    DECLINING_ACTIVITY: 'declining',
    NO_RECENT_ACTIVITY: 'inactive',
    LOW_STUDENT_PERFORMANCE: 'performance',
    NO_SOCIAL_PARTICIPATION: 'isolated',
    ACTIVITY_PENDING_SUBMISSIONS: 'overdue',
    ACTIVITY_LOW_AVERAGE: 'lowActivityPerformance',
    PENDING_EVALUATIONS: 'ungraded',
  }
  const kind = kinds[finding.type]
  if (kind) {
    showDetail(
      kind,
      [t(`deliveries.detail.dashboard.findingTypes.${finding.type}`), finding.subjectLabel]
        .filter(Boolean)
        .join(' · '),
    )
  } else {
    teacherAssistant.startDevelopmentChat(
      props.developmentId,
      t('deliveries.detail.dashboard.findingPrompt', {
        type: t(`deliveries.detail.dashboard.findingTypes.${finding.type}`),
        subject: finding.subjectLabel || '',
        id: finding.id,
        value: finding.measuredValue ?? '',
        affected: finding.affectedStudents ?? '',
      }),
    )
  }
}

const metrics = computed<DashboardMetric[]>(() => {
  if (!dashboard.value) {
    return []
  }
  const general = dashboard.value.general
  return [
    {
      key: 'students',
      icon: 'groups',
      label: t('deliveries.detail.dashboard.metrics.students'),
      value: general.studentCount,
      formattedValue: formatInteger(general.studentCount),
      support: null,
    },
    {
      key: 'activities',
      icon: 'task_alt',
      label: t('deliveries.detail.dashboard.metrics.activities'),
      value: general.activityCount,
      formattedValue: formatInteger(general.activityCount),
      support: activityIndicatorSource.value,
    },
    {
      key: 'evaluations',
      icon: 'assignment',
      label: t('deliveries.detail.dashboard.metrics.evaluations'),
      value: general.evaluationCount,
      formattedValue: formatInteger(general.evaluationCount),
      support: activityIndicatorSource.value,
    },
    {
      key: 'average',
      icon: 'monitoring',
      label: t('deliveries.detail.dashboard.metrics.average'),
      value: general.averageGrade,
      formattedValue: formatDecimal(general.averageGrade),
      support: null,
    },
    {
      key: 'weeklyParticipation',
      icon: 'forum',
      label: t('deliveries.detail.dashboard.metrics.weeklyParticipation'),
      value: weeklyParticipationPerStudent.value,
      formattedValue: formatDecimal(weeklyParticipationPerStudent.value),
      support: t('deliveries.detail.dashboard.metrics.weeklyParticipationSupport'),
    },
    {
      key: 'alerts',
      icon: 'notifications_active',
      label: t('deliveries.detail.dashboard.metrics.openAlerts'),
      value: openAlertCount.value,
      formattedValue: formatInteger(openAlertCount.value),
      support: t('deliveries.detail.dashboard.alerts.openHint'),
    },
  ]
})

const selectedActivity = computed(() => {
  const activities = dashboard.value?.activityQuestions || []
  return activities.find((activity) => activity.id === selectedActivityId.value) || activities[0] || null
})

const questionChartLabels = computed(() => {
  return selectedActivity.value?.questions.map((question) => question.label) || []
})

const questionChartValues = computed(() => {
  return selectedActivity.value?.questions.map((question) => question.averagePercentage) || []
})
const questionChartDetails = computed(
  () => selectedActivity.value?.questions.map((question) => question.text || '') || [],
)

const studentsWithProgress = computed(() =>
  (dashboard.value?.students || []).filter((student) =>
    student.activities.some(
      (row) =>
        selectedProgressIds.value.has(row.activityId) &&
        row.deliveryKnown &&
        row.visible === true &&
        row.restricted === false &&
        row.dueAt &&
        (!row.opensAt || Date.parse(row.opensAt) <= Date.parse(dashboard.value?.updatedAt || '')),
    ),
  ),
)
const onTrackPercentage = computed(() => {
  const students = studentsWithProgress.value
  if (!students.length) {
    return null
  }
  const onTrack = students.filter(
    (student) =>
      !student.activities.some((row) => selectedProgressIds.value.has(row.activityId) && row.overdue),
  ).length
  return (onTrack / students.length) * 100
})
const delayedPercentage = computed(() => {
  if (onTrackPercentage.value === null) {
    return null
  }
  return 100 - onTrackPercentage.value
})

const lowestGradeActivities = computed(() => {
  return [...(dashboard.value?.activitySummaries || [])]
    .filter((activity) => activity.averageGrade !== null)
    .sort((first, second) => (first.averageGrade ?? 0) - (second.averageGrade ?? 0))
})

const availabilityLabel = computed(() => {
  if (!dashboard.value) {
    return ''
  }
  return t(`deliveries.detail.dashboard.availability.${dashboard.value.availability.toLowerCase()}`)
})

const availabilityIcon = computed(() => {
  if (dashboard.value?.availability === 'COMPLETE') {
    return 'check_circle'
  }
  if (dashboard.value?.availability === 'NONE') {
    return 'cloud_off'
  }
  return 'data_alert'
})

const availabilityText = computed(() => {
  if (dashboard.value?.availability === 'COMPLETE') {
    return t('deliveries.detail.dashboard.completeDataText')
  }
  if (dashboard.value?.availability === 'NONE') {
    return t('deliveries.detail.dashboard.noDataText')
  }
  return t('deliveries.detail.dashboard.partialDataText')
})

const studentCountLabel = computed(() => {
  const count = dashboard.value?.general.studentCount
  if (count === null || count === undefined) {
    return t('deliveries.detail.dashboard.noData')
  }
  return t('deliveries.detail.dashboard.studentCount', { count })
})

watch(dashboard, normalizeSelectedActivity)
watch(loading, (value) => {
  if (value) {
    visibleStudentCount.value = STUDENT_TABLE_PAGE_SIZE
  }
})

function normalizeSelectedActivity(): void {
  const activities = dashboard.value?.activityQuestions || []
  const exists = activities.some((activity) => activity.id === selectedActivityId.value)
  if (!exists) {
    selectedActivityId.value = activities[0]?.id || ''
  }
}

function showMoreStudents(): void {
  visibleStudentCount.value += STUDENT_TABLE_PAGE_SIZE
}

function showFewerStudents(): void {
  visibleStudentCount.value = STUDENT_TABLE_PAGE_SIZE
}

function weeklyActivity(student: DashboardStudent): number | null {
  if (!dashboard.value?.engagement.participationImported) {
    return null
  }
  const latestWeek = dashboard.value.engagement.weekly.at(-1)
  if (!latestWeek) {
    return null
  }
  for (const point of student.weeklyActivity) {
    if (point.weekStart === latestWeek.weekStart) {
      return point.participationCount
    }
  }
  return 0
}

function socialParticipation(student: DashboardStudent): number | null {
  if (!dashboard.value?.engagement.participationImported) {
    return null
  }
  const participation = dashboard.value.engagement.socialParticipation.find((item) => {
    return item.studentName === student.name
  })
  return participation?.interventions ?? null
}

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
  return new Intl.NumberFormat(locale.value, {
    minimumFractionDigits: 1,
    maximumFractionDigits: 2,
  }).format(value)
}

function formatPercentage(value: number): string {
  return new Intl.NumberFormat(locale.value, {
    style: 'percent',
    minimumFractionDigits: 0,
    maximumFractionDigits: 1,
  }).format(value / 100)
}

function questionBarWidth(value: number | null): string {
  if (value === null || !Number.isFinite(value)) {
    return '0%'
  }
  return `${Math.max(0, Math.min(100, value))}%`
}

function activityTypeLabel(type: string): string {
  if (type === 'ASSIGNMENT') {
    return t('deliveries.detail.dashboard.progress.assignment')
  }
  if (type === 'QUIZ' || type === 'EVALUATION') {
    return t('deliveries.detail.dashboard.progress.quiz')
  }
  return t('deliveries.detail.dashboard.progress.activity')
}

function formatDate(value: string | null): string {
  if (!value) {
    return t('deliveries.detail.dashboard.noData')
  }
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) {
    return t('deliveries.detail.dashboard.noData')
  }
  return new Intl.DateTimeFormat(locale.value, {
    dateStyle: 'medium',
    timeStyle: 'short',
  }).format(date)
}

function initials(student: DashboardStudent): string {
  const words = student.name.trim().split(/\s+/).filter(Boolean)
  if (!words.length) {
    return '—'
  }
  return words
    .slice(0, 2)
    .map((word) => word.charAt(0).toLocaleUpperCase(locale.value))
    .join('')
}

function setFileImportDialogState(open: boolean): void {
  fileImportDialogOpen.value = open
}

function refreshAfterFileImport(): void {
  void loadDashboard()
}

function openStudent(student: DashboardStudent): void {
  detailKind.value = null
  selectedStudent.value = student
}
function closeStudent(): void {
  selectedStudent.value = null
}
onMounted(loadDashboard)
</script>

<template>
  <div class="dashboard-shell">
    <div
      class="dashboard-content"
      :inert="modalOpen"
    >
      <section
        v-if="loading && !dashboard"
        class="academic-panel dashboard-state"
        aria-live="polite"
      >
        <span class="spinner brand" />
        <p>{{ $t('deliveries.detail.dashboard.loading') }}</p>
      </section>

      <section
        v-else-if="errorMessage"
        class="academic-panel dashboard-state dashboard-error"
        role="alert"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          cloud_off
        </span>
        <h2>{{ $t('deliveries.detail.dashboard.errorTitle') }}</h2>
        <p>{{ errorMessage }}</p>
        <button
          class="secondary-btn"
          type="button"
          @click="loadDashboard"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            refresh
          </span>
          {{ $t('deliveries.detail.dashboard.retry') }}
        </button>
      </section>

      <template v-else-if="dashboard">
        <section
          v-if="activeMoodleConnection"
          class="academic-panel moodle-connection"
          :class="`is-${activeMoodleConnection.status.toLowerCase()}`"
          aria-labelledby="moodle-connection-title"
        >
          <div class="moodle-connection-main">
            <span
              class="moodle-connection-icon material-symbols-rounded"
              aria-hidden="true"
            >
              {{ moodleStatusIcon }}
            </span>
            <div>
              <span class="eyebrow">{{ $t('deliveries.detail.dashboard.moodle.eyebrow') }}</span>
              <h2 id="moodle-connection-title">{{ $t('deliveries.detail.dashboard.moodle.title') }}</h2>
              <span
                class="moodle-status"
                :class="`is-${activeMoodleConnection.status.toLowerCase()}`"
              >
                {{ moodleStatusLabel }}
              </span>
              <p>{{ moodleStatusText }}</p>
            </div>
          </div>

          <dl
            v-if="activeMoodleConnection.status !== 'DISCONNECTED'"
            class="moodle-details"
          >
            <div>
              <dt>{{ $t('deliveries.detail.dashboard.moodle.site') }}</dt>
              <dd>
                <a
                  v-if="activeMoodleConnection.baseUrl"
                  :href="activeMoodleConnection.baseUrl"
                  target="_blank"
                  rel="noopener noreferrer"
                >
                  {{ activeMoodleConnection.baseUrl }}
                  <span
                    class="material-symbols-rounded"
                    aria-hidden="true"
                  >
                    open_in_new
                  </span>
                </a>
                <template v-else>{{ $t('deliveries.detail.dashboard.noData') }}</template>
              </dd>
            </div>
            <div>
              <dt>{{ $t('deliveries.detail.dashboard.moodle.course') }}</dt>
              <dd>
                {{ activeMoodleConnection.courseName || $t('deliveries.detail.dashboard.noData') }}
                <small v-if="activeMoodleConnection.courseId">
                  {{
                    $t('deliveries.detail.dashboard.moodle.courseId', { id: activeMoodleConnection.courseId })
                  }}
                </small>
              </dd>
            </div>
            <div>
              <dt>{{ $t('deliveries.detail.dashboard.moodle.files.lastImportLabel') }}</dt>
              <dd>{{ formatDate(activeMoodleConnection.lastImportedAt) }}</dd>
            </div>
          </dl>

          <div class="moodle-actions">
            <MoodleFileImport
              v-if="canManageMoodle"
              :development-id="props.developmentId"
              :connection="activeMoodleConnection"
              @dialog-state="setFileImportDialogState"
              @imported="refreshAfterFileImport"
            />
          </div>
        </section>

        <section
          class="academic-panel dashboard-overview"
          aria-labelledby="development-dashboard-title"
        >
          <header class="dashboard-heading">
            <div>
              <span class="eyebrow">{{ $t('deliveries.detail.dashboard.eyebrow') }}</span>
              <h2 id="development-dashboard-title">{{ $t('deliveries.detail.dashboard.title') }}</h2>
              <p>{{ $t('deliveries.detail.dashboard.subtitle') }}</p>
            </div>
          </header>

          <div
            class="dashboard-availability"
            :class="`is-${dashboard.availability.toLowerCase()}`"
          >
            <span
              class="material-symbols-rounded"
              aria-hidden="true"
            >
              {{ availabilityIcon }}
            </span>
            <div>
              <strong>{{ availabilityLabel }}</strong>
              <p>{{ availabilityText }}</p>
            </div>
          </div>

          <template v-if="hasMoodleData">
            <DashboardDateFilter
              :from="from"
              :to="to"
              :busy="loading"
              @apply="applyPeriod"
            />
            <p class="field-hint">{{ $t('deliveries.detail.dashboard.filters.scope') }}</p>
            <div class="dashboard-kpis">
              <article
                v-for="metric in metrics"
                :key="metric.key"
                class="dashboard-kpi"
              >
                <DashboardMetricInfo
                  class="indicator-info"
                  :topic="metric.key"
                />
                <button
                  class="dashboard-kpi-main"
                  type="button"
                  @click="openMetric(metric.key)"
                >
                  <span
                    class="dashboard-kpi-icon material-symbols-rounded"
                    aria-hidden="true"
                  >
                    {{ metric.icon }}
                  </span>
                  <span class="dashboard-kpi-copy">
                    <strong :class="{ 'is-missing': metric.value === null }">
                      {{ metric.formattedValue }}
                    </strong>
                    <span>{{ metric.label }}</span>
                    <small v-if="metric.support">{{ metric.support }}</small>
                  </span>
                </button>
                <div class="dashboard-kpi-footer">
                  <button
                    class="dashboard-detail-link"
                    type="button"
                    @click="openMetric(metric.key)"
                  >
                    {{ $t('deliveries.detail.dashboard.details.more') }}
                    <span
                      class="material-symbols-rounded"
                      aria-hidden="true"
                    >
                      arrow_forward
                    </span>
                  </button>
                </div>
              </article>
            </div>

            <section
              v-if="alertsExpanded"
              id="dashboard-alert-details"
              class="dashboard-alert-details"
            >
              <header>
                <div>
                  <h3>{{ $t('deliveries.detail.dashboard.engagement.alertsTitle') }}</h3>
                  <p>{{ $t('deliveries.detail.dashboard.engagement.alertsText') }}</p>
                </div>
                <button
                  class="icon-btn"
                  type="button"
                  :aria-label="$t('common.close')"
                  @click="alertsExpanded = false"
                >
                  <span
                    class="material-symbols-rounded"
                    aria-hidden="true"
                  >
                    close
                  </span>
                </button>
              </header>
              <div class="dashboard-alert-grid">
                <article
                  v-for="finding in dashboard.findings"
                  :key="finding.id"
                >
                  <DashboardMetricInfo
                    class="indicator-info"
                    :topic="findingTopic(finding)"
                  />
                  <strong>{{ $t(`deliveries.detail.dashboard.findingTypes.${finding.type}`) }}</strong>
                  <small v-if="finding.subjectLabel">{{ finding.subjectLabel }}</small>
                  <span v-if="finding.affectedStudents !== null">
                    {{
                      $t('deliveries.detail.dashboard.details.affected', { count: finding.affectedStudents })
                    }}
                  </span>
                  <small v-if="finding.measuredValue !== null">
                    {{ $t('deliveries.detail.dashboard.details.measured') }}:
                    {{ formatDecimal(finding.measuredValue) }}
                  </small>
                  <div class="dashboard-kpi-footer">
                    <button
                      class="dashboard-detail-link"
                      type="button"
                      @click="openFinding(finding)"
                    >
                      {{ $t('deliveries.detail.dashboard.details.more') }}
                      <span
                        class="material-symbols-rounded"
                        aria-hidden="true"
                      >
                        arrow_forward
                      </span>
                    </button>
                  </div>
                </article>
              </div>
            </section>

            <DashboardTeacherNoticing
              :development-id="developmentId"
              :questions="[
                $t('deliveries.detail.dashboard.noticing.overviewFirst'),
                $t('deliveries.detail.dashboard.noticing.overviewSecond'),
              ]"
            />
          </template>
        </section>

        <template v-if="hasMoodleData">
          <DashboardInterventionSuggestions
            :development-id="props.developmentId"
            :dashboard-updated-at="dashboard.updatedAt"
          />

          <DashboardEngagementAnalytics
            :development-id="developmentId"
            :engagement="dashboard.engagement"
            :activity-summaries="dashboard.activitySummaries"
            @student-group="showStudentGroup"
          >
            <template #progress>
              <section
                class="progress-insights"
                :aria-label="$t('deliveries.detail.dashboard.progress.regionLabel')"
              >
                <article class="academic-panel progress-card">
                  <header class="analytics-heading">
                    <div>
                      <span class="eyebrow">{{ $t('deliveries.detail.dashboard.progress.eyebrow') }}</span>
                      <h2 id="dashboard-progress-title">
                        {{ $t('deliveries.detail.dashboard.progress.title') }}
                        <DashboardMetricInfo topic="progress" />
                      </h2>
                    </div>
                  </header>

                  <div
                    v-if="onTrackPercentage !== null && delayedPercentage !== null"
                    class="pace-summary"
                  >
                    <div class="pace-stat is-on-track">
                      <span
                        class="material-symbols-rounded"
                        aria-hidden="true"
                      >
                        check_circle
                      </span>
                      <div>
                        <strong>{{ formatPercentage(onTrackPercentage) }}</strong>
                        <small>{{ $t('deliveries.detail.dashboard.progress.onTrack') }}</small>
                      </div>
                    </div>
                    <div class="pace-stat is-delayed">
                      <span
                        class="material-symbols-rounded"
                        aria-hidden="true"
                      >
                        schedule
                      </span>
                      <div>
                        <strong>{{ formatPercentage(delayedPercentage) }}</strong>
                        <small>{{ $t('deliveries.detail.dashboard.progress.delayed') }}</small>
                      </div>
                    </div>
                  </div>
                  <div
                    v-else
                    class="insight-empty"
                  >
                    {{ $t('deliveries.detail.dashboard.progress.noProgressData') }}
                  </div>

                  <div class="dashboard-filter-bar">
                    <label class="field">
                      <span>{{ $t('deliveries.detail.dashboard.filters.type') }}</span>
                      <select
                        v-model="progressType"
                        class="select"
                      >
                        <option value="all">{{ $t('deliveries.detail.dashboard.filters.all') }}</option>
                        <option value="ASSIGNMENT">
                          {{ $t('deliveries.detail.dashboard.progress.assignment') }}
                        </option>
                        <option value="QUIZ">{{ $t('deliveries.detail.dashboard.progress.quiz') }}</option>
                      </select>
                    </label>
                    <label class="field">
                      <span>{{ $t('deliveries.detail.dashboard.details.activity') }}</span>
                      <select
                        v-model="progressActivity"
                        class="select"
                      >
                        <option value="">{{ $t('deliveries.detail.dashboard.filters.all') }}</option>
                        <option
                          v-for="activity in dashboard.activitySummaries"
                          :key="activity.id"
                          :value="activity.id"
                        >
                          {{ activity.name }}{{ moodleActivityReference(activity.id) }}
                        </option>
                      </select>
                    </label>
                    <label class="field">
                      <span>{{ $t('deliveries.detail.dashboard.details.status') }}</span>
                      <select
                        v-model="progressState"
                        class="select"
                      >
                        <option value="all">{{ $t('deliveries.detail.dashboard.filters.all') }}</option>
                        <option value="overdue">
                          {{ $t('deliveries.detail.dashboard.details.overdue') }}
                        </option>
                        <option value="visible">
                          {{ $t('deliveries.detail.dashboard.details.visible') }}
                        </option>
                        <option value="hidden">{{ $t('deliveries.detail.dashboard.details.hidden') }}</option>
                      </select>
                    </label>
                  </div>
                  <div class="dashboard-table-scroll">
                    <table class="dashboard-detail-table">
                      <thead>
                        <tr>
                          <th>{{ $t('deliveries.detail.dashboard.details.activity') }}</th>
                          <th>{{ $t('deliveries.detail.dashboard.details.status') }}</th>
                          <th>{{ $t('deliveries.detail.dashboard.details.due') }}</th>
                          <th>{{ $t('deliveries.detail.dashboard.studentColumns.delivered') }}</th>
                          <th>
                            {{ $t('deliveries.detail.dashboard.studentColumns.pending') }}
                            <DashboardMetricInfo topic="pending" />
                          </th>
                          <th>{{ $t('deliveries.detail.dashboard.details.overdue') }}</th>
                          <th>{{ $t('deliveries.detail.dashboard.metrics.average') }}</th>
                          <th />
                        </tr>
                      </thead>
                      <tbody>
                        <tr
                          v-for="activity in pagedProgressActivities"
                          :key="activity.id"
                        >
                          <td>
                            <strong>{{ activity.name }}</strong>
                            <small>
                              {{ activityTypeLabel(activity.type) }}{{ moodleActivityReference(activity.id) }}
                            </small>
                          </td>
                          <td>
                            <span v-if="activity.visible === false">
                              {{ $t('deliveries.detail.dashboard.details.hidden') }}
                            </span>
                            <span v-else-if="activity.visible">
                              {{ $t('deliveries.detail.dashboard.details.visible') }}
                            </span>
                            <span v-else>—</span>
                            <small v-if="activity.restricted">
                              {{ $t('deliveries.detail.dashboard.details.restricted') }}
                            </small>
                            <small v-if="activity.opensAt">
                              {{ $t('deliveries.detail.dashboard.details.opens') }}:
                              {{ formatDate(activity.opensAt) }}
                            </small>
                          </td>
                          <td>{{ formatDate(activity.dueAt) }}</td>
                          <td>{{ activity.deliveredStudents }}</td>
                          <td>{{ activity.pendingStudents }}</td>
                          <td>{{ activity.overdueStudents }}</td>
                          <td>{{ formatDecimal(activity.averageGrade) }}</td>
                          <td>
                            <button
                              class="secondary-btn compact"
                              type="button"
                              @click="openActivity(activity.id)"
                            >
                              {{ $t('deliveries.detail.dashboard.details.more') }}
                            </button>
                          </td>
                        </tr>
                      </tbody>
                    </table>
                  </div>
                  <AppPagination
                    v-model:page="progressPage"
                    :page-size="6"
                    :total="progressActivities.length"
                  />
                  <p class="field-hint">{{ $t('deliveries.detail.dashboard.filters.snapshot') }}</p>
                  <DashboardTeacherNoticing
                    :development-id="developmentId"
                    :questions="[
                      $t('deliveries.detail.dashboard.noticing.progressFirst'),
                      $t('deliveries.detail.dashboard.noticing.progressSecond'),
                    ]"
                  />
                </article>
              </section>
            </template>

            <template #evaluation>
              <section class="evaluation-details">
                <article class="evaluation-detail-card progress-card lowest-grades-card">
                  <header class="evaluation-detail-heading">
                    <div>
                      <h4>{{ $t('deliveries.detail.dashboard.progress.lowestGrades') }}</h4>
                      <p>{{ $t('deliveries.detail.dashboard.progress.lowestGradesText') }}</p>
                    </div>
                  </header>
                  <ol
                    v-if="lowestGradeActivities.length"
                    class="activity-ranking grade-ranking"
                  >
                    <li
                      v-for="(activity, index) in lowestGradeActivities"
                      :key="activity.id"
                    >
                      <span class="ranking-position">{{ index + 1 }}</span>
                      <div class="ranking-label">
                        <button
                          class="dashboard-detail-link"
                          type="button"
                          @click="openActivity(activity.id)"
                        >
                          {{ activity.name }}
                        </button>
                        <small>
                          {{ activityTypeLabel(activity.type) }} ·
                          {{
                            $t('deliveries.detail.dashboard.progress.gradedCount', {
                              count: activity.gradedStudents,
                            })
                          }}
                        </small>
                      </div>
                      <div class="ranking-value">
                        <strong>{{ formatDecimal(activity.averageGrade) }}</strong>
                        <div class="ranking-track grade-track">
                          <span :style="{ width: questionBarWidth(activity.averageGrade || 0) }" />
                        </div>
                      </div>
                    </li>
                  </ol>
                  <div
                    v-else
                    class="insight-empty grades-empty"
                  >
                    <span
                      class="material-symbols-rounded"
                      aria-hidden="true"
                    >
                      query_stats
                    </span>
                    {{ $t('deliveries.detail.dashboard.progress.noGradeData') }}
                  </div>
                </article>

                <section
                  class="dashboard-analytics"
                  :aria-label="$t('deliveries.detail.dashboard.analytics.regionLabel')"
                >
                  <DashboardGradeDistribution
                    :students="visibleStudents"
                    :activities="dashboard.activitySummaries"
                  />

                  <article class="evaluation-detail-card analytics-card question-performance-card">
                    <header class="evaluation-detail-heading question-heading">
                      <div>
                        <h4>
                          {{ $t('deliveries.detail.dashboard.analytics.questionsTitle') }}
                          <DashboardMetricInfo topic="questions" />
                        </h4>
                        <p>{{ $t('deliveries.detail.dashboard.analytics.questionsText') }}</p>
                      </div>
                      <label
                        v-if="dashboard.activityQuestions.length"
                        class="activity-picker"
                      >
                        <span>{{ $t('deliveries.detail.dashboard.analytics.activityLabel') }}</span>
                        <select v-model="selectedActivityId">
                          <option
                            v-for="activity in dashboard.activityQuestions"
                            :key="activity.id"
                            :value="activity.id"
                          >
                            {{ activity.name }}
                          </option>
                        </select>
                      </label>
                    </header>
                    <div
                      v-if="selectedActivity"
                      class="question-chart"
                    >
                      <div class="question-summary">
                        <strong>{{ selectedActivity.name }}</strong>
                        <span>
                          {{
                            $t('deliveries.detail.dashboard.analytics.participantCount', {
                              count: selectedActivity.participantCount,
                            })
                          }}
                        </span>
                      </div>
                      <DashboardBarChart
                        :labels="questionChartLabels"
                        :values="questionChartValues"
                        :details="questionChartDetails"
                        :accessible-label="$t('deliveries.detail.dashboard.analytics.questionChartLabel')"
                        :x-axis-label="$t('deliveries.detail.dashboard.analytics.axisQuestion')"
                        :y-axis-label="$t('deliveries.detail.dashboard.analytics.axisPerformance')"
                        value-format="percentage"
                      />
                    </div>
                    <div
                      v-else
                      class="analytics-empty"
                    >
                      <span
                        class="material-symbols-rounded"
                        aria-hidden="true"
                      >
                        quiz
                      </span>
                      <p>{{ $t('deliveries.detail.dashboard.analytics.noQuestionData') }}</p>
                    </div>
                  </article>
                </section>
              </section>
            </template>
          </DashboardEngagementAnalytics>

          <section
            class="academic-panel dashboard-section student-section"
            aria-labelledby="dashboard-students-title"
          >
            <header class="dashboard-section-heading">
              <div>
                <span class="eyebrow">{{ $t('deliveries.detail.dashboard.studentsEyebrow') }}</span>
                <h2 id="dashboard-students-title">{{ $t('deliveries.detail.dashboard.studentsTitle') }}</h2>
                <p>{{ $t('deliveries.detail.dashboard.studentsText') }}</p>
              </div>
              <span class="dashboard-count">
                {{ studentCountLabel }}
              </span>
            </header>

            <div class="dashboard-filter-bar">
              <label class="field">
                <span>{{ $t('deliveries.detail.dashboard.filters.studentSearch') }}</span>
                <input
                  v-model="studentSearch"
                  class="input"
                  type="search"
                />
              </label>
              <label
                v-if="studentGroups.length"
                class="field"
              >
                <span>{{ $t('deliveries.detail.dashboard.studentColumns.group') }}</span>
                <select
                  v-model="studentGroupFilter"
                  class="select"
                >
                  <option value="">{{ $t('deliveries.detail.dashboard.filters.all') }}</option>
                  <option
                    v-for="group in studentGroups"
                    :key="group"
                    :value="group"
                  >
                    {{ group }}
                  </option>
                </select>
              </label>
              <DashboardMetricInfo topic="individual" />
            </div>
            <div
              v-if="visibleStudents.length"
              class="student-table-region"
            >
              <div class="student-table-scroll">
                <table class="student-table">
                  <thead>
                    <tr>
                      <th>{{ $t('deliveries.detail.dashboard.studentColumns.student') }}</th>
                      <th>{{ $t('deliveries.detail.dashboard.studentColumns.average') }}</th>
                      <th>{{ $t('deliveries.detail.dashboard.studentColumns.pending') }}</th>
                      <th>{{ $t('deliveries.detail.dashboard.studentColumns.weeklyActivity') }}</th>
                      <th>{{ $t('deliveries.detail.dashboard.studentColumns.socialParticipation') }}</th>
                      <th>
                        <span class="sr-only">
                          {{ $t('deliveries.detail.dashboard.studentColumns.actions') }}
                        </span>
                      </th>
                    </tr>
                  </thead>
                  <tbody>
                    <tr
                      v-for="student in displayedStudents"
                      :key="student.id"
                    >
                      <td>
                        <span class="student-identity">
                          <span class="student-avatar">{{ initials(student) }}</span>
                          <span>
                            <strong>{{ student.name }}</strong>
                            <small v-if="student.email">{{ student.email }}</small>
                            <small v-if="student.groupName">
                              {{ $t('deliveries.detail.dashboard.studentColumns.group') }}:
                              {{ student.groupName }}
                            </small>
                          </span>
                        </span>
                      </td>
                      <td :class="{ 'is-missing': student.averageGrade === null }">
                        {{ formatDecimal(student.averageGrade) }}
                      </td>
                      <td :class="{ 'is-missing': student.pendingActivities === null }">
                        {{ formatInteger(student.pendingActivities) }}
                      </td>
                      <td :class="{ 'is-missing': weeklyActivity(student) === null }">
                        {{ formatInteger(weeklyActivity(student)) }}
                      </td>
                      <td :class="{ 'is-missing': socialParticipation(student) === null }">
                        {{ formatInteger(socialParticipation(student)) }}
                      </td>
                      <td>
                        <button
                          class="student-detail-button"
                          type="button"
                          :aria-label="
                            $t('deliveries.detail.dashboard.openStudentLabel', { name: student.name })
                          "
                          @click="openStudent(student)"
                        >
                          {{ $t('deliveries.detail.dashboard.openStudent') }}
                          <span
                            class="material-symbols-rounded"
                            aria-hidden="true"
                          >
                            arrow_forward
                          </span>
                        </button>
                      </td>
                    </tr>
                  </tbody>
                </table>
              </div>
              <footer
                v-if="visibleStudents.length > STUDENT_TABLE_PAGE_SIZE"
                class="student-table-controls"
              >
                <span>
                  {{
                    $t('deliveries.detail.dashboard.studentListStatus', {
                      shown: displayedStudents.length,
                      total: visibleStudents.length,
                    })
                  }}
                </span>
                <div>
                  <button
                    v-if="remainingStudentCount"
                    class="secondary-btn"
                    type="button"
                    @click="showMoreStudents"
                  >
                    {{ $t('deliveries.detail.dashboard.showMoreStudents', { count: nextStudentCount }) }}
                  </button>
                  <button
                    v-if="visibleStudentCount > STUDENT_TABLE_PAGE_SIZE"
                    type="button"
                    @click="showFewerStudents"
                  >
                    {{ $t('deliveries.detail.dashboard.showFewerStudents') }}
                  </button>
                </div>
              </footer>
            </div>

            <div
              v-else
              class="dashboard-empty student-empty"
            >
              <span
                class="material-symbols-rounded"
                aria-hidden="true"
              >
                group_off
              </span>
              <h3>{{ $t('deliveries.detail.dashboard.noStudentsTitle') }}</h3>
              <p>{{ $t('deliveries.detail.dashboard.noStudentsText') }}</p>
            </div>
            <DashboardTeacherNoticing
              :development-id="developmentId"
              :questions="[
                $t('deliveries.detail.dashboard.noticing.studentsFirst'),
                $t('deliveries.detail.dashboard.noticing.studentsSecond'),
              ]"
            />
          </section>
        </template>
      </template>
    </div>

    <AppDialog
      :open="detailKind !== null"
      size="wide"
      :title="detailTitle"
      :description="detailExplanation"
      @close="detailKind = null"
    >
      <div class="dashboard-table-scroll">
        <table class="dashboard-detail-table">
          <thead>
            <tr>
              <th>{{ $t('deliveries.detail.dashboard.studentFile') }}</th>
              <th>{{ detailGradeLabel }}</th>
              <th v-if="isActivityDetail">{{ $t('deliveries.detail.dashboard.details.status') }}</th>
              <th>{{ $t('deliveries.detail.dashboard.metrics.weeklyParticipation') }}</th>
              <th>{{ $t('deliveries.detail.dashboard.lastActivityTitle') }}</th>
              <th />
            </tr>
          </thead>
          <tbody>
            <tr
              v-for="student in detailStudents"
              :key="student.id"
            >
              <td>
                <strong>{{ student.name }}</strong>
                <small>{{ student.groupName }}</small>
                <small
                  v-for="pending in pendingForStudent(student.id)"
                  :key="pending.activity"
                >
                  {{ pending.activity }} · {{ formatDate(pending.submittedAt) }}
                </small>
              </td>
              <td>{{ formatDecimal(detailGrade(student)) }}</td>
              <td v-if="isActivityDetail">{{ detailStatus(student) }}</td>
              <td>{{ formatInteger(weeklyActivity(student)) }}</td>
              <td>
                <span>{{ eventLabel(student.lastActivity?.label) }}</span>
                <small>{{ formatDate(student.lastActivity?.occurredAt || null) }}</small>
              </td>
              <td>
                <button
                  class="secondary-btn compact"
                  type="button"
                  @click="openStudent(student)"
                >
                  {{ $t('deliveries.detail.dashboard.openStudent') }}
                </button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <p
        v-if="!detailStudents.length"
        class="field-hint"
      >
        {{ $t('deliveries.detail.dashboard.details.empty') }}
      </p>
    </AppDialog>
    <DashboardStudentFile
      :student="selectedStudent"
      :development-id="developmentId"
      :from="from"
      :to="to"
      @close="closeStudent"
    />
  </div>
</template>

<style scoped>
.dashboard-shell,
.dashboard-content {
  display: grid;
  gap: 18px;
  width: 100%;
  grid-template-columns: minmax(0, 1fr);
  min-width: 0;
}

.moodle-connection {
  align-items: center;
  border-color: color-mix(in srgb, var(--brand-primary) 22%, transparent);
  grid-template-columns: minmax(240px, 1.2fr) minmax(340px, 1fr) auto;
}

.moodle-connection.is-connected {
  border-color: color-mix(in srgb, var(--success) 30%, transparent);
  background: linear-gradient(135deg, var(--panel), color-mix(in srgb, var(--success) 4%, transparent));
}

.moodle-connection.is-disconnected {
  grid-template-columns: minmax(0, 1fr) auto;
}

.moodle-connection-main {
  display: flex;
  min-width: 0;
  align-items: flex-start;
  gap: 14px;
}

.moodle-connection-main h2 {
  margin: 3px 0 5px;
  font-size: 1.25rem;
  letter-spacing: -0.025em;
}

.moodle-connection-main p {
  max-width: 650px;
  margin: 7px 0 0;
  color: var(--muted);
  font-size: 0.87rem;
  line-height: 1.45;
}

.moodle-connection-icon {
  display: grid;
  width: 50px;
  height: 50px;
  flex: 0 0 auto;
  border-radius: 16px;
  background: color-mix(in srgb, var(--brand-primary) 11%, transparent);
  color: var(--brand-primary);
  font-size: 27px;
  place-items: center;
}

.is-connected .moodle-connection-icon {
  background: color-mix(in srgb, var(--success) 12%, transparent);
  color: var(--success);
}

.moodle-status {
  display: inline-flex;
  min-height: 25px;
  align-items: center;
  padding: 0 9px;
  border-radius: 999px;
  background: color-mix(in srgb, var(--muted) 11%, transparent);
  color: var(--muted);
  font-size: 0.69rem;
  font-weight: 900;
}

.moodle-status.is-connected {
  background: color-mix(in srgb, var(--success) 12%, transparent);
  color: var(--success);
}

.moodle-details {
  display: grid;
  min-width: 0;
  gap: 10px 16px;
  margin: 0;
  grid-template-columns: repeat(2, minmax(0, 1fr));
}

.moodle-details > div {
  min-width: 0;
}

.moodle-details dt {
  color: var(--muted);
  font-size: 0.69rem;
  font-weight: 850;
  letter-spacing: 0.04em;
  text-transform: uppercase;
}

.moodle-details dd {
  overflow-wrap: anywhere;
  margin: 3px 0 0;
  color: var(--text);
  font-size: 0.82rem;
  font-weight: 850;
}

.moodle-details dd small {
  display: block;
  margin-top: 2px;
  color: var(--muted);
  font-size: 0.7rem;
  font-weight: 700;
}

.moodle-details a {
  display: inline-flex;
  max-width: 100%;
  align-items: center;
  gap: 4px;
  color: var(--brand-primary);
  text-decoration: none;
}

.moodle-details a:hover {
  text-decoration: underline;
}

.moodle-details a > span {
  flex: 0 0 auto;
  font-size: 15px;
}

.moodle-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 8px;
  flex-wrap: wrap;
}

.moodle-actions .primary-btn,
.moodle-actions .secondary-btn {
  min-height: 40px;
  padding: 0 13px;
  white-space: nowrap;
}

.moodle-actions .material-symbols-rounded {
  font-size: 19px;
}

.dashboard-state {
  min-height: 360px;
  align-content: center;
  justify-items: center;
  text-align: center;
}

.dashboard-state p,
.dashboard-state h2 {
  max-width: 560px;
  margin: 0;
}

.dashboard-error > .material-symbols-rounded {
  color: var(--danger);
  font-size: 3rem;
}

.dashboard-error p {
  color: var(--muted);
}

.dashboard-heading > div {
  width: 100%;
}

.dashboard-heading,
.dashboard-section-heading {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 20px;
}

.dashboard-heading h2,
.dashboard-section-heading h2 {
  margin: 4px 0 5px;
  font-size: clamp(1.45rem, 2vw, 1.85rem);
  letter-spacing: -0.035em;
}

.dashboard-heading p,
.dashboard-section-heading p {
  width: 100%;
  margin: 0;
  color: var(--muted);
  line-height: 1.5;
}

.dashboard-availability {
  display: flex;
  align-items: flex-start;
  gap: 11px;
  padding: 14px 16px;
  border: 1px solid color-mix(in srgb, var(--warning) 28%, transparent);
  border-radius: 16px;
  background: color-mix(in srgb, var(--warning) 8%, transparent);
  color: var(--text);
}

.dashboard-availability.is-complete {
  border-color: color-mix(in srgb, var(--success) 24%, transparent);
  background: color-mix(in srgb, var(--success) 8%, transparent);
  color: var(--text);
}

.dashboard-availability.is-none {
  border-color: var(--line);
  background: var(--bg-secondary);
  color: var(--muted);
}

.dashboard-availability > span {
  margin-top: 1px;
  flex: 0 0 24px;
}

.dashboard-availability strong {
  display: block;
  color: currentcolor;
}

.dashboard-availability p {
  margin: 2px 0 0;
  color: var(--muted);
  font-size: 0.88rem;
  line-height: 1.45;
}

.dashboard-kpis {
  display: grid;
  gap: 12px;
  grid-template-columns: repeat(3, minmax(0, 1fr));
}

.dashboard-kpi {
  position: relative;
  display: grid;
  align-content: space-between;
  gap: 12px;
  min-width: 0;
  padding: 16px;
  border: 1px solid var(--line-soft);
  border-radius: 16px;
  background: var(--bg-secondary);
  grid-template-columns: minmax(0, 1fr);
}

.dashboard-kpi-main {
  display: flex;
  width: 100%;
  min-width: 0;
  align-items: flex-start;
  gap: 12px;
  padding: 0 24px 0 0;
  text-align: left;
}

.dashboard-kpi-main:hover {
  color: var(--brand-primary);
}

.dashboard-kpi-icon {
  display: grid;
  width: 38px;
  height: 38px;
  flex: 0 0 38px;
  border-radius: 12px;
  background: color-mix(in srgb, var(--brand-primary) 11%, transparent);
  color: var(--brand-primary);
  place-items: center;
}

.dashboard-kpi-copy {
  display: grid;
  min-width: 0;
  gap: 4px;
}

.dashboard-kpi-copy strong {
  font-size: 1.6rem;
  line-height: 1.2;
  font-weight: 900;
}

.dashboard-kpi-copy > span {
  font-size: 0.83rem;
  font-weight: 800;
  line-height: 1.4;
  overflow-wrap: anywhere;
}

.dashboard-kpi-copy small {
  color: var(--muted);
  font-size: 0.72rem;
  line-height: 1.5;
}

.indicator-info {
  position: absolute;
  top: 8px;
  right: 8px;
}

.dashboard-kpi-footer {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 8px;
}

.dashboard-alert-details {
  display: grid;
  gap: 14px;
  padding: 16px;
  border: 1px solid var(--line);
  border-radius: 17px;
  background: var(--bg-secondary);
  grid-template-columns: minmax(0, 1fr);
  min-width: 0;
}

.dashboard-alert-details > header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 14px;
}

.dashboard-alert-details h3,
.dashboard-alert-details p {
  margin: 0;
}

.dashboard-alert-details h3 {
  font-size: 0.95rem;
}

.dashboard-alert-details p {
  margin-top: 3px;
  color: var(--muted);
  font-size: 0.76rem;
  line-height: 1.4;
}

.dashboard-alert-grid {
  display: grid;
  gap: 10px;
  grid-template-columns: repeat(3, minmax(0, 1fr));
}

.dashboard-alert-grid article {
  position: relative;
  display: grid;
  align-content: start;
  gap: 6px;
  padding: 16px;
  border: 1px solid var(--line-soft);
  border-radius: 14px;
  background: var(--panel);
  grid-template-columns: minmax(0, 1fr);
  min-width: 0;
}

.dashboard-alert-grid article > span:not(.metric-info) {
  color: var(--muted);
  font-size: 0.78rem;
  line-height: 1.5;
}

.dashboard-alert-grid small {
  color: var(--muted);
  font-size: 0.7rem;
  font-weight: 800;
  line-height: 1.3;
}

.dashboard-alert-grid strong {
  padding-right: 24px;
  color: var(--text);
  font-size: 0.83rem;
  line-height: 1.4;
}

.dashboard-section {
  gap: 20px;
}

.is-missing {
  color: var(--muted) !important;
  font-size: 0.82rem !important;
  font-style: italic;
  font-weight: 700 !important;
}

.progress-insights {
  display: grid;
  align-items: stretch;
  gap: 18px;
  grid-template-columns: minmax(0, 1fr);
  min-width: 0;
}

.progress-card {
  display: grid;
  align-content: start;
  gap: 20px;
  grid-template-columns: minmax(0, 1fr);
  min-width: 0;
}

.pace-summary {
  display: grid;
  gap: 10px;
  grid-template-columns: repeat(2, minmax(0, 1fr));
}

.pace-stat {
  display: flex;
  min-height: 104px;
  align-items: center;
  gap: 12px;
  padding: 15px;
  border: 1px solid var(--line-soft);
  border-radius: 17px;
  background: var(--bg-secondary);
}

.pace-stat > span {
  display: grid;
  width: 42px;
  height: 42px;
  flex: 0 0 auto;
  border-radius: 13px;
  place-items: center;
}

.pace-stat > div {
  display: grid;
  gap: 2px;
}

.pace-stat strong {
  color: var(--text);
  font-size: 1.55rem;
  letter-spacing: -0.035em;
}

.pace-stat small {
  color: var(--muted);
  font-size: 0.72rem;
  font-weight: 800;
  line-height: 1.3;
}

.pace-stat.is-on-track > span {
  background: color-mix(in srgb, var(--success) 12%, transparent);
  color: var(--success);
}

.pace-stat.is-delayed > span {
  background: color-mix(in srgb, var(--warning) 13%, transparent);
  color: var(--warning);
}

.ranking-block {
  display: grid;
  gap: 11px;
  grid-template-columns: minmax(0, 1fr);
  min-width: 0;
}

.ranking-block h3 {
  margin: 0;
  font-size: 0.88rem;
}

.activity-ranking {
  display: grid;
  gap: 8px;
  padding: 0;
  margin: 0;
  list-style: none;
  grid-template-columns: minmax(0, 1fr);
  min-width: 0;
}

.activity-ranking li {
  display: grid;
  min-width: 0;
  align-items: center;
  gap: 12px;
  padding: 12px 13px;
  border: 1px solid var(--line-soft);
  border-radius: 14px;
  background: var(--bg-secondary);
  grid-template-columns: minmax(0, 1fr) minmax(105px, 0.45fr);
}

.ranking-label {
  display: grid;
  min-width: 0;
  gap: 3px;
}

.ranking-label strong {
  overflow: hidden;
  color: var(--text);
  font-size: 0.8rem;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ranking-label small {
  color: var(--muted);
  font-size: 0.68rem;
  line-height: 1.35;
}

.ranking-value {
  display: grid;
  min-width: 0;
  gap: 6px;
}

.ranking-value > strong {
  color: var(--text);
  font-size: 0.75rem;
  text-align: right;
}

.ranking-track {
  height: 8px;
  overflow: hidden;
  border-radius: 999px;
  background: color-mix(in srgb, var(--muted) 10%, transparent);
}

.ranking-track span {
  display: block;
  height: 100%;
  border-radius: inherit;
}

.delay-track span {
  background: linear-gradient(90deg, var(--chart-warning), var(--chart-contrast));
}

.grade-track span {
  background: linear-gradient(90deg, var(--chart-contrast), var(--chart-warning));
}

.grade-ranking {
  align-content: start;
}

.grade-ranking li {
  grid-template-columns: 32px minmax(0, 1fr) minmax(105px, 0.4fr);
}

.ranking-position {
  display: grid;
  width: 30px;
  height: 30px;
  border-radius: 10px;
  background: color-mix(in srgb, var(--danger) 10%, transparent);
  color: var(--danger);
  font-size: 0.75rem;
  font-weight: 950;
  place-items: center;
}

.insight-empty {
  padding: 15px;
  border: 1px dashed var(--line);
  border-radius: 14px;
  background: var(--bg-secondary);
  color: var(--muted);
  font-size: 0.78rem;
  line-height: 1.45;
  text-align: center;
}

.insight-empty.compact {
  padding: 12px;
}

.grades-empty {
  display: grid;
  min-height: 245px;
  align-content: center;
  justify-items: center;
  gap: 8px;
}

.grades-empty > span {
  color: var(--brand-primary);
  font-size: 2.3rem;
}

.evaluation-details {
  display: grid;
  gap: 18px;
  padding-top: 18px;
  border-top: 1px solid var(--line-soft);
  grid-template-columns: minmax(0, 1fr);
  min-width: 0;
}

.dashboard-analytics {
  display: grid;
  align-items: stretch;
  gap: 18px;
  grid-template-columns: repeat(2, minmax(0, 1fr));
}

.analytics-heading {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
}

.analytics-heading h2 {
  margin: 4px 0 5px;
  font-size: 1.3rem;
  letter-spacing: -0.025em;
}

.analytics-heading p {
  max-width: 610px;
  margin: 0;
  color: var(--muted);
  font-size: 0.86rem;
  line-height: 1.5;
}

.question-heading {
  align-items: flex-end;
}

.activity-picker {
  display: grid;
  min-width: min(270px, 100%);
  gap: 6px;
  color: var(--muted);
  font-size: 0.72rem;
  font-weight: 850;
}

.activity-picker select {
  min-height: 42px;
  padding: 0 34px 0 12px;
  border: 1px solid var(--line);
  border-radius: 12px;
  outline: 0;
  background: var(--control);
  color: var(--text);
  cursor: pointer;
  font: inherit;
}

.activity-picker select:focus {
  border-color: var(--brand-primary);
  box-shadow: 0 0 0 3px color-mix(in srgb, var(--brand-primary) 10%, transparent);
}

.question-chart {
  display: grid;
  gap: 15px;
  grid-template-columns: minmax(0, 1fr);
  min-width: 0;
}

.question-summary {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 11px 13px;
  border-radius: 13px;
  background: var(--bg-secondary);
}

.question-summary strong {
  font-size: 0.84rem;
}

.question-summary span {
  color: var(--muted);
  font-size: 0.72rem;
  font-weight: 750;
  text-align: right;
}

.dashboard-empty {
  display: grid;
  min-height: 260px;
  align-content: center;
  justify-items: center;
  gap: 7px;
  padding: 28px;
  border: 1px dashed var(--line);
  border-radius: 18px;
  background: var(--bg-secondary);
  text-align: center;
}

.dashboard-empty > span {
  color: var(--brand-primary);
  font-size: 2.8rem;
}

.dashboard-empty h3,
.dashboard-empty p {
  max-width: 590px;
  margin: 0;
}

.dashboard-empty p,
.dashboard-empty small {
  color: var(--muted);
  line-height: 1.5;
}

.compact-empty {
  min-height: 210px;
}

.student-table-region {
  display: grid;
  gap: 12px;
  grid-template-columns: minmax(0, 1fr);
  min-width: 0;
}

.student-table-scroll {
  position: relative;
  overflow-x: auto;
  border: 1px solid var(--line-soft);
  border-radius: 18px;
  width: 100%;
  max-width: 100%;
  min-width: 0;
  -webkit-overflow-scrolling: touch;
}

.student-table {
  width: 100%;
  min-width: 720px;
  border-collapse: collapse;
}

.student-table th {
  padding: 12px 14px;
  background: color-mix(in srgb, var(--brand-primary) 5%, transparent);
  color: var(--muted);
  font-size: 0.68rem;
  font-weight: 900;
  letter-spacing: 0.07em;
  text-align: left;
  text-transform: uppercase;
}

.student-table td {
  padding: 14px;
  border-top: 1px solid var(--line-soft);
  color: var(--muted);
  font-size: 0.82rem;
  vertical-align: middle;
}

.student-table tbody tr:hover {
  background: color-mix(in srgb, var(--brand-primary) 3.5%, transparent);
}

.student-table td > strong,
.student-table td > small {
  display: block;
}

.student-table td > strong {
  color: var(--text);
}

.student-table td > small {
  margin-top: 3px;
}

.student-identity {
  display: flex;
  min-width: 210px;
  align-items: center;
  gap: 10px;
}

.student-identity > span:last-child,
.student-identity strong,
.student-identity small {
  display: block;
}

.student-identity strong {
  color: var(--text);
}

.student-avatar {
  display: grid;
  width: 38px;
  height: 38px;
  flex: 0 0 auto;
  border-radius: 12px;
  background: linear-gradient(
    135deg,
    color-mix(in srgb, var(--brand-primary) 18%, transparent),
    color-mix(in srgb, var(--accent) 15%, transparent)
  );
  color: var(--brand-primary);
  font-size: 0.72rem;
  font-weight: 900;
  place-items: center;
}

.student-avatar.large {
  width: 48px;
  height: 48px;
  border-radius: 15px;
  font-size: 0.85rem;
}

.student-detail-button {
  display: inline-flex;
  min-height: 34px;
  align-items: center;
  gap: 4px;
  padding: 0 9px;
  border-radius: 10px;
  color: var(--brand-primary);
  font-size: 0.76rem;
  font-weight: 900;
  white-space: nowrap;
}

.student-detail-button:hover {
  background: color-mix(in srgb, var(--brand-primary) 9%, transparent);
}

.student-detail-button > span {
  font-size: 17px;
}

.student-table-controls {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.student-table-controls > span {
  color: var(--muted);
  font-size: 0.75rem;
  font-weight: 800;
}

.student-table-controls > div {
  display: flex;
  align-items: center;
  gap: 7px;
}

.student-table-controls button:not(.secondary-btn) {
  min-height: 34px;
  padding: 0 10px;
  border-radius: 10px;
  color: var(--brand-primary);
  font-size: 0.75rem;
  font-weight: 900;
}

.student-table-controls button:not(.secondary-btn):hover {
  background: color-mix(in srgb, var(--brand-primary) 9%, transparent);
}

.student-empty small {
  max-width: 560px;
  padding: 8px 11px;
  border-radius: 10px;
  background: color-mix(in srgb, var(--brand-primary) 8%, transparent);
  color: var(--brand-primary);
  font-weight: 800;
}

.sr-only {
  position: absolute;
  width: 1px;
  height: 1px;
  overflow: hidden;
  padding: 0;
  margin: -1px;
  clip-path: inset(50%);
  white-space: nowrap;
  border: 0;
}

@media (width <= 900px) {
  .moodle-connection,
  .moodle-connection.is-disconnected {
    align-items: start;
    grid-template-columns: 1fr;
  }

  .moodle-actions {
    justify-content: flex-start;
  }

  .dashboard-kpis {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .dashboard-alert-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .dashboard-analytics {
    grid-template-columns: 1fr;
  }
}

@media (width <= 680px) {
  .dashboard-heading > div {
    width: 100%;
  }

  .dashboard-heading,
  .dashboard-section-heading {
    align-items: stretch;
    flex-direction: column;
  }

  .question-heading {
    align-items: stretch;
    flex-direction: column;
  }

  .activity-picker {
    width: 100%;
  }

  .pace-summary {
    grid-template-columns: 1fr;
  }

  .student-table-controls {
    align-items: flex-start;
    flex-direction: column;
  }
}

@media (width <= 480px) {
  .dashboard-kpis {
    grid-template-columns: 1fr;
  }

  .dashboard-alert-grid {
    grid-template-columns: 1fr;
  }

  .dashboard-availability {
    align-items: flex-start;
  }

  .moodle-connection-main {
    flex-direction: column;
  }

  .moodle-details {
    grid-template-columns: 1fr;
  }

  .moodle-actions > button {
    width: 100%;
    justify-content: center;
  }

  .activity-ranking li,
  .grade-ranking li {
    align-items: start;
    grid-template-columns: 1fr;
  }

  .ranking-value > strong {
    text-align: left;
  }
}

.analytics-card {
  grid-template-columns: minmax(0, 1fr);
  min-width: 0;
}

@media (width <= 900px) {
  .moodle-connection,
  .moodle-connection.is-disconnected {
    grid-template-columns: minmax(0, 1fr);
  }

  .dashboard-analytics {
    grid-template-columns: minmax(0, 1fr);
  }
}

@media (width <= 680px) {
  .pace-summary {
    grid-template-columns: minmax(0, 1fr);
  }
}

@media (width <= 480px) {
  .dashboard-kpis {
    grid-template-columns: minmax(0, 1fr);
  }

  .dashboard-alert-grid {
    grid-template-columns: minmax(0, 1fr);
  }

  .moodle-details {
    grid-template-columns: minmax(0, 1fr);
  }

  .activity-ranking li,
  .grade-ranking li {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>

import type { MaybeRefOrGetter } from 'vue'

import type { DashboardEngagement, DevelopmentDashboard } from '~/types/development'
import { apiErrorCode } from '~/utils/api-error'

interface DashboardOptions {
  developmentId: MaybeRefOrGetter<string>
  period: MaybeRefOrGetter<{ from: string; to: string }>
}

export function useDevelopmentDashboard(options: DashboardOptions) {
  const api = useApi()
  const { t, te } = useI18n()
  const dashboard = ref<DevelopmentDashboard | null>(null)
  const loading = ref(true)
  const errorMessage = ref('')
  let loadVersion = 0

  async function loadDashboard(): Promise<void> {
    const version = ++loadVersion
    const developmentId = toValue(options.developmentId)
    const period = toValue(options.period)
    const query = new URLSearchParams()
    if (period.from) {
      query.set('from', period.from)
    }
    if (period.to) {
      query.set('to', period.to)
    }
    loading.value = true
    errorMessage.value = ''
    try {
      const loaded = await api.request<DevelopmentDashboard>(
        `/teacher/developments/${developmentId}/dashboard?${query}`,
      )
      if (version !== loadVersion) {
        return
      }
      const engagement = loaded.engagement || emptyEngagement()
      dashboard.value = {
        ...loaded,
        findings: loaded.findings || [],
        activitySummaries: loaded.activitySummaries || [],
        activityQuestions: loaded.activityQuestions || [],
        engagement: {
          ...engagement,
          decliningStudentNames: engagement.decliningStudentNames || [],
          inactiveStudentNames: engagement.inactiveStudentNames || [],
          pendingEvaluationDetails: engagement.pendingEvaluationDetails || [],
        },
      }
    } catch (error) {
      if (version !== loadVersion) {
        return
      }
      const key = `errors.${apiErrorCode(error)}`
      if (te(key)) {
        errorMessage.value = t(key)
      } else {
        errorMessage.value = t('errors.generic')
      }
    } finally {
      if (version === loadVersion) {
        loading.value = false
      }
    }
  }

  watch(() => toValue(options.developmentId), loadDashboard)
  onScopeDispose(() => {
    loadVersion++
  })

  return { dashboard, loading, errorMessage, loadDashboard }
}

function emptyEngagement(): DashboardEngagement {
  return {
    participationImported: false,
    teachingImported: false,
    weekly: [],
    weeklyParticipationByType: [],
    activeStudents: null,
    activeStudentsPercentage: null,
    decliningStudents: null,
    decliningStudentNames: [],
    inactiveStudents: null,
    inactiveStudentNames: [],
    inactivityWindowDays: 7,
    irregularAttendanceStudents: null,
    isolatedStudents: null,
    topParticipationShare: null,
    socialParticipation: [],
    resubmissions: [],
    consultations: [],
    pendingEvaluationDetails: [],
    averageResponseHours: null,
    pendingEvaluations: null,
  }
}

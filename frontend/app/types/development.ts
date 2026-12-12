import type { AcademicAccessRole } from '~/types/collaboration'
import type { PlanningRevision } from '~/types/planning'
import type { PublicationStatus } from '~/types/program'
import type { SemanticResourceSubmission } from '~/types/semantic'

export type DevelopmentStatus = 'DRAFT' | 'ACTIVE' | 'ARCHIVED'

export interface DevelopmentSummary {
  id: string
  name: string
  status: DevelopmentStatus
  accessRole: AcademicAccessRole
  planningId: string
  planningName: string | null
  planningAccessRole: AcademicAccessRole | null
  initialRevisionId: string | null
  initialRevisionNumber: number | null
  currentRevisionId: string | null
  currentRevisionNumber: number | null
  currentRevisionName: string | null
  updatedAt: string
}

export interface DevelopmentPage {
  items: DevelopmentSummary[]
  page: number
  size: number
  totalItems: number
  totalPages: number
}

export interface LogbookEntry {
  id: string
  date: string
  description: string
  author: {
    firstName: string | null
    lastName: string | null
    email: string | null
  }
  editable: boolean
}

export interface Development {
  id: string
  name: string
  status: DevelopmentStatus
  ownerEmail: string
  accessRole: AcademicAccessRole
  planningId: string
  planningName: string | null
  planningStatus: PublicationStatus
  planningAccessRole: AcademicAccessRole | null
  programId: string
  programName: string | null
  programAccessRole: AcademicAccessRole | null
  initialRevision: PlanningRevision | null
  currentRevision: PlanningRevision | null
  revisionHistory: PlanningRevision[]
  logbook: LogbookEntry[]
  formVersionId: number
  root: SemanticResourceSubmission
  createdAt: string
  updatedAt: string
  activatedAt: string | null
}

export interface PlanningRevisionTemplate {
  expectedRevisionId: string | null
  formVersionId: number
  root: SemanticResourceSubmission
}

export type DashboardDataAvailability = 'NONE' | 'PARTIAL' | 'COMPLETE'

export type MoodleConnectionStatus = 'DISCONNECTED' | 'CONNECTED'
export type MoodleImportDatasetType = 'GRADEBOOK' | 'ACTIVITY_GRADES' | 'LOGS' | 'BACKUP'

export interface MoodleConnection {
  manualImportsAllowed: boolean
  maxBackupBytes: number | null
  status: MoodleConnectionStatus
  baseUrl: string | null
  courseId: number | null
  courseName: string | null
  lastImportedAt: string | null
  configuredBy: string | null
}

export interface MoodleFileConfigurationRequest {
  baseUrl: string
  courseName: string
  confirmReuse: boolean
}

export interface MoodleImportWarning {
  code: string
  row: number | null
  message: string
}

export interface MoodleImportBatch {
  batchId: number
  datasetType: MoodleImportDatasetType
  fileName: string
  activityName: string | null
  importedAt: string
  importedBy: string
  rowCount: number
  warnings: MoodleImportWarning[]
}

export interface DashboardGeneralIndicators {
  studentCount: number | null
  plannedStudentCount: number | null
  activityCount: number | null
  evaluationCount: number | null
  averageGrade: number | null
  studentsWithoutSubmissions: number | null
  lowPerformanceStudents: number | null
  openAlertCount: number | null
}

export type DashboardFindingType =
  | 'STUDENTS_WITHOUT_SUBMISSIONS'
  | 'DECLINING_ACTIVITY'
  | 'NO_RECENT_ACTIVITY'
  | 'LOW_STUDENT_PERFORMANCE'
  | 'NO_SOCIAL_PARTICIPATION'
  | 'ACTIVITY_PENDING_SUBMISSIONS'
  | 'ACTIVITY_LOW_AVERAGE'
  | 'MODULE_LOW_AVERAGE'
  | 'MODULE_WITHOUT_PARTICIPATION'
  | 'MODULE_INSUFFICIENT_DATA'
  | 'PENDING_EVALUATIONS'

export interface DashboardFinding {
  id: string
  type: DashboardFindingType
  scope: 'DEVELOPMENT' | 'ACTIVITY' | 'MODULE'
  subjectId: string | null
  subjectLabel: string | null
  affectedStudents: number | null
  measuredValue: number | null
  threshold: number | null
  periodDays: number | null
}

export type DashboardInterventionPriority = 'HIGH' | 'MEDIUM' | 'LOW'
export type DashboardInterventionStatus = 'AVAILABLE' | 'NO_FINDINGS' | 'INSUFFICIENT_DATA'

export interface DashboardInterventionSuggestion {
  recommendedAction: string
  evidenceIds: string[]
  title: string
  situation: string
  rationale: string
  priority: DashboardInterventionPriority
}

export interface DashboardInterventionSuggestions {
  status: DashboardInterventionStatus
  partialContext: boolean
  suggestions: DashboardInterventionSuggestion[]
  generatedAt: string | null
}

export interface DashboardModuleIndicators {
  id: string
  name: string | null
  plannedActivities: number | null
  plannedEvaluations: number | null
  averageGrade: number | null
  pendingSubmissions: number | null
  associatedResources: number | null
  resourceNames: string[]
  registeredParticipation: number | null
}

export interface DashboardStudentActivity {
  label: string
  occurredAt: string
}

export interface DashboardStudentWeeklyActivity {
  weekStart: string
  activityCount: number
  participationCount: number
  socialCount: number
}

export interface DashboardStudent {
  id: string
  name: string
  email: string | null
  groupName: string | null
  deliveredActivities: number | null
  pendingActivities: number | null
  averageGrade: number | null
  lastActivity: DashboardStudentActivity | null
  weeklyActivity: DashboardStudentWeeklyActivity[]
  teacherObservations: string | null
  activities: DashboardStudentEvaluation[]
}

export interface DashboardQuestionPerformance {
  label: string
  text?: string | null
  averageScore: number
  maximumScore: number
  averagePercentage: number
  gradedResponses: number
}

export interface DashboardActivityQuestions {
  id: string
  name: string
  type: string
  participantCount: number
  questions: DashboardQuestionPerformance[]
}

export interface DashboardActivitySummary {
  id: string
  name: string
  type: string
  deliveredStudents: number
  pendingStudents: number
  averageGrade: number | null
  gradeStandardDeviation: number | null
  gradedStudents: number
  overdueStudents: number
  opensAt: string | null
  dueAt: string | null
  visible: boolean | null
  restricted: boolean | null
}

export interface DashboardWeeklyEngagement {
  weekStart: string
  attendanceStudents: number
  attendancePercentage: number | null
  activeStudents: number
  activePercentage: number | null
  participationActions: number
  teachingActions: number
  announcements: number
}

export interface DashboardWeeklyEventCount {
  weekStart: string
  eventType: string
  count: number
  activities: Record<string, number>
}

export interface DashboardStudentParticipation {
  studentName: string
  interventions: number
  sharePercentage: number | null
}

export interface DashboardActivityInsight {
  activityName: string
  count: number
  total: number
  percentage: number | null
}

export interface DashboardEngagement {
  participationImported: boolean
  teachingImported: boolean
  weekly: DashboardWeeklyEngagement[]
  weeklyParticipationByType: DashboardWeeklyEventCount[]
  activeStudents: number | null
  activeStudentsPercentage: number | null
  decliningStudents: number | null
  decliningStudentNames: string[]
  inactiveStudents: number | null
  inactiveStudentNames: string[]
  inactivityWindowDays: number
  irregularAttendanceStudents: number | null
  isolatedStudents: number | null
  topParticipationShare: number | null
  socialParticipation: DashboardStudentParticipation[]
  resubmissions: DashboardActivityInsight[]
  consultations: DashboardActivityInsight[]
  averageResponseHours: number | null
  pendingEvaluations: number | null
  pendingEvaluationDetails: Array<{
    studentId: string
    studentName: string
    activity: string
    submittedAt: string
  }>
}

export interface DevelopmentDashboard {
  availability: DashboardDataAvailability
  updatedAt: string | null
  moodle: MoodleConnection
  general: DashboardGeneralIndicators
  modules: DashboardModuleIndicators[]
  findings: DashboardFinding[]
  students: DashboardStudent[]
  activitySummaries: DashboardActivitySummary[]
  activityQuestions: DashboardActivityQuestions[]
  engagement: DashboardEngagement
}

export interface DashboardStudentEvaluation {
  activityId: string
  activityName: string
  activityType: string
  status: string | null
  deliveryKnown: boolean
  delivered: boolean
  overdue: boolean
  grade: number | null
  maximumGrade: number | null
  gradePercentage: number | null
  occurredAt: string | null
  opensAt: string | null
  dueAt: string | null
  visible: boolean | null
  restricted: boolean | null
  gradedAt: string | null
  questions: Array<{ label: string; score: number | null; maximum: number | null; percentage: number | null }>
}

export interface DashboardStudentEvent {
  event: string
  activity: string
  context: string | null
  component: string | null
  occurredAt: string
  active: boolean
  participation: boolean
  social: boolean
  sourceFile: string
  sourceRow: number
}

export interface DashboardStudentEventPage {
  items: DashboardStudentEvent[]
  page: number
  size: number
  totalItems: number
  totalPages: number
}

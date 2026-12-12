<script setup lang="ts">
import type { ApiErrorBody } from '~/types/auth'
import type { DashboardInterventionPriority, DashboardInterventionSuggestions } from '~/types/development'

const props = defineProps<{
  developmentId: string
  dashboardUpdatedAt: string | null
}>()

const api = useApi()
const { t, te, locale } = useI18n()
const response = ref<DashboardInterventionSuggestions | null>(null)
const loading = ref(false)
const errorMessage = ref('')

const assistant = useTeacherAssistant()
function consult(suggestion: DashboardInterventionSuggestions['suggestions'][number]): void {
  assistant.startDevelopmentChat(
    props.developmentId,
    t('deliveries.detail.dashboard.interventions.consultPrompt', {
      title: suggestion.title,
      situation: suggestion.situation,
      action: suggestion.recommendedAction,
      rationale: suggestion.rationale,
      priority: suggestion.priority,
      evidence: suggestion.evidenceIds.join(', '),
      date: props.dashboardUpdatedAt || '',
    }),
    t('deliveries.detail.dashboard.interventions.consultLabel', { title: suggestion.title }),
  )
}

async function requestSuggestions(): Promise<void> {
  loading.value = true
  errorMessage.value = ''
  try {
    response.value = await api.request<DashboardInterventionSuggestions>(
      `/teacher/developments/${props.developmentId}/dashboard/intervention-suggestions`,
      { method: 'POST' },
    )
  } catch (error) {
    errorMessage.value = apiError(error)
  } finally {
    loading.value = false
  }
}

function apiError(error: unknown): string {
  const body =
    (error as { data?: ApiErrorBody }).data ||
    (error as { response?: { _data?: ApiErrorBody } }).response?._data
  if (body?.code) {
    const key = `errors.${body.code}`
    if (te(key)) {
      return t(key)
    }
  }
  return t('errors.generic')
}

function priorityLabel(priority: DashboardInterventionPriority): string {
  return t(`deliveries.detail.dashboard.interventions.priorities.${priority}`)
}

function emptyStatusIcon(status: DashboardInterventionSuggestions['status']): string {
  if (status === 'NO_FINDINGS') {
    return 'task_alt'
  }
  return 'data_alert'
}

function emptyStatusTitle(status: DashboardInterventionSuggestions['status']): string {
  if (status === 'NO_FINDINGS') {
    return t('deliveries.detail.dashboard.interventions.noFindingsTitle')
  }
  return t('deliveries.detail.dashboard.interventions.insufficientTitle')
}

function emptyStatusText(status: DashboardInterventionSuggestions['status']): string {
  if (status === 'NO_FINDINGS') {
    return t('deliveries.detail.dashboard.interventions.noFindingsText')
  }
  return t('deliveries.detail.dashboard.interventions.insufficientText')
}

watch(
  () => [props.developmentId, props.dashboardUpdatedAt, locale.value],
  () => {
    response.value = null
    errorMessage.value = ''
  },
)
</script>

<template>
  <section
    class="academic-panel intervention-panel"
    aria-labelledby="dashboard-interventions-title"
  >
    <header class="intervention-heading">
      <span
        class="intervention-heading-icon material-symbols-rounded"
        aria-hidden="true"
      >
        assistant
      </span>
      <div>
        <span class="eyebrow">{{ $t('deliveries.detail.dashboard.interventions.eyebrow') }}</span>
        <h2 id="dashboard-interventions-title">
          {{ $t('deliveries.detail.dashboard.interventions.title') }}
        </h2>
      </div>
      <button
        class="primary-btn"
        type="button"
        :disabled="loading"
        @click="requestSuggestions"
      >
        <span
          v-if="loading"
          class="spinner"
          aria-hidden="true"
        />
        <span
          v-else
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          auto_awesome
        </span>
        <span v-if="response">{{ $t('deliveries.detail.dashboard.interventions.refresh') }}</span>
        <span v-else>{{ $t('deliveries.detail.dashboard.interventions.generate') }}</span>
      </button>
    </header>

    <p class="intervention-safety">
      <span
        class="material-symbols-rounded"
        aria-hidden="true"
      >
        verified_user
      </span>
      {{ $t('deliveries.detail.dashboard.interventions.humanControl') }}
    </p>

    <div
      v-if="errorMessage"
      class="intervention-state is-error"
      role="alert"
    >
      <span
        class="material-symbols-rounded"
        aria-hidden="true"
      >
        error
      </span>
      <div>
        <strong>{{ $t('deliveries.detail.dashboard.interventions.errorTitle') }}</strong>
        <p>{{ errorMessage }}</p>
      </div>
    </div>

    <div
      v-else-if="loading"
      class="intervention-state"
      aria-live="polite"
    >
      <span
        class="spinner brand"
        aria-hidden="true"
      />
      <p>{{ $t('deliveries.detail.dashboard.interventions.loading') }}</p>
    </div>

    <template v-else-if="response">
      <div
        v-if="response.partialContext"
        class="intervention-context-note"
        role="status"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          info
        </span>
        {{ $t('deliveries.detail.dashboard.interventions.partialContext') }}
      </div>

      <div
        v-if="response.status === 'AVAILABLE'"
        class="suggestion-grid"
      >
        <article
          v-for="(suggestion, index) in response.suggestions"
          :key="`${suggestion.title}-${index}`"
          class="suggestion-card"
        >
          <header>
            <span class="suggestion-number">{{ index + 1 }}</span>
            <h3>{{ suggestion.title }}</h3>
            <AppBadge
              class="suggestion-priority"
              :class="`is-${suggestion.priority.toLowerCase()}`"
            >
              {{ priorityLabel(suggestion.priority) }}
            </AppBadge>
          </header>
          <div class="suggestion-detail">
            <strong>{{ $t('deliveries.detail.dashboard.interventions.detectedSituation') }}</strong>
            <p>{{ suggestion.situation }}</p>
          </div>
          <div class="suggestion-detail">
            <strong>{{ $t('deliveries.detail.dashboard.interventions.recommendedAction') }}</strong>
            <p>{{ suggestion.recommendedAction }}</p>
            <small>{{ suggestion.rationale }}</small>
          </div>
          <button
            class="secondary-btn compact"
            type="button"
            @click="consult(suggestion)"
          >
            <span
              class="material-symbols-rounded"
              aria-hidden="true"
            >
              auto_awesome
            </span>
            {{ $t('deliveries.detail.dashboard.interventions.consult') }}
          </button>
        </article>
      </div>

      <div
        v-else
        class="intervention-state is-empty"
        role="status"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          {{ emptyStatusIcon(response.status) }}
        </span>
        <div>
          <strong>{{ emptyStatusTitle(response.status) }}</strong>
          <p>{{ emptyStatusText(response.status) }}</p>
        </div>
      </div>
    </template>

    <div
      v-else
      class="intervention-state is-idle"
    >
      <span
        class="material-symbols-rounded"
        aria-hidden="true"
      >
        lightbulb
      </span>
      <p>{{ $t('deliveries.detail.dashboard.interventions.idleText') }}</p>
    </div>
  </section>
</template>

<style scoped>
.intervention-panel {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  min-width: 0;
  gap: 18px;
  border-color: color-mix(in srgb, var(--brand-primary) 25%, transparent);
  background: linear-gradient(145deg, var(--panel), color-mix(in srgb, var(--brand-primary) 5%, transparent));
}

.intervention-heading {
  display: grid;
  align-items: start;
  gap: 13px;
  grid-template-columns: auto minmax(0, 1fr) auto;
}

.intervention-heading-icon {
  display: grid;
  width: 46px;
  height: 46px;
  border-radius: 15px;
  background: color-mix(in srgb, var(--brand-primary) 12%, transparent);
  color: var(--brand-primary);
  font-size: 25px;
  place-items: center;
}

.intervention-heading h2,
.intervention-heading p {
  margin: 0;
}

.intervention-heading h2 {
  margin-top: 3px;
  font-size: 1.3rem;
  letter-spacing: -0.025em;
}

.intervention-heading p {
  max-width: 760px;
  margin-top: 4px;
  color: var(--muted);
  font-size: 0.84rem;
  line-height: 1.5;
}

.intervention-heading .primary-btn {
  min-height: 42px;
  white-space: nowrap;
}

.intervention-safety {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 11px 13px;
  margin: 0;
  border-radius: 13px;
  background: color-mix(in srgb, var(--success) 8%, transparent);
  color: var(--success);
  font-size: 0.76rem;
  font-weight: 800;
  line-height: 1.4;
}

.intervention-safety > span {
  flex: 0 0 19px;
  width: 19px;
  font-size: 19px;
}

.intervention-context-note {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  padding: 11px 13px;
  border: 1px solid color-mix(in srgb, var(--warning) 22%, transparent);
  border-radius: 13px;
  background: color-mix(in srgb, var(--warning) 7%, transparent);
  color: var(--text);
  font-size: 0.76rem;
  line-height: 1.45;
}

.intervention-context-note > span {
  color: var(--warning);
  font-size: 19px;
}

.intervention-state {
  display: flex;
  min-height: 92px;
  align-items: center;
  justify-content: center;
  gap: 10px;
  padding: 18px;
  border: 1px dashed var(--line);
  border-radius: 16px;
  background: var(--bg-secondary);
  color: var(--muted);
  text-align: left;
}

.intervention-state > div,
.intervention-state > p {
  min-width: 0;
}

.intervention-state p,
.intervention-state strong {
  margin: 0;
}

.intervention-state strong {
  display: block;
  color: var(--text);
}

.intervention-state strong + p {
  margin-top: 3px;
}

.intervention-state > span:not(.spinner) {
  flex: 0 0 28px;
  width: 28px;
  color: var(--brand-primary);
  font-size: 28px;
}

.intervention-state.is-error {
  border-color: color-mix(in srgb, var(--danger) 25%, transparent);
  background: color-mix(in srgb, var(--danger) 5%, transparent);
}

.intervention-state.is-error > span {
  color: var(--danger);
}

.suggestion-grid {
  display: grid;
  gap: 12px;
  grid-template-columns: repeat(2, minmax(0, 1fr));
}

.suggestion-card {
  display: grid;
  align-content: start;
  gap: 14px;
  min-width: 0;
  padding: 16px;
  border: 1px solid var(--line-soft);
  border-radius: 17px;
  background: var(--panel);
}

.suggestion-card > header {
  display: grid;
  align-items: start;
  gap: 10px;
  grid-template-columns: auto minmax(0, 1fr) auto;
}

.suggestion-number {
  display: grid;
  width: 38px;
  height: 38px;
  border-radius: 12px;
  background: color-mix(in srgb, var(--brand-primary) 10%, transparent);
  color: var(--brand-primary);
  font-weight: 900;
  place-items: center;
}

.suggestion-card h3 {
  margin: 0;
  color: var(--text);
  font-size: 0.93rem;
  line-height: 1.35;
}

.suggestion-priority.is-high {
  color: var(--danger);
}

.suggestion-priority.is-medium {
  color: var(--warning);
}

.suggestion-priority.is-low {
  color: var(--success);
}

.suggestion-detail {
  display: grid;
  gap: 3px;
  padding-top: 11px;
  border-top: 1px solid var(--line-soft);
}

.suggestion-detail strong {
  color: var(--text);
  font-size: 0.72rem;
}

.suggestion-detail p,
.suggestion-detail small {
  margin: 0;
  color: var(--muted);
  font-size: 0.78rem;
  line-height: 1.5;
}

@media (width <= 900px) {
  .suggestion-grid {
    grid-template-columns: 1fr;
  }
}

@media (width <= 680px) {
  .intervention-heading {
    grid-template-columns: auto minmax(0, 1fr);
  }

  .intervention-heading .primary-btn {
    grid-column: 1 / -1;
    justify-content: center;
  }

  .suggestion-card > header {
    grid-template-columns: auto minmax(0, 1fr);
  }

  .suggestion-priority {
    grid-column: 2;
    justify-self: start;
  }
}
</style>

<script setup lang="ts">
import type { CompiledFormNode, FormRecommendation } from '~/types/forms'
import type {
  OntologyRecommendation,
  OntologyRecommendationCriterion,
  OntologyRecommendationResponse,
  OntologyRecommendationSemanticValue,
  SemanticResourceSubmission,
} from '~/types/semantic'
import { evaluateSemanticCondition, recommendationMatchesResource } from '~/utils/semantic-form'

const props = defineProps<{
  node: CompiledFormNode
  resource: SemanticResourceSubmission
  recommendation: FormRecommendation
  editable: boolean
}>()

const emit = defineEmits<{
  apply: [candidate: OntologyRecommendation]
  reset: []
}>()

const contentLanguage = useFormContentLanguage()
const rt = useFormRuntimeTranslation()
const api = useApi()
const recommendations = ref<OntologyRecommendation[]>([])
const loading = ref(false)
const unavailable = ref(false)
let requestSequence = 0
let refreshTimer: ReturnType<typeof setTimeout> | null = null

const strategy = computed(() => props.recommendation.strategy?.trim().toLocaleUpperCase())
const comparisonMode = computed(() => strategy.value === 'ONTOLOGY_SIMILARITY')
const enabled = computed(() => strategy.value === 'REASONER' || comparisonMode.value)
const criteriaResource = computed(() => {
  const propertyIri = props.node.propertyIri || props.node.semantic?.iri
  if (!propertyIri) {
    return props.resource
  }
  const nested = props.resource.properties[propertyIri]?.find((value) => value.kind === 'EMBEDDED_RESOURCE')
  if (nested?.kind === 'EMBEDDED_RESOURCE') {
    return nested.resource
  }
  return props.resource
})
const criterionNodes = computed(() => collectCriterionNodes(props.node.children))
const hasCriteria = computed(
  () =>
    criterionNodes.value.length > 0 &&
    criterionNodes.value.some((criterion) => {
      if (!evaluateSemanticCondition(criterion.condition, criteriaResource.value)) {
        return false
      }
      const propertyIri = criterion.propertyIri || criterion.semantic?.iri
      return Boolean(propertyIri && criteriaResource.value.properties[propertyIri]?.length)
    }),
)
const criteriaSignature = computed(() =>
  JSON.stringify(
    criterionNodes.value.map((criterion) => {
      const propertyIri = criterion.propertyIri || criterion.semantic?.iri || ''
      return {
        propertyIri,
        active: evaluateSemanticCondition(criterion.condition, criteriaResource.value),
        values: criteriaResource.value.properties[propertyIri] || [],
      }
    }),
  ),
)
const visibleRecommendations = computed(() => recommendations.value)
const closestRecommendation = computed(() => visibleRecommendations.value[0] || null)
const panelTitleKey = computed(() => {
  if (comparisonMode.value) {
    return 'forms.runtime.recommendation.comparisonTitle'
  }
  return 'forms.runtime.recommendation.title'
})
const panelHelpKey = computed(() => {
  if (comparisonMode.value) {
    return 'forms.runtime.recommendation.comparisonHelp'
  }
  return 'forms.runtime.recommendation.help'
})
const scoreLabelKey = computed(() => {
  if (comparisonMode.value) {
    return 'forms.runtime.recommendation.similarityScore'
  }
  return 'forms.runtime.recommendation.score'
})

watch(
  [
    criteriaSignature,
    () => props.node.contextClassIri,
    () => props.node.propertyIri,
    () => props.recommendation.targetClassIri,
    strategy,
    () => contentLanguage.value,
  ],
  () => {
    scheduleRefresh()
  },
)

onMounted(() => {
  scheduleRefresh()
})

onBeforeUnmount(() => {
  if (refreshTimer) {
    clearTimeout(refreshTimer)
  }
})

function scheduleRefresh(): void {
  if (refreshTimer) {
    clearTimeout(refreshTimer)
  }
  if (!enabled.value || !hasCriteria.value) {
    recommendations.value = []
    loading.value = false
    unavailable.value = false
    if (!comparisonMode.value) {
      resetInvalidSelection([])
    }
    return
  }
  applyCachedAutomaticRecommendation()
  let refreshDelay = 350
  if (props.recommendation.autoApply === true) {
    refreshDelay = 0
  }
  refreshTimer = setTimeout(() => {
    refreshTimer = null
    void loadRecommendations()
  }, refreshDelay)
}

async function loadRecommendations(): Promise<void> {
  const contextClassIri = props.node.contextClassIri
  const targetPropertyIri = props.node.propertyIri || props.node.semantic?.iri
  if (!contextClassIri || !targetPropertyIri) {
    recommendations.value = []
    return
  }

  const sequence = ++requestSequence
  loading.value = true
  unavailable.value = false
  try {
    const response = await api.request<OntologyRecommendationResponse>('/semantic-recommendations', {
      method: 'POST',
      body: {
        contextClassIri,
        targetPropertyIri,
        targetClassIri: props.recommendation.targetClassIri || null,
        resource: criteriaResource.value,
        language: contentLanguage.value,
        strategy: strategy.value,
      },
    })
    if (sequence !== requestSequence) {
      return
    }
    recommendations.value = response.recommendations || []
    if (!comparisonMode.value) {
      resetInvalidSelection(recommendations.value)
      applyAutomaticRecommendation()
    }
  } catch {
    if (sequence === requestSequence) {
      unavailable.value = true
    }
  } finally {
    if (sequence === requestSequence) {
      loading.value = false
    }
  }
}

function applyAutomaticRecommendation(): void {
  if (!props.editable || comparisonMode.value) {
    return
  }
  if (props.recommendation.autoApply !== true) {
    return
  }
  const exactCandidate = recommendations.value.find((candidate) => candidate.inferredByReasoner)
  if (exactCandidate && exactCandidate.iri !== criteriaResource.value.classIri) {
    emit('apply', exactCandidate)
  }
}

function applyCachedAutomaticRecommendation(): void {
  if (!props.editable || comparisonMode.value) {
    return
  }
  if (props.recommendation.autoApply !== true) {
    return
  }
  const candidate = recommendations.value.find((item) =>
    recommendationMatchesResource(criteriaResource.value, item),
  )
  if (candidate && candidate.iri !== criteriaResource.value.classIri) {
    emit('apply', candidate)
  }
}

function apply(candidate: OntologyRecommendation): void {
  if (!props.editable || comparisonMode.value) {
    return
  }
  emit('apply', candidate)
}

function applyLabel(candidate: OntologyRecommendation): string {
  if (candidate.inferredByReasoner) {
    return rt('forms.runtime.recommendation.apply')
  }
  return rt('forms.runtime.recommendation.adaptAndApply')
}

function resetInvalidSelection(candidates: OntologyRecommendation[]): void {
  if (comparisonMode.value) {
    return
  }
  if (props.recommendation.allowManualOverride === true) {
    return
  }
  const baseClassIri = props.recommendation.targetClassIri || props.node.semantic?.rangeClassIri
  const selectedClassIri = criteriaResource.value.classIri
  if (!props.editable || !baseClassIri || selectedClassIri === baseClassIri) {
    return
  }
  const exactSelection = candidates.some(
    (candidate) => candidate.iri === selectedClassIri && candidate.inferredByReasoner,
  )
  if (!exactSelection) {
    emit('reset')
  }
}

function candidateCriteria(candidate: OntologyRecommendation): OntologyRecommendationCriterion[] {
  return [...candidate.matchedCriteria, ...candidate.missingCriteria]
}

function sameSemanticValue(
  left: OntologyRecommendationSemanticValue,
  right: OntologyRecommendationSemanticValue,
): boolean {
  return left.kind === right.kind && left.value === right.value
}

function isSharedValue(
  value: OntologyRecommendationSemanticValue,
  criterion: OntologyRecommendationCriterion,
): boolean {
  return criterion.expectedSemanticValues.some((expected) => sameSemanticValue(value, expected))
}

function criterionHasMatch(criterion: OntologyRecommendationCriterion): boolean {
  return criterion.submittedSemanticValues.some((value) => isSharedValue(value, criterion))
}

function collectCriterionNodes(nodes: CompiledFormNode[]): CompiledFormNode[] {
  const result: CompiledFormNode[] = []
  for (const node of nodes) {
    const referenceRelation =
      node.type === 'RELATION' && (node.ownership === 'REFERENCE' || node.semantic?.ownership === 'REFERENCE')
    if (
      (node.type === 'PROPERTY' || referenceRelation) &&
      !node.managedBySystem &&
      (comparisonMode.value || !node.readOnly)
    ) {
      result.push(node)
    }
    result.push(...collectCriterionNodes(node.children))
  }
  return result
}
</script>

<template>
  <section
    v-if="enabled && (comparisonMode || recommendation.autoApply !== true)"
    class="ontology-recommendation"
    aria-live="polite"
    :aria-busy="loading"
  >
    <header class="ontology-recommendation-header">
      <span
        class="material-symbols-rounded"
        aria-hidden="true"
      >
        auto_awesome
      </span>
      <div>
        <h4>{{ rt(panelTitleKey) }}</h4>
        <p>{{ rt(panelHelpKey) }}</p>
      </div>
    </header>

    <p
      v-if="!hasCriteria"
      class="ontology-recommendation-status"
    >
      {{ rt('forms.runtime.recommendation.awaitingCriteria') }}
    </p>
    <p
      v-else-if="loading && !visibleRecommendations.length"
      class="ontology-recommendation-status"
    >
      {{ rt('forms.runtime.recommendation.loading') }}
    </p>
    <p
      v-else-if="unavailable && !visibleRecommendations.length"
      class="ontology-recommendation-status is-error"
    >
      {{ rt('forms.runtime.recommendation.unavailable') }}
    </p>
    <p
      v-else-if="!visibleRecommendations.length"
      class="ontology-recommendation-status"
    >
      {{ rt('forms.runtime.recommendation.none') }}
    </p>

    <p
      v-if="comparisonMode && closestRecommendation"
      class="ontology-recommendation-summary"
    >
      {{
        rt('forms.runtime.recommendation.closestSummary', {
          framework: closestRecommendation.label || closestRecommendation.key,
          score: closestRecommendation.applicationScorePercentage,
        })
      }}
    </p>

    <div
      v-if="visibleRecommendations.length"
      class="ontology-recommendation-list"
    >
      <article
        v-for="(candidate, candidateIndex) in visibleRecommendations"
        :key="candidate.iri"
        class="ontology-recommendation-item"
        :class="{ 'is-exact': candidate.inferredByReasoner }"
      >
        <div class="ontology-recommendation-item-copy">
          <div class="ontology-recommendation-item-title">
            <strong>{{ candidate.label || candidate.key }}</strong>
            <span
              v-if="comparisonMode && candidateIndex === 0"
              class="ontology-recommendation-badge"
            >
              {{ rt('forms.runtime.recommendation.closest') }}
            </span>
            <span
              v-if="candidate.inferredByReasoner"
              class="ontology-recommendation-badge"
            >
              {{ rt('forms.runtime.recommendation.exact') }}
            </span>
            <span
              v-if="candidate.iri === criteriaResource.classIri"
              class="ontology-recommendation-badge"
            >
              {{ rt('forms.runtime.recommendation.selected') }}
            </span>
            <span
              v-if="comparisonMode || candidate.iri !== criteriaResource.classIri"
              class="ontology-recommendation-score"
            >
              {{ rt(scoreLabelKey, { score: candidate.applicationScorePercentage }) }}
            </span>
          </div>
          <p v-if="candidate.description">{{ candidate.description }}</p>
        </div>
        <details
          v-if="comparisonMode"
          class="ontology-recommendation-details"
        >
          <summary>{{ rt('forms.runtime.recommendation.compareCriteria') }}</summary>
          <div
            v-for="criterion in candidateCriteria(candidate)"
            :key="criterion.propertyIri"
            class="ontology-recommendation-criterion"
            :class="{ 'is-match': criterionHasMatch(criterion) }"
          >
            <strong>{{ criterion.label }}</strong>
            <div class="ontology-recommendation-values">
              <span>{{ rt('forms.runtime.recommendation.yourSelection') }}</span>
              <span
                v-for="value in criterion.submittedSemanticValues"
                :key="`submitted-${value.kind}-${value.value}`"
                class="ontology-recommendation-value"
                :class="{ 'is-shared': isSharedValue(value, criterion) }"
              >
                {{ value.display }}
              </span>
              <em v-if="!criterion.submittedSemanticValues.length">{{ rt('forms.runtime.notDefined') }}</em>
            </div>
            <div class="ontology-recommendation-values">
              <span>{{ rt('forms.runtime.recommendation.referenceFramework') }}</span>
              <span
                v-for="value in criterion.expectedSemanticValues"
                :key="`expected-${value.kind}-${value.value}`"
                class="ontology-recommendation-value is-reference"
              >
                {{ value.display }}
              </span>
            </div>
          </div>
        </details>
        <button
          v-if="!comparisonMode && editable && candidate.iri !== criteriaResource.classIri"
          class="secondary-btn compact ontology-recommendation-apply"
          type="button"
          @click="apply(candidate)"
        >
          {{ applyLabel(candidate) }}
        </button>
      </article>
    </div>
  </section>
</template>

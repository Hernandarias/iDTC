<script setup lang="ts">
import type { CompiledFormNode, FormNode, FormRecommendation, FormSystemExpressionKind } from '~/types/forms'
import type { SemanticClassOption, SemanticOwnership, SemanticPropertyDescriptor } from '~/types/semantic'
import { localizedNodeTitle } from '~/utils/form-node-localization'
import { relationUsesReferenceInput, semanticScalarInputKind } from '~/utils/semantic-input'

type LocalizedField = 'title' | 'description' | 'itemLabel'
type ContentLanguage = string

const props = defineProps<{
  node: FormNode | null
  compiledNode?: CompiledFormNode | null
  contextProperties?: SemanticPropertyDescriptor[]
  contextClasses?: SemanticClassOption[]
  contentLanguage: string
  postPublicationContext?: boolean
}>()

const emit = defineEmits<{
  update: [patch: Partial<FormNode>]
  'update:contentLanguage': [language: string]
}>()

const { availableLocales, locale, t } = useI18n()
const defaultContentLanguage = computed(() => normalizedLanguage(availableLocales[0] || locale.value))
const contentLanguage = computed<ContentLanguage>({
  get: () => normalizedLanguage(props.contentLanguage || locale.value),
  set: (value) => emit('update:contentLanguage', normalizedLanguage(value)),
})

const renderModes = computed(() => {
  const allowed = props.compiledNode?.semantic?.allowedRenderModes || []
  const normalized = allowed
    .map((value) => value.toLocaleUpperCase())
    .filter((value) => ['INLINE', 'CARDS', 'TABLE', 'ACCORDION', 'MODAL'].includes(value))
  if (normalized.length) {
    return normalized
  }
  return ['INLINE', 'CARDS', 'TABLE', 'ACCORDION', 'MODAL']
})

const semanticReadOnly = computed(() =>
  Boolean(props.compiledNode?.semantic?.systemManaged || props.compiledNode?.semantic?.editable === false),
)
const isReferenceRelation = computed(() => {
  const descriptor = props.compiledNode?.semantic
  if (!descriptor) {
    return false
  }
  return descriptor.kind === 'OBJECT' && relationUsesReferenceInput(descriptor, props.node?.ownership)
})
const descriptor = computed(() => props.compiledNode?.semantic || null)
const isProperty = computed(() => props.node?.type === 'PROPERTY')
const isRelation = computed(() => props.node?.type === 'RELATION')
const showVisibilityToggle = computed(
  () =>
    (isProperty.value || isRelation.value) &&
    !(props.node?.managedBySystem && props.node.hiddenWhenManaged !== false),
)
const editableAfterPublication = computed(
  () =>
    props.postPublicationContext &&
    (isProperty.value || isRelation.value) &&
    !props.node?.readOnly &&
    !semanticReadOnly.value &&
    !props.node?.managedBySystem,
)
const compiledDestination = computed(() => {
  const semantic = props.compiledNode?.semantic
  const labels = semantic?.allowedClasses?.map((option) => option.label).join(', ')
  if (labels) {
    return labels
  }
  return semantic?.rangeClassIri?.split(/[/#]/).pop() || ''
})

const conditionProperties = computed(() =>
  (props.contextProperties || []).filter((property) => property.iri !== props.node?.propertyIri),
)
const canConfigureCondition = computed(
  () =>
    (isProperty.value || isRelation.value) &&
    !props.node?.managedBySystem &&
    Boolean(conditionProperties.value.length || props.contextClasses?.length),
)

const hasRecommendation = computed(
  () => props.node?.recommendation !== null && props.node?.recommendation !== undefined,
)
const recommendationIsComparison = computed(
  () => props.node?.recommendation?.strategy === 'ONTOLOGY_SIMILARITY',
)

const systemExpressionOptions = computed<Array<{ value: FormSystemExpressionKind; label: string }>>(() => {
  if (isRelation.value) {
    return []
  }
  return [
    { value: 'CURRENT_DATETIME', label: t('forms.builder.inspector.systemExpressions.currentDateTime') },
    { value: 'CURRENT_DATE', label: t('forms.builder.inspector.systemExpressions.currentDate') },
    { value: 'CURRENT_YEAR', label: t('forms.builder.inspector.systemExpressions.currentYear') },
    { value: 'UUID', label: t('forms.builder.inspector.systemExpressions.uuid') },
    { value: 'CURRENT_USER', label: t('forms.builder.inspector.systemExpressions.currentUser') },
  ]
})
const systemExpressionHelpKey = computed(() => {
  if (isRelation.value) {
    return 'forms.builder.inspector.systemExpressionRelationHelp'
  }
  return 'forms.builder.inspector.systemExpressionHelp'
})
const configuredOwnership = computed<SemanticOwnership | null>(() => props.node?.ownership || null)
const automaticOwnership = computed<SemanticOwnership>(() => descriptor.value?.ownership || 'UNSPECIFIED')
const relationCatalogSource = computed(() => props.node?.catalogSource || inferredCatalogSource())
const configuredContentLanguages = computed<ContentLanguage[]>(() => {
  const languages = new Set<ContentLanguage>()
  for (const configuredLocale of availableLocales) {
    languages.add(normalizedLanguage(configuredLocale))
  }
  languages.add(normalizedLanguage(locale.value))
  return sortLanguages([...languages])
})
const contentLanguages = computed<ContentLanguage[]>(() => {
  const available = new Set<ContentLanguage>(configuredContentLanguages.value)
  for (const language of Object.keys(props.node?.titleTranslations || {})) {
    available.add(language)
  }
  for (const language of Object.keys(props.node?.descriptionTranslations || {})) {
    available.add(language)
  }
  return sortLanguages([...available])
})

function updateIcon(value: string): void {
  emit('update', { icon: value })
}

function localizedValue(field: LocalizedField): string {
  if (!props.node) {
    return ''
  }
  let translations = props.node.descriptionTranslations
  let fallback = props.node.description
  if (field === 'title') {
    translations = props.node.titleTranslations
    fallback = props.node.title
  } else if (field === 'itemLabel') {
    translations = props.node.itemLabelTranslations
    fallback = props.node.itemLabel
  }
  const translated = translations?.[contentLanguage.value]
  if (translated) {
    return translated
  }
  if (Object.keys(translations || {}).length === 0) {
    return fallback ?? ''
  }
  return ''
}

function languageLabel(language: ContentLanguage): string {
  const key = `forms.builder.inspector.languages.${language}`
  const translated = t(key)
  if (translated === key) {
    return language.toLocaleUpperCase()
  }
  return translated
}

function normalizedLanguage(value: string): ContentLanguage {
  const [primaryLanguage] = value.trim().toLocaleLowerCase().split(/[-_]/)
  if (!primaryLanguage) {
    return ''
  }
  return primaryLanguage
}

function sortLanguages(languages: ContentLanguage[]): ContentLanguage[] {
  const preferred = [...new Set(availableLocales.map(normalizedLanguage))]
  return languages.sort((left, right) => {
    const leftRank = preferred.indexOf(left)
    const rightRank = preferred.indexOf(right)
    if (leftRank !== rightRank) {
      let normalizedLeftRank = leftRank
      let normalizedRightRank = rightRank
      if (normalizedLeftRank === -1) {
        normalizedLeftRank = 99
      }
      if (normalizedRightRank === -1) {
        normalizedRightRank = 99
      }
      return normalizedLeftRank - normalizedRightRank
    }
    return left.localeCompare(right)
  })
}

function updateLocalizedText(field: LocalizedField, event: Event): void {
  if (!props.node) {
    return
  }
  const value = (event.target as HTMLInputElement | HTMLTextAreaElement).value
  let existing = props.node.descriptionTranslations
  if (field === 'title') {
    existing = props.node.titleTranslations
  } else if (field === 'itemLabel') {
    existing = props.node.itemLabelTranslations
  }
  const translations = { ...(existing || {}) }
  if (value.trim()) {
    translations[contentLanguage.value] = value
  } else {
    Reflect.deleteProperty(translations, contentLanguage.value)
  }

  let fallback = props.node.description
  if (field === 'title') {
    fallback = props.node.title
  } else if (field === 'itemLabel') {
    fallback = props.node.itemLabel
  }
  let nextFallback = fallback
  if (contentLanguage.value === defaultContentLanguage.value) {
    nextFallback = value || null
  }
  let nextTranslations: Record<string, string> | null = translations
  if (!Object.keys(translations).length) {
    nextTranslations = null
  }

  if (field === 'title') {
    emit('update', {
      title: nextFallback,
      titleTranslations: nextTranslations,
    })
  } else if (field === 'description') {
    emit('update', {
      description: nextFallback,
      descriptionTranslations: nextTranslations,
    })
  } else {
    emit('update', {
      itemLabel: nextFallback,
      itemLabelTranslations: nextTranslations,
    })
  }
}

function defaultSystemExpression(): FormSystemExpressionKind {
  if (!descriptor.value) {
    return 'CURRENT_USER'
  }
  const kind = semanticScalarInputKind(descriptor.value)
  if (kind === 'datetime-local') {
    return 'CURRENT_DATETIME'
  }
  if (kind === 'date') {
    return 'CURRENT_DATE'
  }
  if (kind === 'number') {
    return 'CURRENT_YEAR'
  }
  return 'CURRENT_USER'
}

function updateBoolean(
  field:
    | 'collapsible'
    | 'initiallyCollapsed'
    | 'visible'
    | 'readOnly'
    | 'managedBySystem'
    | 'hiddenWhenManaged'
    | 'autoCreate',
  event: Event,
): void {
  const checked = (event.target as HTMLInputElement).checked
  if (field === 'collapsible' && !checked) {
    emit('update', { collapsible: false, initiallyCollapsed: false })
    return
  }
  if (field === 'managedBySystem') {
    if (!checked) {
      emit('update', { managedBySystem: false, systemExpression: null })
      return
    }
    let systemExpression = props.node?.systemExpression || null
    if (isRelation.value) {
      systemExpression = null
    } else if (!systemExpression) {
      systemExpression = { kind: defaultSystemExpression() }
    }
    emit('update', {
      managedBySystem: true,
      defaultValue: null,
      defaultExpression: null,
      systemExpression,
    })
    return
  }
  emit('update', { [field]: checked })
}

function updateSystemExpression(event: Event): void {
  const kind = (event.target as HTMLSelectElement).value as FormSystemExpressionKind | ''
  if (!kind) {
    emit('update', { systemExpression: null })
    return
  }
  emit('update', { systemExpression: { kind } })
}

function updateLayout(viewport: 'desktop' | 'tablet' | 'mobile', event: Event): void {
  if (!props.node) {
    return
  }
  emit('update', {
    layout: {
      ...props.node.layout,
      [viewport]: Number((event.target as HTMLSelectElement).value),
    },
  })
}

function updateRenderMode(event: Event): void {
  emit('update', {
    renderMode: (event.target as HTMLSelectElement).value as FormNode['renderMode'],
  })
}

function inferredCatalogSource(): string {
  const source = descriptor.value?.catalogSource?.toLocaleUpperCase()
  if (source) {
    return source
  }
  if (descriptor.value?.options.length) {
    return 'ONTOLOGY'
  }
  return ''
}

function updateOwnership(event: Event): void {
  const value = (event.target as HTMLSelectElement).value
  if (value === 'AUTO') {
    emit('update', { ownership: null, catalogSource: null })
    return
  }
  if (value === 'REFERENCE') {
    emit('update', {
      ownership: 'REFERENCE',
      catalogSource: relationCatalogSource.value || inferredCatalogSource() || 'ONTOLOGY',
    })
    return
  }
  emit('update', { ownership: 'OWNED', catalogSource: null })
}

function updateCatalogSource(event: Event): void {
  emit('update', { catalogSource: (event.target as HTMLSelectElement).value })
}

function initialRecommendation(): FormRecommendation {
  return {
    strategy: 'REASONER',
    targetClassIri: descriptor.value?.rangeClassIri || null,
    autoApply: false,
    allowManualOverride: true,
  }
}

function updateRecommendationEnabled(event: Event): void {
  const enabled = (event.target as HTMLInputElement).checked
  if (!enabled) {
    emit('update', { recommendation: null })
    return
  }
  emit('update', { recommendation: initialRecommendation() })
}

function updateRecommendationText(field: 'strategy' | 'targetClassIri', event: Event): void {
  const value = (event.target as HTMLInputElement).value.trim()
  emit('update', {
    recommendation: {
      ...(props.node?.recommendation || initialRecommendation()),
      [field]: value || null,
    },
  })
}

function updateRecommendationBoolean(field: 'autoApply' | 'allowManualOverride', event: Event): void {
  emit('update', {
    recommendation: {
      ...(props.node?.recommendation || initialRecommendation()),
      [field]: (event.target as HTMLInputElement).checked,
    },
  })
}

const selectedNodeLabel = computed(() => {
  if (!props.node) {
    return ''
  }
  const type = t(`forms.builder.nodes.${props.node.type.toLocaleLowerCase()}`)
  const name = localizedNodeTitle(props.node, contentLanguage.value) || props.compiledNode?.semantic?.label
  if (name && (props.node.type === 'PROPERTY' || props.node.type === 'RELATION')) {
    return t('forms.builder.inspector.nodeNamed', { type, name })
  }
  return type
})

function inspectorDescription(): string {
  if (props.node) {
    return selectedNodeLabel.value
  }
  return t('forms.builder.inspector.empty')
}

function semanticTypeLabel(): string {
  if (props.compiledNode?.semantic?.kind === 'OBJECT') {
    return t('forms.builder.palette.relations')
  }
  return props.compiledNode?.semantic?.datatype || ''
}

function ownershipLabel(value: SemanticOwnership): string {
  if (value === 'OWNED') {
    return t('forms.builder.inspector.ownershipOwned')
  }
  if (value === 'REFERENCE') {
    return t('forms.builder.inspector.ownershipReference')
  }
  return t('forms.builder.inspector.ownershipUnspecified')
}
</script>

<template>
  <div class="builder-panel-content">
    <header class="builder-panel-head">
      <span
        class="material-symbols-rounded"
        aria-hidden="true"
      >
        tune
      </span>
      <div>
        <h2>{{ $t('forms.builder.inspector.title') }}</h2>
        <p>{{ inspectorDescription() }}</p>
      </div>
    </header>

    <div
      v-if="node"
      class="builder-inspector-form"
    >
      <div class="builder-localized-fields">
        <label class="semantic-field builder-language-selector">
          <span class="semantic-field-label">{{ $t('forms.builder.inspector.contentLanguage') }}</span>
          <select
            v-model="contentLanguage"
            class="input"
          >
            <option
              v-for="language in contentLanguages"
              :key="language"
              :value="language"
            >
              {{ languageLabel(language) }}
            </option>
          </select>
        </label>
      </div>
      <label class="semantic-field">
        <span class="semantic-field-label">
          {{ $t('forms.builder.inspector.visibleTitle') }} · {{ languageLabel(contentLanguage) }}
        </span>
        <input
          class="input"
          :value="localizedValue('title')"
          maxlength="200"
          @input="updateLocalizedText('title', $event)"
        />
      </label>
      <label class="semantic-field">
        <span class="semantic-field-label">
          {{ $t('forms.builder.inspector.description') }} · {{ languageLabel(contentLanguage) }}
        </span>
        <textarea
          class="textarea compact-textarea"
          :value="localizedValue('description')"
          maxlength="1000"
          @input="updateLocalizedText('description', $event)"
        />
      </label>
      <label
        v-if="node.type === 'RELATION'"
        class="semantic-field"
      >
        <span class="semantic-field-label">
          {{ $t('forms.builder.inspector.itemLabel') }} · {{ languageLabel(contentLanguage) }}
        </span>
        <input
          class="input"
          :value="localizedValue('itemLabel')"
          maxlength="120"
          @input="updateLocalizedText('itemLabel', $event)"
        />
        <small class="semantic-field-help">{{ $t('forms.builder.inspector.itemLabelHelp') }}</small>
      </label>
      <label
        v-if="node.type === 'TAB'"
        class="semantic-field"
      >
        <span class="builder-icon-label">
          <span class="semantic-field-label">{{ $t('forms.builder.inspector.icon') }}</span>
          <a
            class="builder-help-link"
            href="https://fonts.google.com/icons"
            target="_blank"
            rel="noopener noreferrer"
            :title="$t('forms.builder.inspector.iconCatalog')"
            :aria-label="$t('forms.builder.inspector.iconCatalog')"
          >
            <span
              class="material-symbols-rounded"
              aria-hidden="true"
            >
              help
            </span>
          </a>
        </span>
        <MaterialSymbolAutocomplete
          :model-value="node.icon || ''"
          @update:model-value="updateIcon"
        />
        <small class="semantic-field-help">{{ $t('forms.builder.inspector.iconHelp') }}</small>
      </label>

      <fieldset
        v-if="node.type !== 'TAB'"
        class="builder-inspector-group"
      >
        <legend>{{ $t('forms.builder.inspector.width') }}</legend>
        <label
          v-for="viewport in ['desktop', 'tablet', 'mobile'] as const"
          :key="viewport"
        >
          <span>{{ $t(`forms.builder.viewports.${viewport}`) }}</span>
          <select
            class="input"
            :value="node.layout[viewport]"
            @change="updateLayout(viewport, $event)"
          >
            <option
              v-for="span in 12"
              :key="span"
              :value="span"
            >
              {{ span }} / 12
            </option>
          </select>
        </label>
      </fieldset>

      <label
        v-if="node.type === 'RELATION' && !isReferenceRelation"
        class="semantic-field"
      >
        <span class="semantic-field-label">{{ $t('forms.builder.inspector.renderMode') }}</span>
        <select
          class="input"
          :value="node.renderMode || 'CARDS'"
          @change="updateRenderMode"
        >
          <option
            v-for="mode in renderModes"
            :key="mode"
            :value="mode"
          >
            {{ $t(`forms.builder.renderModes.${mode}`) }}
          </option>
        </select>
      </label>

      <div
        v-if="node.type === 'SECTION' || node.type === 'GROUP'"
        class="builder-toggle-list"
      >
        <label>
          <input
            type="checkbox"
            :checked="node.collapsible"
            @change="updateBoolean('collapsible', $event)"
          />
          <span>
            <strong>{{ $t('forms.builder.inspector.collapsible') }}</strong>
          </span>
        </label>
        <label v-if="node.collapsible">
          <input
            type="checkbox"
            :checked="node.initiallyCollapsed"
            @change="updateBoolean('initiallyCollapsed', $event)"
          />
          <span>
            <strong>{{ $t('forms.builder.inspector.initiallyCollapsed') }}</strong>
          </span>
        </label>
      </div>

      <label
        v-if="node.type === 'PROPERTY' || node.type === 'RELATION'"
        class="builder-readonly-toggle"
      >
        <input
          type="checkbox"
          :checked="node.managedBySystem"
          @change="updateBoolean('managedBySystem', $event)"
        />
        <span>
          <strong>{{ $t('forms.builder.inspector.managedBySystem') }}</strong>
          <small>{{ $t('forms.builder.inspector.managedBySystemHelp') }}</small>
        </span>
      </label>

      <fieldset
        v-if="(isProperty || isRelation) && node.managedBySystem"
        class="builder-inspector-group"
      >
        <legend>{{ $t('forms.builder.inspector.systemExpression') }}</legend>
        <label
          v-if="isProperty"
          class="semantic-field"
        >
          <span class="semantic-field-label">{{ $t('forms.builder.inspector.systemExpressionMode') }}</span>
          <select
            class="input"
            :value="node.systemExpression?.kind || defaultSystemExpression()"
            @change="updateSystemExpression"
          >
            <option
              v-for="option in systemExpressionOptions"
              :key="option.value"
              :value="option.value"
            >
              {{ option.label }}
            </option>
          </select>
          <small class="semantic-field-help">
            {{ $t(systemExpressionHelpKey) }}
          </small>
        </label>
        <p
          v-else
          class="semantic-field-help"
        >
          {{ $t(systemExpressionHelpKey) }}
        </p>
      </fieldset>

      <label
        v-if="(node.type === 'PROPERTY' || node.type === 'RELATION') && node.managedBySystem"
        class="builder-readonly-toggle nested-toggle"
      >
        <input
          type="checkbox"
          :checked="node.hiddenWhenManaged !== false"
          @change="updateBoolean('hiddenWhenManaged', $event)"
        />
        <span>
          <strong>{{ $t('forms.builder.inspector.hideManagedField') }}</strong>
          <small>{{ $t('forms.builder.inspector.hideManagedFieldHelp') }}</small>
        </span>
      </label>

      <label
        v-if="showVisibilityToggle"
        class="builder-readonly-toggle"
      >
        <input
          type="checkbox"
          :checked="node.visible !== false"
          @change="updateBoolean('visible', $event)"
        />
        <span>
          <strong>{{ $t('forms.builder.inspector.visibleInForm') }}</strong>
          <small>{{ $t('forms.builder.inspector.visibleInFormHelp') }}</small>
        </span>
      </label>

      <p
        v-if="editableAfterPublication"
        class="post-publication-badge"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          published_with_changes
        </span>
        <span>
          <strong>{{ $t('forms.builder.inspector.editableAfterPublish') }}</strong>
          <small>{{ $t('forms.builder.inspector.editableAfterPublishHelp') }}</small>
        </span>
      </p>

      <label
        v-if="node.type === 'PROPERTY' || node.type === 'RELATION'"
        class="builder-readonly-toggle"
      >
        <input
          type="checkbox"
          :checked="node.readOnly || semanticReadOnly || node.managedBySystem"
          :disabled="semanticReadOnly || node.managedBySystem"
          @change="updateBoolean('readOnly', $event)"
        />
        <span>
          <strong>{{ $t('forms.builder.inspector.readOnly') }}</strong>
          <small>{{ $t('forms.builder.inspector.readOnlyHelp') }}</small>
        </span>
      </label>

      <FormInspectorDefaults
        v-if="isProperty && descriptor && !node.managedBySystem"
        :node="node"
        :descriptor="descriptor"
        :context-properties="conditionProperties"
        @update="emit('update', $event)"
      />

      <FormInspectorCondition
        v-if="canConfigureCondition"
        :node="node"
        :context-properties="conditionProperties"
        :context-classes="contextClasses"
        @update="emit('update', $event)"
      />

      <fieldset
        v-if="isRelation && descriptor"
        class="builder-inspector-group"
      >
        <legend>{{ $t('forms.builder.inspector.relationBehavior') }}</legend>
        <label class="semantic-field">
          <span class="semantic-field-label">{{ $t('forms.builder.inspector.ownership') }}</span>
          <select
            class="input"
            :value="configuredOwnership || 'AUTO'"
            @change="updateOwnership"
          >
            <option value="AUTO">
              {{
                $t('forms.builder.inspector.ownershipAutomatic', {
                  value: ownershipLabel(automaticOwnership),
                })
              }}
            </option>
            <option value="OWNED">{{ $t('forms.builder.inspector.ownershipOwned') }}</option>
            <option value="REFERENCE">{{ $t('forms.builder.inspector.ownershipReference') }}</option>
          </select>
          <small class="semantic-field-help">{{ $t('forms.builder.inspector.ownershipHelp') }}</small>
        </label>
        <label
          v-if="(configuredOwnership || automaticOwnership) === 'REFERENCE'"
          class="semantic-field"
        >
          <span class="semantic-field-label">{{ $t('forms.builder.inspector.catalogSource') }}</span>
          <select
            class="input"
            :value="relationCatalogSource"
            @change="updateCatalogSource"
          >
            <option value="ONTOLOGY">{{ $t('forms.builder.inspector.catalogOntology') }}</option>
            <option value="AGGREGATE">{{ $t('forms.builder.inspector.catalogAggregate') }}</option>
          </select>
          <small class="semantic-field-help">{{ $t('forms.builder.inspector.catalogSourceHelp') }}</small>
        </label>
        <label
          v-if="(configuredOwnership || automaticOwnership) === 'OWNED'"
          class="builder-toggle-row"
        >
          <input
            type="checkbox"
            :checked="node.autoCreate"
            @change="updateBoolean('autoCreate', $event)"
          />
          <span>{{ $t('forms.builder.inspector.autoCreate') }}</span>
        </label>
      </fieldset>

      <fieldset
        v-if="isRelation"
        class="builder-inspector-group"
      >
        <legend>{{ $t('forms.builder.inspector.recommendation') }}</legend>
        <label class="builder-toggle-row">
          <input
            type="checkbox"
            :checked="hasRecommendation"
            @change="updateRecommendationEnabled"
          />
          <span>{{ $t('forms.builder.inspector.recommendationEnabled') }}</span>
        </label>
        <template v-if="hasRecommendation">
          <label class="semantic-field">
            <span class="semantic-field-label">
              {{ $t('forms.builder.inspector.recommendationStrategy') }}
            </span>
            <select
              class="input"
              :value="node.recommendation?.strategy || ''"
              @change="updateRecommendationText('strategy', $event)"
            >
              <option value="REASONER">
                {{ $t('forms.builder.inspector.recommendationStrategyReasoner') }}
              </option>
              <option value="ONTOLOGY_SIMILARITY">
                {{ $t('forms.builder.inspector.recommendationStrategySimilarity') }}
              </option>
            </select>
            <small class="semantic-field-help">
              {{ $t('forms.builder.inspector.recommendationStrategyHelp') }}
            </small>
          </label>
          <label class="semantic-field">
            <span class="semantic-field-label">
              {{ $t('forms.builder.inspector.recommendationTargetClass') }}
            </span>
            <input
              class="input"
              :value="node.recommendation?.targetClassIri || ''"
              :placeholder="descriptor?.rangeClassIri || ''"
              maxlength="500"
              @input="updateRecommendationText('targetClassIri', $event)"
            />
            <small class="semantic-field-help">
              {{ $t('forms.builder.inspector.recommendationTargetClassHelp') }}
            </small>
          </label>
          <label
            v-if="!recommendationIsComparison"
            class="builder-toggle-row"
          >
            <input
              type="checkbox"
              :checked="node.recommendation?.autoApply === true"
              @change="updateRecommendationBoolean('autoApply', $event)"
            />
            <span>{{ $t('forms.builder.inspector.recommendationAutoApply') }}</span>
          </label>
          <label
            v-if="!recommendationIsComparison"
            class="builder-toggle-row"
          >
            <input
              type="checkbox"
              :checked="node.recommendation?.allowManualOverride !== false"
              @change="updateRecommendationBoolean('allowManualOverride', $event)"
            />
            <span>{{ $t('forms.builder.inspector.recommendationAllowManualOverride') }}</span>
          </label>
        </template>
      </fieldset>

      <section
        v-if="compiledNode?.semantic"
        class="builder-semantic-card"
      >
        <span class="eyebrow">{{ $t('forms.builder.inspector.semanticInfo') }}</span>
        <h3>{{ compiledNode.semantic.label }}</h3>
        <p>{{ compiledNode.semantic.description }}</p>
        <dl>
          <div>
            <dt>{{ $t('forms.builder.inspector.type') }}</dt>
            <dd>{{ semanticTypeLabel() }}</dd>
          </div>
          <div>
            <dt>{{ $t('forms.builder.inspector.cardinality') }}</dt>
            <dd>{{ compiledNode.semantic.minCount }}…{{ compiledNode.semantic.maxCount ?? '∞' }}</dd>
          </div>
          <div v-if="compiledNode.semantic.rangeClassIri">
            <dt>{{ $t('forms.builder.inspector.destination') }}</dt>
            <dd>
              {{ compiledDestination }}
            </dd>
          </div>
        </dl>
      </section>
    </div>

    <div
      v-else
      class="builder-empty-note inspector-empty"
    >
      <span
        class="material-symbols-rounded"
        aria-hidden="true"
      >
        touch_app
      </span>
      <p>{{ $t('forms.builder.inspector.chooseNode') }}</p>
    </div>
  </div>
</template>

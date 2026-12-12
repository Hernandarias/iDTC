<script setup lang="ts">
import type { FormNode } from '~/types/forms'
import type {
  SemanticClassOption,
  SemanticCondition,
  SemanticLiteral,
  SemanticPropertyDescriptor,
} from '~/types/semantic'
import {
  emptySemanticLiteral,
  semanticInputType,
  semanticLiteralFromEvent,
  semanticScalarInputKind,
} from '~/utils/semantic-input'

const props = defineProps<{
  node: FormNode
  contextProperties: SemanticPropertyDescriptor[]
  contextClasses?: SemanticClassOption[]
}>()
const emit = defineEmits<{ update: [patch: Partial<FormNode>] }>()
const availableProperties = computed(() => props.contextProperties)

const classCondition = computed(() => props.node?.condition?.operator === 'CLASS_EQUALS')

const conditionSubject = computed(() => {
  if (classCondition.value) {
    return 'CLASS'
  }
  return 'PROPERTY'
})

const conditionClassValue = computed(() => {
  if (props.node?.condition?.operator === 'CLASS_EQUALS') {
    return props.node.condition.value
  }
  return ''
})

const editableCondition = computed(() => {
  const condition = props.node?.condition
  return Boolean(condition && (condition.operator === 'CLASS_EQUALS' || 'propertyIri' in condition))
})

const conditionDescriptor = computed(() => {
  const propertyIri = simpleCondition()?.propertyIri
  if (!propertyIri) {
    return null
  }
  return availableProperties.value.find((property) => property.iri === propertyIri) || null
})

const conditionInputKind = computed(() => {
  if (conditionDescriptor.value) {
    return semanticScalarInputKind(conditionDescriptor.value)
  }
  return 'text'
})

const hasCondition = computed(() => props.node?.condition !== null && props.node?.condition !== undefined)

function simpleCondition(): Extract<SemanticCondition, { propertyIri: string }> | null {
  const condition = props.node?.condition
  if (!condition || !('propertyIri' in condition)) {
    return null
  }
  return condition
}

function updateConditionSubject(event: Event): void {
  if ((event.target as HTMLSelectElement).value === 'CLASS') {
    emit('update', { condition: { operator: 'CLASS_EQUALS', value: props.contextClasses?.[0]?.iri || '' } })
    return
  }
  emit('update', { condition: initialCondition() })
}

function updateConditionClass(event: Event): void {
  emit('update', {
    condition: { operator: 'CLASS_EQUALS', value: (event.target as HTMLSelectElement).value },
  })
}

function initialCondition(): Extract<SemanticCondition, { propertyIri: string }> {
  const property = availableProperties.value[0]
  let kind = 'text'
  if (property) {
    kind = semanticScalarInputKind(property)
  }
  return {
    operator: 'EQUALS',
    propertyIri: property?.iri || '',
    value: emptySemanticLiteral(kind),
  }
}

function updateConditionEnabled(event: Event): void {
  const enabled = (event.target as HTMLInputElement).checked
  if (enabled) {
    if (!availableProperties.value.length && props.contextClasses?.length) {
      emit('update', { condition: { operator: 'CLASS_EQUALS', value: props.contextClasses[0]?.iri || '' } })
      return
    }
    emit('update', { condition: initialCondition() })
    return
  }
  emit('update', { condition: null })
}

const conditionValue = computed(() => {
  const condition = simpleCondition()
  if (condition && 'value' in condition) {
    return condition.value
  }
  return ''
})

function updateConditionOperator(event: Event): void {
  const condition = simpleCondition() || initialCondition()
  const operator = (event.target as HTMLSelectElement).value as Extract<
    SemanticCondition,
    { propertyIri: string }
  >['operator']
  if (operator === 'EXISTS' || operator === 'NOT_EXISTS') {
    emit('update', { condition: { operator, propertyIri: condition.propertyIri } })
    return
  }
  let value = emptySemanticLiteral(conditionInputKind.value) as SemanticLiteral | SemanticLiteral[]
  if ('value' in condition && condition.value != null) {
    value = condition.value
  }
  emit('update', { condition: { operator, propertyIri: condition.propertyIri, value } })
}

function updateConditionProperty(event: Event): void {
  const propertyIri = (event.target as HTMLSelectElement).value
  const property = availableProperties.value.find((item) => item.iri === propertyIri)
  const condition = simpleCondition() || initialCondition()
  if (condition.operator === 'EXISTS' || condition.operator === 'NOT_EXISTS') {
    emit('update', { condition: { operator: condition.operator, propertyIri } })
    return
  }
  let kind = 'text'
  if (property) {
    kind = semanticScalarInputKind(property)
  }
  emit('update', {
    condition: { operator: condition.operator, propertyIri, value: emptySemanticLiteral(kind) },
  })
}

function updateConditionValue(event: Event): void {
  const condition = simpleCondition() || initialCondition()
  if (condition.operator === 'EXISTS' || condition.operator === 'NOT_EXISTS') {
    return
  }
  emit('update', {
    condition: {
      operator: condition.operator,
      propertyIri: condition.propertyIri,
      value: semanticLiteralFromEvent(event, conditionInputKind.value),
    },
  })
}
</script>

<template>
  <fieldset class="builder-inspector-group">
    <legend>{{ $t('forms.builder.inspector.condition') }}</legend>
    <label class="builder-toggle-row">
      <input
        type="checkbox"
        :checked="hasCondition"
        @change="updateConditionEnabled"
      />
      <span>{{ $t('forms.builder.inspector.conditionEnabled') }}</span>
    </label>
    <p
      v-if="hasCondition && !editableCondition"
      class="semantic-field-help"
    >
      {{ $t('forms.builder.inspector.conditionAdvanced') }}
    </p>
    <template v-if="hasCondition && editableCondition">
      <label class="semantic-field">
        <span class="semantic-field-label">{{ $t('forms.builder.inspector.conditionSubject') }}</span>
        <select
          class="input"
          :value="conditionSubject"
          @change="updateConditionSubject"
        >
          <option
            v-if="availableProperties.length"
            value="PROPERTY"
          >
            {{ $t('forms.builder.inspector.conditionProperty') }}
          </option>
          <option
            v-if="contextClasses?.length"
            value="CLASS"
          >
            {{ $t('forms.runtime.itemType') }}
          </option>
        </select>
      </label>
      <label
        v-if="classCondition"
        class="semantic-field"
      >
        <span class="semantic-field-label">{{ $t('forms.builder.inspector.conditionEquals') }}</span>
        <select
          class="input"
          :value="conditionClassValue"
          @change="updateConditionClass"
        >
          <option
            v-for="option in contextClasses"
            :key="option.iri"
            :value="option.iri"
          >
            {{ option.label }}
          </option>
        </select>
      </label>
      <template v-else>
        <label class="semantic-field">
          <span class="semantic-field-label">{{ $t('forms.builder.inspector.conditionProperty') }}</span>
          <select
            class="input"
            :value="simpleCondition()?.propertyIri || ''"
            @change="updateConditionProperty"
          >
            <option
              v-for="property in availableProperties"
              :key="property.iri"
              :value="property.iri"
            >
              {{ property.label }}
            </option>
          </select>
        </label>
        <label class="semantic-field">
          <span class="semantic-field-label">{{ $t('forms.builder.inspector.conditionOperator') }}</span>
          <select
            class="input"
            :value="simpleCondition()?.operator || 'EQUALS'"
            @change="updateConditionOperator"
          >
            <option value="EQUALS">{{ $t('forms.builder.inspector.conditionEquals') }}</option>
            <option value="NOT_EQUALS">{{ $t('forms.builder.inspector.conditionNotEquals') }}</option>
            <option value="EXISTS">{{ $t('forms.builder.inspector.conditionExists') }}</option>
            <option value="NOT_EXISTS">{{ $t('forms.builder.inspector.conditionNotExists') }}</option>
          </select>
        </label>
        <label
          v-if="simpleCondition()?.operator !== 'EXISTS' && simpleCondition()?.operator !== 'NOT_EXISTS'"
          class="semantic-field"
        >
          <span class="semantic-field-label">{{ $t('forms.builder.inspector.conditionValue') }}</span>
          <input
            v-if="conditionInputKind === 'boolean'"
            type="checkbox"
            :checked="Boolean(conditionValue)"
            @change="updateConditionValue"
          />
          <select
            v-else-if="conditionDescriptor?.options.length"
            class="input"
            :value="conditionValue ?? ''"
            @change="updateConditionValue"
          >
            <option
              v-for="option in conditionDescriptor.options"
              :key="String(option.iri || option.value)"
              :value="option.value"
            >
              {{ option.label }}
            </option>
          </select>
          <input
            v-else
            class="input"
            :type="semanticInputType(conditionInputKind)"
            :value="conditionValue ?? ''"
            @input="updateConditionValue"
          />
        </label>
      </template>
    </template>
  </fieldset>
</template>

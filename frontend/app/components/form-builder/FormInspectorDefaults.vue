<script setup lang="ts">
import type { FormDefaultExpression, FormDefaultExpressionKind, FormNode } from '~/types/forms'
import type { SemanticPropertyDescriptor } from '~/types/semantic'
import {
  emptySemanticLiteral,
  semanticInputType,
  semanticLiteralFromEvent,
  semanticScalarInputKind,
} from '~/utils/semantic-input'

const props = defineProps<{
  node: FormNode
  descriptor: SemanticPropertyDescriptor
  contextProperties: SemanticPropertyDescriptor[]
}>()
const emit = defineEmits<{ update: [patch: Partial<FormNode>] }>()
const { t } = useI18n()
const availableProperties = computed(() => props.contextProperties)

const defaultInputKind = computed(() => semanticScalarInputKind(props.descriptor))

const hasDefaultValue = computed(
  () =>
    (props.node?.defaultValue !== null && props.node?.defaultValue !== undefined) ||
    Boolean(props.node?.defaultExpression),
)

const defaultMode = computed(() => props.node?.defaultExpression?.kind || 'FIXED')

const numericProperties = computed(() =>
  availableProperties.value.filter((property) => semanticScalarInputKind(property) === 'number'),
)

const dateProperties = computed(() =>
  availableProperties.value.filter(
    (property) => semanticScalarInputKind(property) === defaultInputKind.value,
  ),
)

const copyProperties = computed(() =>
  availableProperties.value.filter((property) => {
    const kind = semanticScalarInputKind(property)
    if (defaultInputKind.value === 'number') {
      return kind === 'number'
    }
    if (defaultInputKind.value === 'date' || defaultInputKind.value === 'datetime-local') {
      return kind === defaultInputKind.value
    }
    if (defaultInputKind.value === 'boolean') {
      return kind === 'boolean'
    }
    return kind === defaultInputKind.value
  }),
)

const defaultModeOptions = computed(() => {
  const options: Array<{ value: 'FIXED' | FormDefaultExpressionKind; label: string }> = [
    { value: 'FIXED', label: t('forms.builder.inspector.defaultModes.fixed') },
  ]
  if (defaultInputKind.value === 'number') {
    options.push({ value: 'CURRENT_YEAR', label: t('forms.builder.inspector.defaultModes.currentYear') })
    if (numericProperties.value.length) {
      options.push({ value: 'FIELD', label: t('forms.builder.inspector.defaultModes.copyField') })
      options.push({
        value: 'NUMERIC_OPERATION',
        label: t('forms.builder.inspector.defaultModes.numericOperation'),
      })
    }
    return options
  }
  if (defaultInputKind.value === 'date') {
    options.push({ value: 'CURRENT_DATE', label: t('forms.builder.inspector.defaultModes.currentDate') })
    if (dateProperties.value.length) {
      options.push({ value: 'FIELD', label: t('forms.builder.inspector.defaultModes.copyField') })
    }
    options.push({ value: 'DATE_OPERATION', label: t('forms.builder.inspector.defaultModes.dateOperation') })
    return options
  }
  if (defaultInputKind.value === 'datetime-local') {
    options.push({
      value: 'CURRENT_DATETIME',
      label: t('forms.builder.inspector.defaultModes.currentDateTime'),
    })
    if (dateProperties.value.length) {
      options.push({ value: 'FIELD', label: t('forms.builder.inspector.defaultModes.copyField') })
    }
    options.push({ value: 'DATE_OPERATION', label: t('forms.builder.inspector.defaultModes.dateOperation') })
    return options
  }
  if (defaultInputKind.value === 'text' || defaultInputKind.value === 'textarea') {
    options.push({ value: 'UUID', label: t('forms.builder.inspector.defaultModes.uuid') })
  }
  if (copyProperties.value.length) {
    options.push({ value: 'FIELD', label: t('forms.builder.inspector.defaultModes.copyField') })
  }
  return options
})

function updateDefaultEnabled(event: Event): void {
  const enabled = (event.target as HTMLInputElement).checked
  if (!enabled) {
    emit('update', { defaultValue: null, defaultExpression: null })
    return
  }
  emit('update', { defaultValue: emptySemanticLiteral(defaultInputKind.value), defaultExpression: null })
}

function updateDefaultValue(event: Event): void {
  emit('update', {
    defaultValue: semanticLiteralFromEvent(event, defaultInputKind.value),
    defaultExpression: null,
  })
}

function updateDefaultMode(event: Event): void {
  const mode = (event.target as HTMLSelectElement).value as 'FIXED' | FormDefaultExpressionKind
  if (mode === 'FIXED') {
    emit('update', { defaultValue: emptySemanticLiteral(defaultInputKind.value), defaultExpression: null })
    return
  }
  emit('update', { defaultValue: null, defaultExpression: initialDefaultExpression(mode) })
}

function initialDefaultExpression(kind: FormDefaultExpressionKind): FormDefaultExpression {
  if (kind === 'FIELD') {
    return { kind, sourcePropertyIri: copyProperties.value[0]?.iri || null }
  }
  if (kind === 'NUMERIC_OPERATION') {
    return {
      kind,
      sourcePropertyIri: numericProperties.value[0]?.iri || null,
      operator: 'ADD',
      operandMode: 'FIXED',
      operandValue: 0,
      roundingMode: 'NONE',
    }
  }
  if (kind === 'DATE_OPERATION') {
    return {
      kind,
      dateSource: 'CURRENT',
      sourcePropertyIri: dateProperties.value[0]?.iri || null,
      operator: 'ADD',
      dateUnit: defaultDateUnit(),
      amountMode: 'FIXED',
      amountValue: 1,
    }
  }
  return { kind }
}

function updateDefaultExpression(patch: Partial<FormDefaultExpression>): void {
  const current = props.node?.defaultExpression
  if (!current) {
    return
  }
  emit('update', { defaultValue: null, defaultExpression: { ...current, ...patch } })
}

function defaultExpressionText(
  event: Event,
  field:
    | 'sourcePropertyIri'
    | 'operandPropertyIri'
    | 'amountPropertyIri'
    | 'operator'
    | 'operandMode'
    | 'dateSource'
    | 'dateUnit'
    | 'amountMode'
    | 'roundingMode',
): void {
  updateDefaultExpression({ [field]: (event.target as HTMLSelectElement).value })
}

function defaultExpressionNumber(event: Event, field: 'operandValue' | 'amountValue'): void {
  const value = (event.target as HTMLInputElement).value
  let number: number | null = Number(value)
  if (value === '') {
    number = null
  }
  updateDefaultExpression({ [field]: number })
}

function defaultDateUnit(): 'DAYS' | 'HOURS' {
  if (defaultInputKind.value === 'date') {
    return 'DAYS'
  }
  return 'HOURS'
}
</script>

<template>
  <fieldset class="builder-inspector-group">
    <legend>{{ $t('forms.builder.inspector.defaultValue') }}</legend>
    <label class="builder-toggle-row">
      <input
        type="checkbox"
        :checked="hasDefaultValue"
        @change="updateDefaultEnabled"
      />
      <span>{{ $t('forms.builder.inspector.defaultValueEnabled') }}</span>
    </label>
    <template v-if="hasDefaultValue">
      <label class="semantic-field">
        <span class="semantic-field-label">{{ $t('forms.builder.inspector.defaultMode') }}</span>
        <select
          class="input"
          :value="defaultMode"
          @change="updateDefaultMode"
        >
          <option
            v-for="option in defaultModeOptions"
            :key="option.value"
            :value="option.value"
          >
            {{ option.label }}
          </option>
        </select>
      </label>

      <label
        v-if="defaultMode === 'FIXED'"
        class="semantic-field"
      >
        <span class="semantic-field-label">{{ $t('forms.builder.inspector.defaultValue') }}</span>
        <input
          v-if="defaultInputKind === 'boolean'"
          type="checkbox"
          :checked="Boolean(node.defaultValue)"
          @change="updateDefaultValue"
        />
        <select
          v-else-if="descriptor.options.length"
          class="input"
          :value="node.defaultValue ?? ''"
          @change="updateDefaultValue"
        >
          <option
            v-for="option in descriptor.options"
            :key="String(option.iri || option.value)"
            :value="option.value"
          >
            {{ option.label }}
          </option>
        </select>
        <input
          v-else
          class="input"
          :type="semanticInputType(defaultInputKind)"
          :value="node.defaultValue ?? ''"
          @input="updateDefaultValue"
        />
      </label>

      <label
        v-if="defaultMode === 'FIELD'"
        class="semantic-field"
      >
        <span class="semantic-field-label">{{ $t('forms.builder.inspector.defaultSourceField') }}</span>
        <select
          class="input"
          :value="node.defaultExpression?.sourcePropertyIri || ''"
          @change="defaultExpressionText($event, 'sourcePropertyIri')"
        >
          <option
            v-for="property in copyProperties"
            :key="property.iri"
            :value="property.iri"
          >
            {{ property.label }}
          </option>
        </select>
      </label>

      <template v-if="defaultMode === 'NUMERIC_OPERATION'">
        <label class="semantic-field">
          <span class="semantic-field-label">{{ $t('forms.builder.inspector.defaultSourceField') }}</span>
          <select
            class="input"
            :value="node.defaultExpression?.sourcePropertyIri || ''"
            @change="defaultExpressionText($event, 'sourcePropertyIri')"
          >
            <option
              v-for="property in numericProperties"
              :key="property.iri"
              :value="property.iri"
            >
              {{ property.label }}
            </option>
          </select>
        </label>
        <div class="builder-default-operation-row">
          <label class="semantic-field">
            <span class="semantic-field-label">{{ $t('forms.builder.inspector.defaultOperator') }}</span>
            <select
              class="input"
              :value="node.defaultExpression?.operator || 'ADD'"
              @change="defaultExpressionText($event, 'operator')"
            >
              <option value="ADD">+</option>
              <option value="SUBTRACT">−</option>
              <option value="MULTIPLY">×</option>
              <option value="DIVIDE">÷</option>
            </select>
          </label>
          <label class="semantic-field">
            <span class="semantic-field-label">{{ $t('forms.builder.inspector.defaultOperand') }}</span>
            <select
              class="input"
              :value="node.defaultExpression?.operandMode || 'FIXED'"
              @change="defaultExpressionText($event, 'operandMode')"
            >
              <option value="FIXED">{{ $t('forms.builder.inspector.defaultFixedValue') }}</option>
              <option value="FIELD">{{ $t('forms.builder.inspector.defaultAnotherField') }}</option>
            </select>
          </label>
        </div>
        <label
          v-if="node.defaultExpression?.operandMode === 'FIELD'"
          class="semantic-field"
        >
          <span class="semantic-field-label">
            {{ $t('forms.builder.inspector.defaultOperandField') }}
          </span>
          <select
            class="input"
            :value="node.defaultExpression?.operandPropertyIri || ''"
            @change="defaultExpressionText($event, 'operandPropertyIri')"
          >
            <option
              v-for="property in numericProperties"
              :key="property.iri"
              :value="property.iri"
            >
              {{ property.label }}
            </option>
          </select>
        </label>
        <label
          v-else
          class="semantic-field"
        >
          <span class="semantic-field-label">{{ $t('forms.builder.inspector.defaultFixedValue') }}</span>
          <input
            class="input"
            type="number"
            :value="node.defaultExpression?.operandValue ?? 0"
            @input="defaultExpressionNumber($event, 'operandValue')"
          />
        </label>
        <label class="semantic-field">
          <span class="semantic-field-label">{{ $t('forms.builder.inspector.defaultRounding') }}</span>
          <select
            class="input"
            :value="node.defaultExpression?.roundingMode || 'NONE'"
            @change="defaultExpressionText($event, 'roundingMode')"
          >
            <option value="NONE">{{ $t('forms.builder.inspector.defaultRoundingModes.none') }}</option>
            <option value="HALF_UP">
              {{ $t('forms.builder.inspector.defaultRoundingModes.halfUp') }}
            </option>
            <option value="CEILING">
              {{ $t('forms.builder.inspector.defaultRoundingModes.ceiling') }}
            </option>
            <option value="FLOOR">{{ $t('forms.builder.inspector.defaultRoundingModes.floor') }}</option>
            <option value="DOWN">{{ $t('forms.builder.inspector.defaultRoundingModes.down') }}</option>
          </select>
        </label>
      </template>

      <template v-if="defaultMode === 'DATE_OPERATION'">
        <div class="builder-default-operation-row">
          <label class="semantic-field">
            <span class="semantic-field-label">
              {{ $t('forms.builder.inspector.defaultDateSource') }}
            </span>
            <select
              class="input"
              :value="node.defaultExpression?.dateSource || 'CURRENT'"
              @change="defaultExpressionText($event, 'dateSource')"
            >
              <option value="CURRENT">
                {{ $t('forms.builder.inspector.defaultCurrentDateSource') }}
              </option>
              <option
                v-if="dateProperties.length"
                value="FIELD"
              >
                {{ $t('forms.builder.inspector.defaultAnotherField') }}
              </option>
            </select>
          </label>
          <label class="semantic-field">
            <span class="semantic-field-label">{{ $t('forms.builder.inspector.defaultOperator') }}</span>
            <select
              class="input"
              :value="node.defaultExpression?.operator || 'ADD'"
              @change="defaultExpressionText($event, 'operator')"
            >
              <option value="ADD">{{ $t('forms.builder.inspector.defaultAdd') }}</option>
              <option value="SUBTRACT">{{ $t('forms.builder.inspector.defaultSubtract') }}</option>
            </select>
          </label>
        </div>
        <label
          v-if="node.defaultExpression?.dateSource === 'FIELD'"
          class="semantic-field"
        >
          <span class="semantic-field-label">{{ $t('forms.builder.inspector.defaultSourceField') }}</span>
          <select
            class="input"
            :value="node.defaultExpression?.sourcePropertyIri || ''"
            @change="defaultExpressionText($event, 'sourcePropertyIri')"
          >
            <option
              v-for="property in dateProperties"
              :key="property.iri"
              :value="property.iri"
            >
              {{ property.label }}
            </option>
          </select>
        </label>
        <div class="builder-default-operation-row">
          <label class="semantic-field">
            <span class="semantic-field-label">{{ $t('forms.builder.inspector.defaultAmount') }}</span>
            <select
              class="input"
              :value="node.defaultExpression?.amountMode || 'FIXED'"
              @change="defaultExpressionText($event, 'amountMode')"
            >
              <option value="FIXED">{{ $t('forms.builder.inspector.defaultFixedValue') }}</option>
              <option
                v-if="numericProperties.length"
                value="FIELD"
              >
                {{ $t('forms.builder.inspector.defaultAnotherField') }}
              </option>
            </select>
          </label>
          <label class="semantic-field">
            <span class="semantic-field-label">{{ $t('forms.builder.inspector.defaultUnit') }}</span>
            <select
              class="input"
              :value="node.defaultExpression?.dateUnit || defaultDateUnit()"
              @change="defaultExpressionText($event, 'dateUnit')"
            >
              <option
                v-if="defaultInputKind === 'datetime-local'"
                value="MINUTES"
              >
                {{ $t('forms.builder.inspector.defaultUnits.minutes') }}
              </option>
              <option
                v-if="defaultInputKind === 'datetime-local'"
                value="HOURS"
              >
                {{ $t('forms.builder.inspector.defaultUnits.hours') }}
              </option>
              <option value="DAYS">{{ $t('forms.builder.inspector.defaultUnits.days') }}</option>
              <option value="WEEKS">{{ $t('forms.builder.inspector.defaultUnits.weeks') }}</option>
              <option value="MONTHS">{{ $t('forms.builder.inspector.defaultUnits.months') }}</option>
              <option value="YEARS">{{ $t('forms.builder.inspector.defaultUnits.years') }}</option>
            </select>
          </label>
        </div>
        <label
          v-if="node.defaultExpression?.amountMode === 'FIELD'"
          class="semantic-field"
        >
          <span class="semantic-field-label">{{ $t('forms.builder.inspector.defaultAmountField') }}</span>
          <select
            class="input"
            :value="node.defaultExpression?.amountPropertyIri || ''"
            @change="defaultExpressionText($event, 'amountPropertyIri')"
          >
            <option
              v-for="property in numericProperties"
              :key="property.iri"
              :value="property.iri"
            >
              {{ property.label }}
            </option>
          </select>
        </label>
        <label
          v-else
          class="semantic-field"
        >
          <span class="semantic-field-label">{{ $t('forms.builder.inspector.defaultAmount') }}</span>
          <input
            class="input"
            type="number"
            :value="node.defaultExpression?.amountValue ?? 1"
            @input="defaultExpressionNumber($event, 'amountValue')"
          />
        </label>
      </template>

      <p
        v-if="defaultMode !== 'FIXED'"
        class="builder-default-help"
      >
        {{ $t('forms.builder.inspector.defaultDynamicHelp') }}
      </p>
    </template>
  </fieldset>
</template>

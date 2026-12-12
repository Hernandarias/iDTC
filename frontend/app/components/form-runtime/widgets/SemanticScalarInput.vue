<script setup lang="ts">
import type { FormRendererMode } from '~/types/forms'
import type { SemanticLiteral, SemanticPropertyDescriptor, SemanticValueSubmission } from '~/types/semantic'
import { semanticScalarInputKind } from '~/utils/semantic-input'

const props = defineProps<{
  modelValue: SemanticValueSubmission[]
  descriptor: SemanticPropertyDescriptor
  inputId: string
  mode: FormRendererMode
  disabled?: boolean
}>()

const emit = defineEmits<{
  'update:modelValue': [value: SemanticValueSubmission[]]
}>()

const contentLanguage = useFormContentLanguage()
const rt = useFormRuntimeTranslation()
const editingIndex = ref<number | null>(null)
const draftTemporalValues = ref<Record<number, string>>({})
const literalValues = computed(() => {
  const values: SemanticLiteral[] = []
  for (const value of props.modelValue) {
    if (value.kind === 'LITERAL') {
      values.push(value.literal)
    }
  }
  return values
})
const inputKind = computed(() => semanticScalarInputKind(props.descriptor))
const isTemporalInput = computed(() => inputKind.value === 'date' || inputKind.value === 'datetime-local')
const isReadOnly = computed(
  () =>
    props.mode === 'read' ||
    props.disabled ||
    props.descriptor.systemManaged ||
    props.descriptor.editable === false,
)
const isMultiple = computed(() => props.descriptor.multiple || (props.descriptor.maxCount ?? 1) > 1)
const canAddValue = computed(() => {
  const maxCount = props.descriptor.maxCount
  return maxCount === null || maxCount === undefined || literalValues.value.length < maxCount
})
const inputType = computed(() => {
  if (inputKind.value === 'date' || inputKind.value === 'datetime-local') {
    return inputKind.value
  }
  if (inputKind.value === 'url' || inputKind.value === 'file-reference') {
    return 'url'
  }
  if (inputKind.value === 'number') {
    return 'number'
  }
  return 'text'
})

const inputStep = computed<number | 'any' | undefined>(() => {
  if (inputKind.value === 'number') {
    const datatype = props.descriptor.datatype ?? ''
    if (datatype.endsWith('#decimal') || datatype.endsWith('#double') || datatype.endsWith('#float')) {
      return 'any'
    }
    return 1
  }
  return undefined
})
const inputMin = computed<string | number | undefined>(() => {
  if (props.descriptor.minInclusive !== null && props.descriptor.minInclusive !== undefined) {
    return props.descriptor.minInclusive
  }
  if (inputType.value === 'date') {
    return '1900-01-01'
  }
  if (inputType.value === 'datetime-local') {
    return '1900-01-01T00:00'
  }
  return undefined
})
const inputMax = computed<string | number | undefined>(() => {
  if (props.descriptor.maxInclusive !== null && props.descriptor.maxInclusive !== undefined) {
    return props.descriptor.maxInclusive
  }
  if (inputType.value === 'date') {
    return '9999-12-31'
  }
  if (inputType.value === 'datetime-local') {
    return '9999-12-31T23:59'
  }
  return undefined
})
const inputMode = computed<'url' | undefined>(() => {
  if (inputType.value === 'url') {
    return 'url'
  }
  return undefined
})
const inputPlaceholder = computed<string | undefined>(() => {
  if (inputType.value === 'url') {
    return 'https://'
  }
  return undefined
})

function handleInput(index: number, event: Event): void {
  if (isTemporalInput.value) {
    return
  }
  updateValue(index, event)
}

function handleChange(index: number, event: Event): void {
  if (!isTemporalInput.value) {
    return
  }
  const target = event.target as HTMLInputElement
  if (editingIndex.value === index) {
    draftTemporalValues.value = { ...draftTemporalValues.value, [index]: target.value }
  }
  updateValue(index, event)
}

function handleFocus(index: number, value: SemanticLiteral): void {
  if (!isTemporalInput.value) {
    return
  }
  editingIndex.value = index
  draftTemporalValues.value = {
    ...draftTemporalValues.value,
    [index]: String(inputValue(value)),
  }
}

function handleBlur(index: number, event: Event): void {
  if (!isTemporalInput.value) {
    return
  }
  const target = event.target as HTMLInputElement
  const currentStored = String(inputValue(literalValues.value[index] ?? ''))
  if (target.value !== currentStored) {
    updateValue(index, event)
  }
  if (editingIndex.value === index) {
    editingIndex.value = null
  }
  const rest = { ...draftTemporalValues.value }
  Reflect.deleteProperty(rest, index)
  draftTemporalValues.value = rest
}

function updateValue(index: number, event: Event): void {
  const target = event.target as HTMLInputElement | HTMLTextAreaElement
  const next = [...literalValues.value]
  if (inputKind.value === 'boolean') {
    next[index] = (target as HTMLInputElement).checked
  } else if (inputKind.value === 'number') {
    if (target.value === '') {
      next.splice(index, 1)
    } else {
      next[index] = Number(target.value)
    }
  } else if (inputKind.value === 'datetime-local') {
    if (target.value === '') {
      next.splice(index, 1)
    } else {
      next[index] = localDateTimeToIso(target.value)
    }
  } else {
    //un valor vacío elimina el dato en lugar de guardar un texto vacío
    if (target.value === '') {
      next.splice(index, 1)
    } else {
      next[index] = target.value
    }
  }
  emitLiterals(next)
}

function addValue(): void {
  if (!canAddValue.value) {
    return
  }
  let empty: SemanticLiteral = ''
  if (inputKind.value === 'boolean') {
    empty = false
  } else if (inputKind.value === 'number') {
    empty = 0
  }
  emitLiterals([...literalValues.value, empty])
}

function removeValue(index: number): void {
  emitLiterals(literalValues.value.filter((_, valueIndex) => valueIndex !== index))
}

function emitLiterals(values: SemanticLiteral[]): void {
  emit(
    'update:modelValue',
    values.map((literal) => ({ kind: 'LITERAL', literal })),
  )
}

function displayValue(value: SemanticLiteral): string {
  if (typeof value === 'boolean') {
    if (value) {
      return rt('forms.runtime.yes')
    }
    return rt('forms.runtime.no')
  }
  if (inputKind.value === 'datetime-local' && typeof value === 'string') {
    const parsed = new Date(value)
    if (!Number.isNaN(parsed.getTime())) {
      return new Intl.DateTimeFormat(contentLanguage.value || undefined, {
        dateStyle: 'short',
        timeStyle: 'short',
      }).format(parsed)
    }
  }
  if (inputKind.value === 'date' && typeof value === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(value)) {
    const parsed = new Date(`${value}T12:00:00`)
    if (!Number.isNaN(parsed.getTime())) {
      return new Intl.DateTimeFormat(contentLanguage.value || undefined, {
        dateStyle: 'short',
      }).format(parsed)
    }
  }
  return String(value)
}

function boundInputValue(index: number, value: SemanticLiteral): SemanticLiteral {
  if (isTemporalInput.value && editingIndex.value === index && index in draftTemporalValues.value) {
    return draftTemporalValues.value[index] ?? ''
  }
  return inputValue(value)
}

function inputValue(value: SemanticLiteral): SemanticLiteral {
  if (inputKind.value !== 'datetime-local' || typeof value !== 'string') {
    return value
  }
  const parsed = new Date(value)
  if (Number.isNaN(parsed.getTime())) {
    return value
  }
  const local = new Date(parsed.getTime() - parsed.getTimezoneOffset() * 60_000)
  return local.toISOString().slice(0, 16)
}

function localDateTimeToIso(value: string): string {
  const parsed = new Date(value)
  if (Number.isNaN(parsed.getTime())) {
    return value
  }
  return parsed.toISOString()
}
</script>

<template>
  <template v-if="mode === 'read'">
    <div class="form-value-read">
      <template v-if="literalValues.length">
        <p
          v-for="(value, index) in literalValues"
          :key="index"
        >
          {{ displayValue(value) }}
        </p>
      </template>
      <span v-else>{{ rt('forms.runtime.notDefined') }}</span>
    </div>
  </template>

  <template v-else>
    <div
      v-if="inputKind === 'boolean' && !isMultiple"
      class="semantic-boolean-control"
    >
      <label
        :for="inputId"
        class="semantic-switch-row"
      >
        <input
          :id="inputId"
          type="checkbox"
          :checked="Boolean(literalValues[0])"
          :disabled="isReadOnly"
          @change="updateValue(0, $event)"
        />
        <span class="semantic-switch" />
        <span>
          <template v-if="literalValues[0]">{{ rt('forms.runtime.yes') }}</template>
          <template v-else>{{ rt('forms.runtime.no') }}</template>
        </span>
      </label>
    </div>

    <div
      v-else-if="isMultiple"
      class="form-repeated-values"
    >
      <div
        v-for="(value, index) in literalValues"
        :key="index"
        class="form-repeated-value-row"
      >
        <textarea
          v-if="inputKind === 'textarea'"
          :id="`${inputId}-${index}`"
          class="textarea compact-textarea"
          :value="String(value)"
          :disabled="isReadOnly"
          :maxlength="descriptor.maxLength || undefined"
          @input="updateValue(index, $event)"
        />
        <input
          v-else
          :id="`${inputId}-${index}`"
          class="input"
          :type="inputType"
          :value="boundInputValue(index, value)"
          :disabled="isReadOnly"
          :step="inputStep"
          :min="inputMin"
          :max="inputMax"
          :minlength="descriptor.minLength ?? undefined"
          :maxlength="descriptor.maxLength || undefined"
          :pattern="descriptor.pattern || undefined"
          @input="handleInput(index, $event)"
          @change="handleChange(index, $event)"
          @focus="handleFocus(index, value)"
          @blur="handleBlur(index, $event)"
        />
        <button
          v-if="!isReadOnly"
          class="icon-btn danger-text"
          type="button"
          :aria-label="rt('forms.runtime.removeValue')"
          @click="removeValue(index)"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            close
          </span>
        </button>
      </div>
      <button
        v-if="!isReadOnly && canAddValue"
        class="form-inline-add"
        type="button"
        @click="addValue"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          add
        </span>
        {{ rt('forms.runtime.addValue') }}
      </button>
    </div>

    <textarea
      v-else-if="inputKind === 'textarea'"
      :id="inputId"
      class="textarea"
      :value="String(literalValues[0] ?? '')"
      :disabled="isReadOnly"
      :maxlength="descriptor.maxLength || undefined"
      @input="updateValue(0, $event)"
    />

    <input
      v-else
      :id="inputId"
      class="input"
      :type="inputType"
      :value="boundInputValue(0, literalValues[0] ?? '')"
      :disabled="isReadOnly"
      :step="inputStep"
      :inputmode="inputMode"
      :placeholder="inputPlaceholder"
      :min="inputMin"
      :max="inputMax"
      :minlength="descriptor.minLength ?? undefined"
      :maxlength="descriptor.maxLength ?? undefined"
      :pattern="descriptor.pattern || undefined"
      @input="handleInput(0, $event)"
      @change="handleChange(0, $event)"
      @focus="handleFocus(0, literalValues[0] ?? '')"
      @blur="handleBlur(0, $event)"
    />
  </template>
</template>

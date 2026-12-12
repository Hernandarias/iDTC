<script setup lang="ts">
import type { FormRendererMode } from '~/types/forms'
import type { SemanticOption, SemanticPropertyDescriptor, SemanticValueSubmission } from '~/types/semantic'
import { semanticInputHint, semanticScalarInputKind } from '~/utils/semantic-input'

const props = defineProps<{
  modelValue: SemanticValueSubmission[]
  descriptor: SemanticPropertyDescriptor
  inputId: string
  mode: FormRendererMode
  disabled?: boolean
  options?: SemanticOption[]
}>()

const emit = defineEmits<{
  'update:modelValue': [value: SemanticValueSubmission[]]
}>()

const rt = useFormRuntimeTranslation()
const choiceOptions = computed(() => {
  if (props.options !== undefined) {
    return props.options
  }
  return props.descriptor.options
})
const isReference = computed(() => props.descriptor.kind === 'OBJECT')
const isMultiple = computed(() => props.descriptor.multiple || (props.descriptor.maxCount ?? 1) > 1)
const isReadOnly = computed(() => props.mode === 'read' || props.disabled)
const selected = computed(() =>
  props.modelValue.flatMap((value) => {
    if (value.kind === 'REFERENCE') {
      return [value.referenceIri]
    }
    if (value.kind === 'LITERAL') {
      return [String(value.literal)]
    }
    return []
  }),
)
const inputHint = computed(() => semanticInputHint(props.descriptor.suggestedWidget))
const useCombobox = computed(() => inputHint.value.includes('combobox'))
const isRadio = computed(() => inputHint.value.includes('radio'))
const isBooleanCheckbox = computed(
  () =>
    inputHint.value.includes('checkbox') &&
    choiceOptions.value.length === 0 &&
    semanticScalarInputKind(props.descriptor) === 'boolean',
)

function updateSingle(value: string): void {
  if (value) {
    emitValues([value])
    return
  }
  emitValues([])
}

function updateSelect(event: Event): void {
  updateSingle((event.target as HTMLSelectElement).value)
}

function toggle(value: string): void {
  const values = new Set(selected.value)
  if (values.has(value)) {
    values.delete(value)
  } else {
    values.add(value)
  }
  emitValues([...values])
}

function updateBoolean(event: Event): void {
  emit('update:modelValue', [
    {
      kind: 'LITERAL',
      literal: (event.target as HTMLInputElement).checked,
    },
  ])
}

function emitValues(values: string[]): void {
  emit(
    'update:modelValue',
    values.map((value) => {
      if (isReference.value) {
        return { kind: 'REFERENCE', referenceIri: value }
      }
      return { kind: 'LITERAL', literal: value }
    }),
  )
}

function labelFor(value: string): string {
  return choiceOptions.value.find((option) => option.value === value || option.iri === value)?.label || value
}
</script>

<template>
  <div
    v-if="mode === 'read'"
    class="form-value-read"
  >
    <template v-if="selected.length">
      <p
        v-for="value in selected"
        :key="value"
      >
        {{ labelFor(value) }}
      </p>
    </template>
    <span v-else>{{ rt('forms.runtime.notDefined') }}</span>
  </div>

  <label
    v-else-if="isBooleanCheckbox"
    class="form-choice-option form-choice-boolean"
  >
    <input
      :id="inputId"
      type="checkbox"
      :checked="selected[0] === 'true'"
      :disabled="isReadOnly"
      @change="updateBoolean"
    />
    <span
      class="material-symbols-rounded"
      aria-hidden="true"
    >
      check_circle
    </span>
    <span v-if="selected[0] === 'true'">{{ rt('forms.runtime.yes') }}</span>
    <span v-else>{{ rt('forms.runtime.no') }}</span>
  </label>

  <div
    v-else-if="isMultiple"
    class="form-choice-grid"
  >
    <label
      v-for="option in choiceOptions"
      :key="option.iri || option.value"
      class="form-choice-option"
      :class="{ selected: selected.includes(option.iri || option.value) }"
      :title="option.label"
    >
      <input
        type="checkbox"
        :checked="selected.includes(option.iri || option.value)"
        :disabled="isReadOnly"
        @change="toggle(option.iri || option.value)"
      />
      <span
        class="material-symbols-rounded"
        aria-hidden="true"
      >
        check_circle
      </span>
      <span>
        {{ option.label }}
        <small
          v-if="option.description"
          class="form-choice-description"
        >
          {{ option.description }}
        </small>
      </span>
    </label>
    <p
      v-if="!choiceOptions.length"
      class="form-inline-note"
    >
      {{ rt('forms.runtime.noOptions') }}
    </p>
  </div>

  <div
    v-else-if="isRadio"
    class="form-choice-grid"
  >
    <label
      v-for="option in choiceOptions"
      :key="option.iri || option.value"
      class="form-choice-option"
      :class="{ selected: selected[0] === (option.iri || option.value) }"
      :title="option.label"
    >
      <input
        :name="inputId"
        type="radio"
        :value="option.iri || option.value"
        :checked="selected[0] === (option.iri || option.value)"
        :disabled="isReadOnly"
        @change="updateSingle(option.iri || option.value)"
      />
      <span
        class="material-symbols-rounded"
        aria-hidden="true"
      >
        radio_button_checked
      </span>
      <span>
        {{ option.label }}
        <small
          v-if="option.description"
          class="form-choice-description"
        >
          {{ option.description }}
        </small>
      </span>
    </label>
    <p
      v-if="!choiceOptions.length"
      class="form-inline-note"
    >
      {{ rt('forms.runtime.noOptions') }}
    </p>
  </div>

  <CatalogCombobox
    v-else-if="useCombobox"
    :model-value="selected[0] || ''"
    :options="choiceOptions"
    :allow-custom="false"
    :input-id="inputId"
    :placeholder="rt('forms.runtime.select')"
    :disabled="isReadOnly"
    @update:model-value="updateSingle"
  />

  <select
    v-else
    :id="inputId"
    class="input"
    :value="selected[0] || ''"
    :disabled="isReadOnly"
    @change="updateSelect"
  >
    <option value="">{{ rt('forms.runtime.select') }}</option>
    <option
      v-for="option in choiceOptions"
      :key="option.iri || option.value"
      :value="option.iri || option.value"
      :title="option.description || undefined"
    >
      {{ option.label }}
    </option>
  </select>
</template>

<style scoped>
.form-choice-description {
  display: block;
  margin-top: 3px;
  color: var(--muted);
  font-weight: 600;
}
</style>

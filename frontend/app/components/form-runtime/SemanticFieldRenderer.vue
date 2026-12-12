<script setup lang="ts">
import type { CompiledFormNode, FormIssue, FormRendererMode } from '~/types/forms'
import type { SemanticOption, SemanticValueSubmission } from '~/types/semantic'
import { localizedNodeDescription, localizedNodeTitle } from '~/utils/form-node-localization'
import { usesSemanticChoiceInput } from '~/utils/semantic-input'

import SemanticChoiceInput from './widgets/SemanticChoiceInput.vue'
import SemanticScalarInput from './widgets/SemanticScalarInput.vue'

const props = defineProps<{
  node: CompiledFormNode
  modelValue: SemanticValueSubmission[]
  mode: FormRendererMode
  disabled?: boolean
  issues?: FormIssue[]
  options?: SemanticOption[]
}>()

const emit = defineEmits<{
  'update:modelValue': [value: SemanticValueSubmission[]]
}>()

const descriptor = computed(() => props.node.semantic)
const contentLanguage = useFormContentLanguage()
const rt = useFormRuntimeTranslation()
const inputId = computed(() => `semantic-field-${props.node.key.replace(/[^a-zA-Z0-9_-]/g, '-')}`)
const fieldLabel = computed(
  () => localizedNodeTitle(props.node, contentLanguage.value) || descriptor.value?.label || '',
)
const fieldDescription = computed(
  () => localizedNodeDescription(props.node, contentLanguage.value) || descriptor.value?.description || '',
)
const nodeIssues = computed(() =>
  (props.issues || []).filter(
    (issue) =>
      issue.nodeKey === props.node.key || (!issue.nodeKey && issue.propertyIri === props.node.propertyIri),
  ),
)
const usesChoices = computed(() => Boolean(descriptor.value && usesSemanticChoiceInput(descriptor.value)))
const interactionDisabled = computed(() =>
  Boolean(
    props.disabled ||
    props.node.readOnly ||
    props.node.managedBySystem ||
    descriptor.value?.systemManaged ||
    descriptor.value?.editable === false,
  ),
)
</script>

<template>
  <div
    v-if="descriptor"
    class="semantic-field"
    :class="{
      'form-field-invalid': nodeIssues.some((issue) => issue.severity === 'VIOLATION'),
      'form-field-read': mode === 'read',
    }"
  >
    <label
      class="semantic-field-label"
      :for="inputId"
    >
      {{ fieldLabel }}
      <em
        v-if="descriptor.required"
        aria-hidden="true"
      >
        *
      </em>
      <span
        v-if="descriptor.required"
        class="sr-only"
      >
        {{ rt('forms.runtime.required') }}
      </span>
    </label>

    <SemanticChoiceInput
      v-if="usesChoices"
      :model-value="modelValue"
      :descriptor="descriptor"
      :input-id="inputId"
      :mode="mode"
      :disabled="interactionDisabled"
      :options="options"
      @update:model-value="emit('update:modelValue', $event)"
    />
    <SemanticScalarInput
      v-else
      :model-value="modelValue"
      :descriptor="descriptor"
      :input-id="inputId"
      :mode="mode"
      :disabled="interactionDisabled"
      @update:model-value="emit('update:modelValue', $event)"
    />
    <small v-if="fieldDescription"><FormRichText :text="fieldDescription" /></small>
    <ul
      v-if="nodeIssues.length"
      class="form-field-issues"
      role="alert"
    >
      <li
        v-for="issue in nodeIssues"
        :key="`${issue.code}-${issue.message}`"
      >
        {{ issue.message }}
      </li>
    </ul>
  </div>
  <p
    v-else
    class="form-inline-note"
  >
    {{ rt('forms.runtime.unavailableField') }}
  </p>
</template>

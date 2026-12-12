<script setup lang="ts">
import type { SemanticOption } from '~/types/semantic'

const props = withDefaults(
  defineProps<{
    modelValue: string
    options: SemanticOption[]
    allowCustom: boolean
    inputId: string
    placeholder: string
    required?: boolean
    disabled?: boolean
  }>(),
  {
    required: false,
    disabled: false,
  },
)

const emit = defineEmits<{
  'update:modelValue': [value: string]
  select: [value: string]
}>()

const rt = useFormRuntimeTranslation()

const { t } = useI18n()
const root = ref<HTMLElement | null>(null)
const input = ref<HTMLInputElement | null>(null)
const query = ref(displayValue(props.modelValue))
const open = ref(false)
const canOfferCustomOption = computed(() => {
  const value = query.value.trim().toLocaleLowerCase()
  return (
    props.allowCustom &&
    value.length > 0 &&
    !props.options.some((option) => option.label.toLocaleLowerCase() === value)
  )
})

const filtered = computed(() => {
  const search = query.value.trim().toLocaleLowerCase()
  let matches = props.options
  if (search) {
    matches = props.options.filter(
      (option) =>
        option.label.toLocaleLowerCase().includes(search) ||
        option.value.toLocaleLowerCase().includes(search),
    )
  }
  return matches.slice(0, 8)
})

watch(
  () => props.modelValue,
  (value) => {
    query.value = displayValue(value)
    syncValidity()
  },
)

watch(
  () => props.options,
  () => {
    query.value = displayValue(props.modelValue)
    syncValidity()
  },
  { deep: true },
)

function displayValue(value: string) {
  return props.options.find((option) => option.value === value)?.label || value || ''
}

function onInput(event: Event) {
  query.value = (event.target as HTMLInputElement).value
  open.value = true
  const exact = props.options.find(
    (option) =>
      option.label.toLocaleLowerCase() === query.value.trim().toLocaleLowerCase() ||
      option.value.toLocaleLowerCase() === query.value.trim().toLocaleLowerCase(),
  )
  let value = exact?.value || ''
  if (props.allowCustom) {
    value = query.value
  }
  emit('update:modelValue', value)
  syncValidity()
}

function choose(option: SemanticOption) {
  query.value = option.label
  emit('update:modelValue', option.value)
  emit('select', option.value)
  open.value = false
  syncValidity()
}

function commit() {
  const value = query.value.trim()
  if (!value) {
    return
  }
  const exact = props.options.find(
    (option) =>
      option.label.toLocaleLowerCase() === value.toLocaleLowerCase() ||
      option.value.toLocaleLowerCase() === value.toLocaleLowerCase(),
  )
  if (exact) {
    choose(exact)
    return
  }
  if (props.allowCustom) {
    query.value = value
    emit('update:modelValue', value)
    emit('select', value)
    open.value = false
  }
  syncValidity()
}

function syncValidity() {
  if (!input.value) {
    return
  }
  const validSelection =
    props.allowCustom ||
    !query.value.trim() ||
    props.options.some((option) => option.value === props.modelValue)
  let message = t('programs.teacher.form.chooseListedOption')
  if (validSelection) {
    message = ''
  }
  input.value.setCustomValidity(message)
}

function closeLater() {
  window.setTimeout(() => {
    open.value = false
  }, 120)
}

function outsideClick(event: MouseEvent) {
  if (!root.value?.contains(event.target as Node)) {
    open.value = false
  }
}

onMounted(() => {
  document.addEventListener('mousedown', outsideClick)
  syncValidity()
})

onBeforeUnmount(() => document.removeEventListener('mousedown', outsideClick))
</script>

<template>
  <div
    ref="root"
    class="catalog-combobox"
    :class="{ open }"
  >
    <div class="catalog-combobox-control">
      <input
        :id="inputId"
        ref="input"
        class="input"
        :value="query"
        :placeholder="placeholder"
        :required="required"
        :disabled="disabled"
        role="combobox"
        aria-autocomplete="list"
        :aria-expanded="open"
        :aria-controls="`${inputId}-listbox`"
        autocomplete="off"
        @input="onInput"
        @focus="open = true"
        @blur="closeLater"
        @keydown.enter.prevent="commit"
        @keydown.escape="open = false"
      />
      <button
        type="button"
        tabindex="-1"
        :disabled="disabled"
        :aria-label="rt('programs.teacher.form.showOptions')"
        @click="open = !open"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          expand_more
        </span>
      </button>
    </div>
    <div
      v-if="open && (filtered.length || (allowCustom && query.trim()))"
      :id="`${inputId}-listbox`"
      class="catalog-options"
      role="listbox"
    >
      <button
        v-for="option in filtered"
        :key="option.value"
        type="button"
        role="option"
        :aria-selected="option.value === modelValue"
        @mousedown.prevent="choose(option)"
      >
        <span>{{ option.label }}</span>
        <span
          v-if="option.value === modelValue"
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          check
        </span>
      </button>
      <button
        v-if="canOfferCustomOption"
        type="button"
        class="custom-option"
        @mousedown.prevent="commit"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          add
        </span>
        {{ rt('programs.teacher.form.useCustomOption', { option: query.trim() }) }}
      </button>
    </div>
  </div>
</template>

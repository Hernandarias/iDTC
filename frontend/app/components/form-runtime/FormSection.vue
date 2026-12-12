<script setup lang="ts">
import type { CompiledFormNode, FormRendererMode } from '~/types/forms'
import { localizedNodeDescription, localizedNodeTitle } from '~/utils/form-node-localization'

const props = defineProps<{
  node: CompiledFormNode
  mode: FormRendererMode
}>()

const emit = defineEmits<{
  'toggle-collapse': [collapsed: boolean]
}>()

const collapsed = ref(Boolean(props.node.initiallyCollapsed))
const contentLanguage = useFormContentLanguage()
const rt = useFormRuntimeTranslation()
const title = computed(() => localizedNodeTitle(props.node, contentLanguage.value))
const description = computed(() => localizedNodeDescription(props.node, contentLanguage.value))
const collapseLabel = computed(() => {
  if (collapsed.value) {
    return rt('forms.runtime.expandSection')
  }
  return rt('forms.runtime.collapseSection')
})
const collapseIcon = computed(() => {
  if (collapsed.value) {
    return 'expand_more'
  }
  return 'expand_less'
})

watch(
  () => props.node.initiallyCollapsed,
  (value) => {
    collapsed.value = Boolean(value)
  },
)

function toggleCollapsed(): void {
  collapsed.value = !collapsed.value
  if (props.mode === 'builder') {
    emit('toggle-collapse', collapsed.value)
  }
}
</script>

<template>
  <section
    class="form-runtime-section"
    :class="{ 'is-collapsed': collapsed }"
  >
    <header
      v-if="title || description || node.collapsible"
      class="ontology-subsection-head"
    >
      <div>
        <h3 v-if="title">{{ title }}</h3>
        <p v-if="description"><FormRichText :text="description" /></p>
      </div>
      <button
        v-if="node.collapsible"
        class="icon-btn"
        type="button"
        :aria-expanded="!collapsed"
        :aria-label="collapseLabel"
        @click.stop="toggleCollapsed"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          {{ collapseIcon }}
        </span>
      </button>
    </header>
    <div
      v-show="!collapsed"
      class="form-runtime-section-content"
    >
      <slot />
    </div>
  </section>
</template>

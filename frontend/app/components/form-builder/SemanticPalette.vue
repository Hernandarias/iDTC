<script setup lang="ts">
import type { FormNodeType } from '~/types/forms'
import type { SemanticPropertyDescriptor } from '~/types/semantic'
import { announceFormBuilderDragEnd, announceFormBuilderDragStart } from '~/utils/form-builder-drag'
import { semanticScalarInputKind } from '~/utils/semantic-input'

const props = defineProps<{
  properties: SemanticPropertyDescriptor[]
  usedIris: Set<string>
  baseIris: Set<string>
  contextLabel: string
}>()

const search = ref('')
const { t } = useI18n()
const pendingRequiredIris = computed(
  () =>
    new Set(
      props.properties
        .filter(
          (property) =>
            property.required &&
            property.editable !== false &&
            !property.systemManaged &&
            !props.usedIris.has(property.iri),
        )
        .map((property) => property.iri),
    ),
)
const filtered = computed(() => {
  const query = search.value.trim().toLocaleLowerCase()
  return props.properties.filter((property) => {
    if (!query) {
      return true
    }
    return (
      property.label.toLocaleLowerCase().includes(query) ||
      (property.description || '').toLocaleLowerCase().includes(query)
    )
  })
})
const categories = computed(() => {
  const base = filtered.value.filter((property) => props.baseIris.has(property.iri))
  const additional = filtered.value.filter((property) => !base.includes(property))
  return [
    {
      key: 'base',
      label: t('forms.builder.palette.base'),
      description: t('forms.builder.palette.baseHelp'),
      properties: base,
    },
    {
      key: 'additional',
      label: t('forms.builder.palette.additional'),
      description: t('forms.builder.palette.additionalHelp'),
      properties: additional,
    },
  ].filter((category) => category.properties.length)
})

function friendlyType(property: SemanticPropertyDescriptor): string {
  if (property.kind === 'OBJECT') {
    return (
      property.allowedClasses
        ?.map((option) => option.label)
        .slice(0, 2)
        .join(', ') || t('forms.builder.types.related')
    )
  }
  if (property.options.length) {
    return t('forms.builder.types.choice')
  }
  const inputKind = semanticScalarInputKind(property)
  if (inputKind === 'textarea') {
    return t('forms.builder.types.longText')
  }
  if (inputKind === 'file-reference') {
    return t('forms.builder.types.file')
  }
  if (inputKind === 'url') {
    return t('forms.builder.types.link')
  }
  if (inputKind === 'date' || inputKind === 'datetime-local') {
    return t('forms.builder.types.date')
  }
  if (inputKind === 'number') {
    return t('forms.builder.types.number')
  }
  if (inputKind === 'boolean') {
    return t('forms.builder.types.boolean')
  }
  return t('forms.builder.types.text')
}

function startDrag(event: DragEvent, property: SemanticPropertyDescriptor): void {
  if (props.usedIris.has(property.iri)) {
    event.preventDefault()
    return
  }
  event.dataTransfer?.setData('text/form-property-iri', property.iri)
  event.dataTransfer?.setData(
    'text/form-property-classes',
    JSON.stringify(property.applicableClassIris || []),
  )
  if (event.dataTransfer) {
    event.dataTransfer.effectAllowed = 'copy'
  }
  announceFormBuilderDragStart({
    kind: 'property',
    propertyIri: property.iri,
    applicableClassIris: property.applicableClassIris || [],
  })
}

function startStructureDrag(
  event: DragEvent,
  type: Extract<FormNodeType, 'TAB' | 'SECTION' | 'GROUP'>,
): void {
  event.dataTransfer?.setData('text/form-node-type', type)
  event.dataTransfer?.setData(`application/x-idtc-${type.toLocaleLowerCase()}`, type)
  if (event.dataTransfer) {
    event.dataTransfer.effectAllowed = 'copy'
  }
  announceFormBuilderDragStart({ kind: 'structure', nodeType: type })
}
</script>

<template>
  <div class="builder-panel-content">
    <header class="builder-panel-head">
      <span
        class="material-symbols-rounded"
        aria-hidden="true"
      >
        account_tree
      </span>
      <div>
        <h2>{{ $t('forms.builder.palette.title') }}</h2>
        <p>{{ contextLabel }}</p>
      </div>
    </header>

    <label class="builder-search">
      <span
        class="material-symbols-rounded"
        aria-hidden="true"
      >
        search
      </span>
      <span class="sr-only">{{ $t('forms.builder.palette.search') }}</span>
      <input
        v-model="search"
        type="search"
        :placeholder="$t('forms.builder.palette.search')"
      />
    </label>

    <p class="builder-palette-drag-note">
      <span
        class="material-symbols-rounded"
        aria-hidden="true"
      >
        drag_indicator
      </span>
      {{ $t('forms.builder.palette.dragOnlyHelp') }}
    </p>

    <div class="builder-structure-actions">
      <strong>{{ $t('forms.builder.palette.structure') }}</strong>
      <div>
        <div
          class="builder-structure-card"
          draggable="true"
          role="listitem"
          :title="$t('forms.builder.palette.structureDragHelp')"
          @dragstart="startStructureDrag($event, 'TAB')"
          @dragend="announceFormBuilderDragEnd"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            tab
          </span>
          {{ $t('forms.builder.nodes.tab') }}
        </div>
        <div
          class="builder-structure-card"
          draggable="true"
          role="listitem"
          :title="$t('forms.builder.palette.structureDragHelp')"
          @dragstart="startStructureDrag($event, 'SECTION')"
          @dragend="announceFormBuilderDragEnd"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            view_agenda
          </span>
          {{ $t('forms.builder.nodes.section') }}
        </div>
        <div
          class="builder-structure-card"
          draggable="true"
          role="listitem"
          :title="$t('forms.builder.palette.structureDragHelp')"
          @dragstart="startStructureDrag($event, 'GROUP')"
          @dragend="announceFormBuilderDragEnd"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            grid_view
          </span>
          {{ $t('forms.builder.nodes.group') }}
        </div>
      </div>
    </div>

    <section
      v-for="category in categories"
      :key="category.key"
      class="builder-palette-section"
    >
      <header class="builder-palette-category-head">
        <h3>{{ category.label }}</h3>
        <small>{{ category.description }}</small>
      </header>
      <div
        v-if="category.properties.some((property) => property.kind === 'DATATYPE')"
        class="builder-palette-kind"
      >
        <h4>{{ $t('forms.builder.palette.fields') }}</h4>
        <div
          v-for="property in category.properties.filter((item) => item.kind === 'DATATYPE')"
          :key="property.iri"
          class="palette-property"
          :class="{ 'is-disabled': usedIris.has(property.iri) }"
          :draggable="!usedIris.has(property.iri)"
          role="listitem"
          :aria-disabled="usedIris.has(property.iri)"
          :aria-label="$t('forms.builder.palette.dragLabel', { label: property.label })"
          :title="$t('forms.builder.palette.dragHelp')"
          @dragstart="startDrag($event, property)"
          @dragend="announceFormBuilderDragEnd"
        >
          <span
            class="palette-property-icon material-symbols-rounded"
            aria-hidden="true"
          >
            text_fields
          </span>
          <span>
            <strong>{{ property.label }}</strong>
            <small>{{ property.description }}</small>
          </span>
          <span class="palette-badges">
            <em class="type">{{ friendlyType(property) }}</em>
            <em v-if="property.required">{{ $t('forms.builder.required') }}</em>
            <em
              v-if="pendingRequiredIris.has(property.iri)"
              class="pending"
            >
              {{ $t('forms.builder.pending') }}
            </em>
            <em v-if="property.multiple">{{ $t('forms.builder.multiple') }}</em>
            <em v-if="property.systemManaged || property.editable === false">
              {{ $t('forms.builder.systemManaged') }}
            </em>
            <em v-if="usedIris.has(property.iri)">{{ $t('forms.builder.used') }}</em>
          </span>
        </div>
      </div>
      <div
        v-if="category.properties.some((property) => property.kind === 'OBJECT')"
        class="builder-palette-kind"
      >
        <h4>{{ $t('forms.builder.palette.relations') }}</h4>
        <div
          v-for="property in category.properties.filter((item) => item.kind === 'OBJECT')"
          :key="property.iri"
          class="palette-property relation"
          :class="{ 'is-disabled': usedIris.has(property.iri) }"
          :draggable="!usedIris.has(property.iri)"
          role="listitem"
          :aria-disabled="usedIris.has(property.iri)"
          :aria-label="$t('forms.builder.palette.dragLabel', { label: property.label })"
          :title="$t('forms.builder.palette.dragHelp')"
          @dragstart="startDrag($event, property)"
          @dragend="announceFormBuilderDragEnd"
        >
          <span
            class="palette-property-icon material-symbols-rounded"
            aria-hidden="true"
          >
            account_tree
          </span>
          <span>
            <strong>{{ property.label }}</strong>
            <small>{{ property.description }}</small>
          </span>
          <span class="palette-badges">
            <em class="type">{{ friendlyType(property) }}</em>
            <em v-if="property.required">{{ $t('forms.builder.required') }}</em>
            <em
              v-if="pendingRequiredIris.has(property.iri)"
              class="pending"
            >
              {{ $t('forms.builder.pending') }}
            </em>
            <em v-if="property.multiple">{{ $t('forms.builder.multiple') }}</em>
            <em v-if="property.systemManaged || property.editable === false">
              {{ $t('forms.builder.systemManaged') }}
            </em>
            <em v-if="usedIris.has(property.iri)">{{ $t('forms.builder.used') }}</em>
          </span>
        </div>
      </div>
    </section>

    <p
      v-if="!filtered.length"
      class="builder-empty-note"
    >
      {{ $t('forms.builder.palette.empty') }}
    </p>
  </div>
</template>

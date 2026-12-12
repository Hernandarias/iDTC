<script setup lang="ts">
import type { CompiledForm, FormNodeType } from '~/types/forms'
import type { SemanticResourceSubmission } from '~/types/semantic'
import {
  buildExportTree,
  collectAllNodeKeys,
  flattenExportTree,
  isNodeDisabled,
  toggleNodeSelection,
} from '~/utils/form-export-tree'
import { exportFormToPdf } from '~/utils/form-pdf-export'

defineOptions({ name: 'FormExportPdfModal' })

const props = withDefaults(
  defineProps<{
    open: boolean
    form: CompiledForm
    submission: SemanticResourceSubmission
    title: string
    subtitle?: string
    resourceId?: string
    status?: string
    author?: string | null
    publishedAt?: string | null
    versionInfo?: string | null
  }>(),
  {
    subtitle: '',
    resourceId: '',
    status: 'DRAFT',
    author: null,
    publishedAt: null,
    versionInfo: null,
  },
)

const emit = defineEmits<{
  'update:open': [value: boolean]
  close: []
}>()

const { t, locale } = useI18n()
const appearance = useRuntimeConfig().public.appearance as Record<string, string>

const tree = computed(() => buildExportTree(props.form.nodes, locale.value, 0, null, t))
const flatTree = computed(() => flattenExportTree(tree.value))
const allKeys = computed(() => collectAllNodeKeys(tree.value))

const selectedKeys = ref<Set<string>>(new Set())
const includeDescriptions = ref(false)
const pageBreakPerTab = ref(false)
const generating = ref(false)

watch(
  () => props.open,
  (isOpen) => {
    if (isOpen) {
      selectedKeys.value = new Set(allKeys.value)
    }
  },
  { immediate: true },
)

const totalCount = computed(() => flatTree.value.length)
const selectedCount = computed(() => {
  let count = 0
  for (const item of flatTree.value) {
    if (selectedKeys.value.has(item.key) && !isItemDisabled(item.key)) {
      count++
    }
  }
  return count
})

function isItemDisabled(key: string): boolean {
  return isNodeDisabled(key, selectedKeys.value, tree.value)
}

function handleToggle(key: string, checked: boolean) {
  selectedKeys.value = toggleNodeSelection(tree.value, selectedKeys.value, key, checked)
}

function selectAll() {
  selectedKeys.value = new Set(allKeys.value)
}

function deselectAll() {
  selectedKeys.value = new Set()
}

function close() {
  emit('update:open', false)
  emit('close')
}

async function generatePdf(action: 'open' | 'download') {
  generating.value = true
  let viewerWindow: Window | undefined
  try {
    if (action === 'open') {
      const opened = window.open('', '_blank')
      if (!opened) {
        throw new Error('El navegador bloqueó la ventana del visor.')
      }
      opened.opener = null
      viewerWindow = opened
    }
    await exportFormToPdf(
      {
        form: props.form,
        submission: props.submission,
        selectedNodeKeys: selectedKeys.value,
        title: props.title,
        subtitle: props.subtitle,
        locale: locale.value,
        t,
        resourceId: props.resourceId,
        includeDescriptions: includeDescriptions.value,
        pageBreakPerTab: pageBreakPerTab.value,
        appearance,
        viewerWindow,
      },
      action,
    )
  } catch (error) {
    viewerWindow?.close()
    console.error('Error exporting PDF:', error)
  } finally {
    generating.value = false
  }
}

function getNodeIcon(type: FormNodeType, icon?: string | null): string {
  if (icon) {
    return icon
  }
  switch (type) {
    case 'TAB':
      return 'tab'
    case 'SECTION':
      return 'folder'
    case 'GROUP':
      return 'view_column'
    case 'PROPERTY':
      return 'edit_note'
    case 'RELATION':
      return 'account_tree'
    default:
      return 'check_box_outline_blank'
  }
}

function getNodeTypeLabel(type: FormNodeType): string {
  switch (type) {
    case 'TAB':
      return t('forms.export.types.TAB')
    case 'SECTION':
      return t('forms.export.types.SECTION')
    case 'GROUP':
      return t('forms.export.types.GROUP')
    case 'PROPERTY':
      return t('forms.export.types.PROPERTY')
    case 'RELATION':
      return t('forms.export.types.RELATION')
    default:
      return ''
  }
}
</script>

<template>
  <AppDialog
    :open="open"
    size="medium"
    :eyebrow="$t('forms.export.eyebrow')"
    :title="$t('forms.export.title')"
    :description="$t('forms.export.help')"
    :close-disabled="generating"
    @close="close"
  >
    <div class="export-pdf-content">
      <div class="export-options-bar">
        <label class="option-toggle-label">
          <input
            v-model="includeDescriptions"
            type="checkbox"
            class="tree-checkbox"
          />
          <span>{{ $t('forms.export.includeDescriptions') }}</span>
        </label>
        <label class="option-toggle-label">
          <input
            v-model="pageBreakPerTab"
            type="checkbox"
            class="tree-checkbox"
          />
          <span>{{ $t('forms.export.pageBreakPerTab') }}</span>
        </label>
      </div>

      <div class="export-selection-toolbar">
        <div class="selection-count">
          {{ $t('forms.export.selectedCount', { selected: selectedCount, total: totalCount }) }}
        </div>
        <div class="selection-actions">
          <button
            class="text-action-btn"
            type="button"
            @click="selectAll"
          >
            <span
              class="material-symbols-rounded"
              aria-hidden="true"
            >
              select_all
            </span>
            {{ $t('forms.export.selectAll') }}
          </button>
          <span class="action-divider">|</span>
          <button
            class="text-action-btn"
            type="button"
            @click="deselectAll"
          >
            <span
              class="material-symbols-rounded"
              aria-hidden="true"
            >
              deselect
            </span>
            {{ $t('forms.export.deselectAll') }}
          </button>
        </div>
      </div>

      <div class="export-tree-container">
        <div
          v-for="item in flatTree"
          :key="item.key"
          class="export-tree-item"
          :class="{
            'is-tab': item.type === 'TAB',
            'is-section': item.type === 'SECTION',
            'is-relation': item.type === 'RELATION',
            'is-disabled': isItemDisabled(item.key),
          }"
          :style="{ paddingLeft: `${item.depth * 1.35 + 0.75}rem` }"
        >
          <label
            class="tree-item-label"
            :class="{ 'cursor-not-allowed opacity-50': isItemDisabled(item.key) }"
          >
            <input
              type="checkbox"
              class="tree-checkbox"
              :checked="selectedKeys.has(item.key) && !isItemDisabled(item.key)"
              :disabled="isItemDisabled(item.key)"
              @change="handleToggle(item.key, ($event.target as HTMLInputElement).checked)"
            />
            <span
              class="material-symbols-rounded tree-item-icon"
              aria-hidden="true"
            >
              {{ getNodeIcon(item.type, item.icon) }}
            </span>
            <span class="tree-item-title">{{ item.title }}</span>
            <span class="tree-item-badge">{{ getNodeTypeLabel(item.type) }}</span>
          </label>
        </div>
      </div>
    </div>

    <template #footer>
      <button
        class="secondary-btn"
        type="button"
        :disabled="generating"
        @click="close"
      >
        {{ $t('common.cancel') }}
      </button>
      <div class="export-primary-actions">
        <button
          class="secondary-btn"
          type="button"
          :disabled="selectedCount === 0 || generating"
          @click="generatePdf('open')"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            open_in_new
          </span>
          {{ $t('forms.export.openViewer') }}
        </button>
        <button
          class="primary-btn"
          type="button"
          :disabled="selectedCount === 0 || generating"
          @click="generatePdf('download')"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            download
          </span>
          {{ $t('forms.export.download') }}
        </button>
      </div>
    </template>
  </AppDialog>
</template>

<style scoped>
.export-pdf-content {
  display: flex;
  flex-direction: column;
  gap: 0.85rem;
}

.export-options-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 1.25rem;
  padding: 0.65rem 0.85rem;
  background-color: var(--bg-secondary);
  border: 1px solid var(--line);
  border-radius: 8px;
}

.option-toggle-label {
  display: inline-flex;
  align-items: center;
  gap: 0.5rem;
  font-size: 0.84rem;
  font-weight: 500;
  color: var(--text);
  cursor: pointer;
}

.export-selection-toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 0.55rem 0.85rem;
  background-color: var(--bg-secondary);
  border: 1px solid var(--line);
  border-radius: 8px;
  font-size: 0.82rem;
  gap: 0.6rem;
  min-width: 0;
}

.selection-count {
  color: var(--text);
  font-size: 0.82rem;
  min-width: 0;
}

.selection-actions {
  display: flex;
  align-items: center;
  gap: 0.5rem;
  min-width: 0;
}

.text-action-btn {
  background: none;
  border: none;
  color: var(--brand-primary);
  font-size: 0.82rem;
  font-weight: 600;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  gap: 0.25rem;
  padding: 0.2rem 0.4rem;
  border-radius: 4px;
  white-space: nowrap;
}

.text-action-btn:hover {
  background-color: color-mix(in srgb, var(--brand-primary) 8%, transparent);
}

.action-divider {
  color: var(--line);
}

.export-tree-container {
  border: 1px solid var(--line);
  border-radius: 8px;
  max-height: 340px;
  overflow-y: auto;
  background: var(--panel);
}

.export-tree-item {
  display: flex;
  align-items: center;
  padding: 0.45rem 0.75rem;
  border-bottom: 1px solid var(--line);
  transition: background-color 0.12s ease;
}

.export-tree-item:last-child {
  border-bottom: none;
}

.export-tree-item:hover:not(.is-disabled) {
  background-color: var(--bg-secondary);
}

.export-tree-item.is-tab {
  background-color: var(--bg-secondary);
  font-weight: 700;
}

.export-tree-item.is-section {
  font-weight: 600;
}

.export-tree-item.is-disabled {
  opacity: 0.45;
}

.tree-item-label {
  display: flex;
  align-items: center;
  width: 100%;
  gap: 0.55rem;
  cursor: pointer;
}

.tree-checkbox {
  width: 16px;
  height: 16px;
  accent-color: var(--brand-primary);
  cursor: pointer;
}

.tree-item-icon {
  font-size: 1.15rem;
  color: var(--muted);
}

.is-tab .tree-item-icon {
  color: var(--brand-primary);
}

.tree-item-title {
  flex: 1;
  font-size: 0.88rem;
  color: var(--text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.tree-item-badge {
  font-size: 0.68rem;
  font-weight: 700;
  text-transform: uppercase;
  letter-spacing: 0.3px;
  padding: 0.15rem 0.45rem;
  border-radius: 4px;
  background-color: var(--bg-secondary);
  color: var(--muted);
  border: 1px solid var(--line);
}

.is-tab .tree-item-badge {
  background-color: var(--brand-primary);
  color: var(--on-brand);
  border-color: var(--brand-primary);
}

.export-primary-actions {
  display: flex;
  align-items: center;
  gap: 0.75rem;
}

@media (width <= 600px) {
  .export-selection-toolbar {
    align-items: stretch;
    flex-direction: column;
  }

  .selection-actions {
    width: 100%;
    justify-content: space-between;
    gap: 0.25rem;
  }

  .selection-actions .text-action-btn {
    min-width: 0;
    flex: 1;
    justify-content: center;
    white-space: normal;
    text-align: center;
  }

  .selection-actions .material-symbols-rounded {
    flex: none;
  }

  .selection-actions .action-divider {
    display: none;
  }
}
</style>

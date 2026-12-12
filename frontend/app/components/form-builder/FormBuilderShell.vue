<script setup lang="ts">
import type { FormSaveState } from '~/types/forms'

const props = defineProps<{
  title: string
  description?: string | null
  saveState: FormSaveState
  canUndo: boolean
  canRedo: boolean
  saving?: boolean
  publishing?: boolean
  issueCount?: number
}>()

const saveStateIcon = computed(() => {
  if (props.saveState === 'saved') {
    return 'cloud_done'
  }
  if (props.saveState === 'error') {
    return 'cloud_off'
  }
  return 'cloud_sync'
})

const emit = defineEmits<{
  back: []
  undo: []
  redo: []
  preview: []
  save: []
  discard: []
  publish: []
  problems: []
}>()
</script>

<template>
  <div class="form-builder-page">
    <header class="form-builder-topbar">
      <button
        class="icon-btn"
        type="button"
        :aria-label="$t('forms.builder.back')"
        @click="emit('back')"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          arrow_back
        </span>
      </button>
      <div class="form-builder-title">
        <span class="eyebrow">{{ $t('forms.builder.eyebrow') }}</span>
        <h1>{{ title }}</h1>
        <p v-if="description">{{ description }}</p>
      </div>
      <span
        class="builder-save-state"
        :class="saveState"
        role="status"
        aria-live="polite"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          {{ saveStateIcon }}
        </span>
        {{ $t(`forms.builder.saveState.${saveState}`) }}
      </span>
      <div class="form-builder-actions">
        <button
          class="icon-btn"
          type="button"
          :disabled="!canUndo"
          :title="$t('forms.builder.undo')"
          @click="emit('undo')"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            undo
          </span>
        </button>
        <button
          class="icon-btn"
          type="button"
          :disabled="!canRedo"
          :title="$t('forms.builder.redo')"
          @click="emit('redo')"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            redo
          </span>
        </button>
        <button
          v-if="issueCount"
          class="secondary-btn builder-issue-button"
          type="button"
          @click="emit('problems')"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            error
          </span>
          {{ $t('forms.builder.problems.count', { count: issueCount }) }}
        </button>
        <button
          class="secondary-btn"
          type="button"
          @click="emit('preview')"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            visibility
          </span>
          {{ $t('forms.builder.preview') }}
        </button>
        <button
          class="secondary-btn"
          type="button"
          :disabled="saving"
          @click="emit('save')"
        >
          <span
            v-if="saving"
            class="spinner brand"
          />
          <span
            v-else
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            save
          </span>
          {{ $t('forms.builder.saveNow') }}
        </button>
        <button
          class="secondary-btn danger-text"
          type="button"
          @click="emit('discard')"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            restart_alt
          </span>
          {{ $t('forms.builder.discard') }}
        </button>
        <button
          class="primary-btn"
          type="button"
          :disabled="publishing"
          @click="emit('publish')"
        >
          <span
            v-if="publishing"
            class="spinner"
          />
          <span
            v-else
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            publish
          </span>
          {{ $t('forms.builder.publish') }}
        </button>
      </div>
    </header>

    <div class="form-builder-grid">
      <aside class="form-builder-panel palette-panel">
        <slot name="palette" />
      </aside>
      <main class="form-builder-canvas-panel">
        <slot name="canvas" />
      </main>
      <aside class="form-builder-panel inspector-panel">
        <slot name="inspector" />
      </aside>
    </div>
  </div>
</template>

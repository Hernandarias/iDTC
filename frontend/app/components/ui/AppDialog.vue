<script setup lang="ts">
type DialogRole = 'dialog' | 'alertdialog'
type DialogSize = 'small' | 'medium' | 'large' | 'wide'
type DialogTone = 'default' | 'danger' | 'warning' | 'success'
type DialogVariant = 'standard' | 'confirmation'

defineOptions({ inheritAttrs: false })

const props = withDefaults(
  defineProps<{
    open: boolean
    title: string
    eyebrow?: string
    description?: string
    icon?: string
    role?: DialogRole
    size?: DialogSize
    tone?: DialogTone
    variant?: DialogVariant
    closeOnBackdrop?: boolean
    closeDisabled?: boolean
    showClose?: boolean
    form?: boolean
  }>(),
  {
    eyebrow: '',
    description: '',
    icon: '',
    role: 'dialog',
    size: 'medium',
    tone: 'default',
    variant: 'standard',
    closeOnBackdrop: true,
    closeDisabled: false,
    showClose: true,
    form: false,
  },
)

const emit = defineEmits<{
  close: []
  submit: []
}>()

const { t } = useI18n()
const titleId = useId()
const dialog = ref<HTMLDialogElement | null>(null)
useOverlayScrollLock(() => props.open)
let previousFocus: HTMLElement | null = null
const contentTag = computed(() => {
  if (props.form) {
    return 'form'
  }
  return 'div'
})

function close(): void {
  if (props.closeDisabled) {
    return
  }
  emit('close')
}

function closeFromBackdrop(): void {
  if (!props.closeOnBackdrop) {
    return
  }
  close()
}

function handleBackdropClick(event: MouseEvent): void {
  const element = dialog.value
  if (!element || event.target !== element) {
    return
  }
  const rect = element.getBoundingClientRect()
  const outside =
    event.clientX < rect.left ||
    event.clientX > rect.right ||
    event.clientY < rect.top ||
    event.clientY > rect.bottom
  if (outside) {
    closeFromBackdrop()
  }
}

function handleCancel(): void {
  if (props.showClose) {
    close()
  }
}

function submit(): void {
  emit('submit')
}

function trapTab(event: KeyboardEvent): void {
  const element = dialog.value
  if (!element) {
    return
  }
  const controls = Array.from(
    element.querySelectorAll<HTMLElement>(
      'button:not([disabled]), input:not([disabled]), select:not([disabled]), textarea:not([disabled]), a[href], [tabindex="0"]',
    ),
  ).filter((element) => element.getClientRects().length > 0)
  const first = controls[0] || element
  const last = controls[controls.length - 1] || element
  if (event.shiftKey && (document.activeElement === first || !element.contains(document.activeElement))) {
    event.preventDefault()
    last.focus()
  } else if (
    !event.shiftKey &&
    (document.activeElement === last || !element.contains(document.activeElement))
  ) {
    event.preventDefault()
    first.focus()
  }
}

async function syncDialogState(open: boolean): Promise<void> {
  if (!import.meta.client) {
    return
  }
  if (open) {
    if (document.activeElement instanceof HTMLElement) {
      previousFocus = document.activeElement
    }
    await nextTick()
    if (!props.open) {
      return
    }
    const element = dialog.value
    if (element && !element.open && typeof element.showModal === 'function') {
      element.showModal()
    }
    const control = element?.querySelector<HTMLElement>(
      '[autofocus], input:not([disabled]), textarea:not([disabled]), select:not([disabled])',
    )
    if (control) {
      control.focus({ preventScroll: true })
    } else {
      element?.focus({ preventScroll: true })
    }
    return
  }
  const element = dialog.value
  if (element?.open && typeof element.close === 'function') {
    element.close()
  }
  previousFocus?.focus({ preventScroll: true })
  previousFocus = null
}

watch(
  () => props.open,
  (open) => {
    void syncDialogState(open)
  },
)
onMounted(() => {
  void syncDialogState(props.open)
})
onBeforeUnmount(() => {
  if (!import.meta.client) {
    return
  }
  if (dialog.value?.open && typeof dialog.value.close === 'function') {
    dialog.value.close()
  }
})
</script>

<template>
  <Teleport to="body">
    <dialog
      v-if="open"
      v-bind="$attrs"
      ref="dialog"
      class="app-dialog"
      :class="[`app-dialog--${size}`, `app-dialog--${variant}`, `app-dialog--${tone}`]"
      :role="role"
      tabindex="-1"
      aria-modal="true"
      :aria-labelledby="titleId"
      @cancel.prevent="handleCancel"
      @click="handleBackdropClick"
      @keydown.tab="trapTab"
    >
      <header
        v-if="variant === 'standard'"
        class="app-dialog-header"
      >
        <div class="app-dialog-heading">
          <span
            v-if="eyebrow"
            class="eyebrow"
          >
            {{ eyebrow }}
          </span>
          <h2 :id="titleId">{{ title }}</h2>
          <p v-if="description">{{ description }}</p>
        </div>
        <div class="app-dialog-header-actions">
          <slot name="header-actions" />
          <button
            v-if="showClose"
            class="icon-btn"
            type="button"
            :disabled="closeDisabled"
            :aria-label="t('common.close')"
            @click="close"
          >
            <span
              class="material-symbols-rounded"
              aria-hidden="true"
            >
              close
            </span>
          </button>
        </div>
      </header>

      <button
        v-else-if="showClose"
        class="icon-btn app-dialog-confirmation-close"
        type="button"
        :disabled="closeDisabled"
        :aria-label="t('common.close')"
        @click="close"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          close
        </span>
      </button>

      <component
        :is="contentTag"
        class="app-dialog-content"
        @submit.prevent="submit"
      >
        <div
          class="app-dialog-body"
          :class="{ 'app-dialog-body--confirmation': variant === 'confirmation' }"
        >
          <template v-if="variant === 'confirmation'">
            <span
              v-if="icon"
              class="dialog-icon material-symbols-rounded"
              :class="tone"
              aria-hidden="true"
            >
              {{ icon }}
            </span>
            <div class="app-dialog-confirmation-copy">
              <h2 :id="titleId">{{ title }}</h2>
              <p v-if="description">{{ description }}</p>
            </div>
          </template>
          <slot />
        </div>
        <footer
          v-if="$slots.footer"
          class="app-dialog-footer"
        >
          <slot name="footer" />
        </footer>
      </component>
    </dialog>
  </Teleport>
</template>

<style scoped>
.app-dialog {
  position: fixed;
  z-index: 500;
  inset: 0;
  width: min(680px, calc(100vw - 32px));
  max-width: calc(100vw - 32px);
  max-height: calc(100dvh - 32px);
  margin: auto;
  padding: 0;
  overflow: hidden;
  border: 1px solid var(--line);
  border-radius: 24px;
  background: var(--panel);
  box-shadow: var(--shadow-strong);
  color: var(--text);
  overscroll-behavior: contain;
  grid-template-columns: minmax(0, 1fr);
  grid-template-rows: auto minmax(0, 1fr);
}

.app-dialog[open] {
  display: grid;
}

.app-dialog::backdrop {
  background: color-mix(in srgb, var(--backdrop) 48%, transparent);
  backdrop-filter: blur(6px);
}

.app-dialog--small {
  width: min(440px, calc(100vw - 32px));
}

.app-dialog--large {
  width: min(920px, calc(100vw - 32px));
}

.app-dialog--wide {
  width: min(1380px, calc(100vw - 32px));
}

.app-dialog-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 20px;
  padding: 18px 20px;
  border-bottom: 1px solid var(--line);
}

.app-dialog-heading {
  display: grid;
  flex: 1 1 auto;
  min-width: 0;
  gap: 4px;
}

.app-dialog-heading h2,
.app-dialog-confirmation-copy h2 {
  margin: 0;
  font-size: 1.5rem;
  font-weight: 900;
  letter-spacing: -0.035em;
  overflow-wrap: anywhere;
}

.app-dialog-heading p,
.app-dialog-confirmation-copy p {
  margin: 2px 0 0;
  color: var(--muted);
  line-height: 1.5;
  overflow-wrap: anywhere;
}

.app-dialog-header-actions {
  display: flex;
  flex: 0 0 auto;
  align-items: center;
  gap: 10px;
}

.app-dialog-content {
  display: grid;
  min-height: 0;
  overflow: hidden;
  margin: 0;
  grid-template-columns: minmax(0, 1fr);
  grid-template-rows: minmax(0, 1fr) auto;
}

.app-dialog-body {
  display: grid;
  min-height: 0;
  gap: 16px;
  overflow: auto;
  overscroll-behavior: contain;
  padding: 22px;
  grid-template-columns: minmax(0, 1fr);
  overflow-wrap: anywhere;
}

.app-dialog-body--confirmation {
  display: grid;
  gap: 14px;
  padding: 28px 28px 18px;
  text-align: center;
  place-items: center;
}

.app-dialog-confirmation-copy {
  display: grid;
  gap: 5px;
  place-items: center;
}

.app-dialog-confirmation-close {
  position: absolute;
  z-index: 2;
  top: 12px;
  right: 12px;
}

.app-dialog-footer {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: flex-end;
  gap: 10px;
  padding: 16px 20px;
  border-top: 1px solid var(--line);
}

.app-dialog--confirmation {
  grid-template-rows: minmax(0, 1fr);
}

.app-dialog--confirmation .app-dialog-footer {
  justify-content: center;
  padding-top: 16px;
}

@media (width <= 640px) {
  .app-dialog,
  .app-dialog--small,
  .app-dialog--large,
  .app-dialog--wide {
    width: calc(100vw - 20px);
    max-width: calc(100vw - 20px);
    max-height: calc(100dvh - 20px);
    border-radius: 20px;
  }

  .app-dialog-header {
    gap: 10px;
    padding: 14px 16px;
  }

  .app-dialog-heading h2 {
    font-size: 1.15rem;
    overflow-wrap: anywhere;
  }

  .app-dialog-heading p {
    font-size: 0.84rem;
    line-height: 1.4;
    max-height: 24dvh;
    overflow-y: auto;
  }

  .app-dialog-body {
    padding: 14px 16px;
  }

  .app-dialog-body--confirmation {
    padding: 24px 18px 16px;
  }

  .app-dialog-footer {
    align-items: stretch;
    padding: 14px 16px;
  }

  .app-dialog-footer :deep(button),
  .app-dialog-footer :deep(a) {
    flex: 1;
  }
}
</style>

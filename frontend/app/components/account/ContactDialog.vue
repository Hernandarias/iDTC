<script setup lang="ts">
import type { ApiErrorBody } from '~/types/auth'

const props = defineProps<{ open: boolean }>()
const emit = defineEmits<{ close: [] }>()
const api = useApi()
const { t, te } = useI18n()
const subject = ref('')
const body = ref('')
const attachments = ref<File[]>([])
const pending = ref(false)
const sent = ref(false)
const error = ref('')
const maxAttachments = 5
const maxAttachmentBytes = 10 * 1024 * 1024

watch(
  () => props.open,
  (open) => {
    if (!open) {
      return
    }
    error.value = ''
    sent.value = false
  },
)

function addAttachments(event: Event): void {
  const input = event.target as HTMLInputElement
  const files = [...attachments.value, ...Array.from(input.files || [])]
  input.value = ''
  error.value = ''
  if (files.length > maxAttachments) {
    error.value = t('contact.errors.CONTACT_TOO_MANY_ATTACHMENTS')
  } else if (files.some((file) => file.size === 0 || file.name.length > 255)) {
    error.value = t('contact.errors.CONTACT_INVALID_ATTACHMENT')
  } else if (files.reduce((total, file) => total + file.size, 0) > maxAttachmentBytes) {
    error.value = t('contact.errors.CONTACT_ATTACHMENTS_TOO_LARGE')
  } else {
    attachments.value = files
  }
}

async function send(): Promise<void> {
  if (pending.value || sent.value) {
    return
  }
  error.value = ''
  if (!subject.value.trim() || !body.value.trim()) {
    error.value = t('contact.errors.VALIDATION_ERROR')
    return
  }
  const data = new FormData()
  data.append('subject', subject.value.trim())
  data.append('body', body.value.trim())
  for (const file of attachments.value) {
    data.append('attachments', file)
  }
  pending.value = true
  try {
    await api.request('/contact', { method: 'POST', body: data, retry: 0 })
    subject.value = ''
    body.value = ''
    attachments.value = []
    sent.value = true
  } catch (cause) {
    const response = (cause as { data?: ApiErrorBody }).data
    const key = `contact.errors.${response?.code}`
    if (te(key)) {
      error.value = t(key)
    } else {
      error.value = t('contact.errors.CONTACT_SEND_FAILED')
    }
  } finally {
    pending.value = false
  }
}
</script>

<template>
  <AppDialog
    :open="open"
    :title="t('contact.title')"
    :description="t('contact.description')"
    :close-disabled="pending"
    form
    @close="emit('close')"
    @submit="send"
  >
    <p
      v-if="sent"
      role="status"
    >
      {{ t('contact.success') }}
    </p>
    <div
      v-else
      class="form-stack"
    >
      <label class="field">
        <span>{{ t('contact.subject') }}</span>
        <input
          v-model="subject"
          class="input"
          type="text"
          maxlength="200"
          required
          :disabled="pending"
        />
      </label>
      <label class="field">
        <span>{{ t('contact.body') }}</span>
        <textarea
          v-model="body"
          class="textarea"
          rows="7"
          maxlength="20000"
          required
          :disabled="pending"
        />
      </label>
      <label class="field">
        <span>{{ t('contact.attachments') }}</span>
        <input
          class="input"
          type="file"
          multiple
          :disabled="pending"
          @change="addAttachments"
        />
        <small class="field-hint">{{ t('contact.attachmentHint') }}</small>
      </label>
      <ul
        v-if="attachments.length"
        class="contact-attachments"
      >
        <li
          v-for="(file, index) in attachments"
          :key="index"
        >
          <span>{{ file.name }}</span>
          <button
            class="icon-btn"
            type="button"
            :disabled="pending"
            :aria-label="t('contact.removeAttachment', { name: file.name })"
            @click="attachments.splice(index, 1)"
          >
            <span
              class="material-symbols-rounded"
              aria-hidden="true"
            >
              close
            </span>
          </button>
        </li>
      </ul>
      <p
        v-if="error"
        class="form-error"
        role="alert"
      >
        {{ error }}
      </p>
    </div>
    <template #footer>
      <button
        v-if="sent"
        class="primary-btn"
        type="button"
        @click="emit('close')"
      >
        {{ t('common.close') }}
      </button>
      <template v-else>
        <button
          class="secondary-btn"
          type="button"
          :disabled="pending"
          @click="emit('close')"
        >
          {{ t('common.cancel') }}
        </button>
        <button
          class="primary-btn"
          type="submit"
          :disabled="pending"
        >
          <span
            v-if="pending"
            class="spinner"
            aria-hidden="true"
          />
          <span v-if="pending">{{ t('contact.sending') }}</span>
          <span v-else>{{ t('contact.send') }}</span>
        </button>
      </template>
    </template>
  </AppDialog>
</template>

<style scoped>
.contact-attachments {
  display: grid;
  gap: 8px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.contact-attachments li {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.contact-attachments li > span {
  min-width: 0;
  overflow-wrap: anywhere;
}

.contact-attachments .icon-btn {
  flex-shrink: 0;
}
</style>

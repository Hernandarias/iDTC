<script setup lang="ts">
import type { AiConversationCitation, AiConversationMessage } from '~/types/ai'
import { renderAssistantMarkdown } from '~/utils/assistant-markdown'

const props = defineProps<{ message: AiConversationMessage }>()
const emit = defineEmits<{ rendered: [] }>()
const { t, locale } = useI18n()
const rendered = ref('')
const avatarIcon = computed(() => {
  if (props.message.role === 'USER') {
    return 'person'
  }
  return 'auto_awesome'
})
const citationGroups = computed(() => {
  const groups = new Map<string, { label: string; type: string; citations: AiConversationCitation[] }>()
  const citations = [...props.message.citations].sort((first, second) =>
    first.reference.localeCompare(second.reference, undefined, { numeric: true }),
  )
  for (const citation of citations) {
    const key = `${citation.citationType}:${citation.sourceId || citation.visibleLabel}`
    let group = groups.get(key)
    if (!group) {
      group = { label: citation.visibleLabel, type: citation.citationType, citations: [] }
      groups.set(key, group)
    }
    group.citations.push(citation)
  }
  return [...groups.values()]
})

watch(
  () => [props.message.content, props.message.citations, locale.value] as const,
  async () => {
    if (props.message.role === 'ASSISTANT') {
      rendered.value = await renderAssistantMarkdown(
        props.message.content,
        t('ai.assistant.generalKnowledge'),
      )
      await nextTick()
      emit('rendered')
    }
  },
  { immediate: true },
)

function citationLabel(type: string): string {
  if (type === 'MOODLE_CONTEXT') {
    return t('ai.assistant.citationTypes.moodle')
  }
  if (type === 'PROGRAM_DOCUMENT') {
    return t('ai.assistant.citationTypes.program')
  }
  if (type === 'ACADEMIC_CONTEXT') {
    return t('ai.assistant.citationTypes.academic')
  }
  if (type === 'ATTACHMENT') {
    return t('ai.assistant.citationTypes.attachment')
  }
  return t('ai.assistant.citationTypes.system')
}

function visibleCitationLocator(citations: AiConversationCitation[]): string {
  if (citations.length !== 1) {
    return ''
  }
  const raw = citations[0]?.locator?.trim() || ''
  if (!raw || /^secci[oó]n\b/i.test(raw)) {
    return ''
  }
  return raw
}
</script>

<template>
  <article
    class="chat-message"
    :class="message.role.toLowerCase()"
  >
    <div
      class="chat-message-avatar material-symbols-rounded"
      aria-hidden="true"
    >
      {{ avatarIcon }}
    </div>
    <div class="chat-message-content">
      <div
        v-if="message.role === 'USER'"
        class="chat-message-text"
      >
        {{ message.displayContent || message.content }}
      </div>
      <div
        v-if="message.role === 'USER' && message.attachments?.length"
        class="chat-message-attachments"
      >
        <span
          v-for="file in message.attachments"
          :key="file.id"
          class="chat-message-attachment"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            attach_file
          </span>
          {{ file.name }}
        </span>
      </div>
      <div
        v-if="message.role === 'ASSISTANT'"
        class="chat-markdown"
        v-html="rendered"
      />
      <time
        class="chat-message-date"
        :datetime="message.createdAt"
      >
        {{
          new Intl.DateTimeFormat(locale, { dateStyle: 'short', timeStyle: 'short' }).format(
            new Date(message.createdAt),
          )
        }}
      </time>
      <small
        v-if="message.status === 'FAILED'"
        class="chat-message-status"
      >
        {{ $t('ai.assistant.messageFailed') }}
      </small>
      <small
        v-else-if="message.status === 'PENDING'"
        class="chat-message-status"
      >
        {{ $t('ai.assistant.messagePending') }}
      </small>
      <div
        v-if="message.role === 'ASSISTANT' && message.status === 'COMPLETED'"
        class="chat-citations"
      >
        <strong>{{ $t('ai.assistant.citations') }}</strong>
        <div
          v-if="message.citations.length"
          class="chat-citation-list"
        >
          <div
            v-for="group in citationGroups"
            :key="`${group.type}:${group.citations[0]?.sourceId || group.label}`"
            class="chat-citation"
          >
            <div class="chat-citation-refs">
              <span
                v-for="citation in group.citations"
                :key="citation.reference"
                class="chat-citation-ref"
              >
                {{ citation.reference }}
              </span>
            </div>
            <div class="chat-citation-body">
              <strong>{{ group.label }}</strong>
              <small>
                {{ citationLabel(group.type) }}
                <template v-if="visibleCitationLocator(group.citations)">
                  · {{ visibleCitationLocator(group.citations) }}
                </template>
              </small>
            </div>
          </div>
        </div>
        <small
          v-else
          class="chat-no-citations"
        >
          {{ $t('ai.assistant.noCitations') }}
        </small>
      </div>
    </div>
  </article>
</template>

<style scoped>
.chat-message {
  display: flex;
  min-width: 0;
  gap: 12px;
  width: min(100%, 760px);
  align-self: flex-start;
}

.chat-message.user {
  flex-direction: row-reverse;
  align-self: flex-end;
}

.chat-message-avatar {
  flex: 0 0 34px;
  width: 34px;
  height: 34px;
  display: grid;
  place-items: center;
  border-radius: 12px;
  color: var(--brand-primary);
  background: color-mix(in srgb, var(--brand-primary) 12%, var(--panel));
}

.chat-message.user .chat-message-avatar {
  color: var(--on-brand);
  background: var(--brand-primary);
}

.chat-message-content {
  min-width: 0;
  max-width: 100%;
  overflow-x: auto;
  padding: 12px 15px;
  border: 1px solid var(--line);
  border-radius: 18px;
  background: var(--bg-secondary);
  line-height: 1.55;
  overflow-wrap: anywhere;
}

.chat-message.user .chat-message-content {
  background: linear-gradient(
    135deg,
    var(--brand-primary),
    color-mix(in srgb, var(--brand-primary) 82%, white)
  );
  border-color: transparent;
  color: var(--on-brand);
}

.chat-message.user .chat-message-content ::selection {
  background: var(--on-brand);
  color: var(--brand-primary-strong);
}

.chat-message-text {
  white-space: pre-wrap;
  user-select: text;
}

.chat-message-date {
  display: block;
  margin-top: 6px;
  font-size: 0.7rem;
  color: var(--muted);
}

.chat-message.user .chat-message-date {
  color: color-mix(in srgb, var(--on-brand) 85%, transparent);
}

.chat-message-status {
  display: block;
  margin-top: 6px;
  color: var(--on-brand);
  font-weight: 800;
}

.chat-message-attachments {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 8px;
}

.chat-message-attachment {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  max-width: 100%;
  padding: 4px 8px;
  border: 1px solid color-mix(in srgb, var(--on-brand) 42%, transparent);
  border-radius: 8px;
  color: var(--on-brand);
  font-size: 0.75rem;
  overflow-wrap: anywhere;
}

.chat-message-attachment .material-symbols-rounded {
  font-size: 16px;
}

.chat-citations {
  display: grid;
  gap: 8px;
  margin-top: 14px;
  padding-top: 10px;
  border-top: 1px solid var(--line);
  font-size: 0.78rem;
}

.chat-citation-list {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  align-items: flex-start;
}

.chat-citation {
  display: flex;
  flex-direction: column;
  gap: 4px;
  width: fit-content;
  max-width: 100%;
  padding: 7px 10px;
  border: 1px solid var(--line);
  border-radius: 10px;
  color: inherit;
  text-decoration: none;
  background: var(--panel);
}

.chat-citation-refs {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}

.chat-citation-ref {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  padding: 1px 6px;
  border-radius: 5px;
  background: color-mix(in srgb, var(--brand-primary) 12%, var(--panel));
  color: var(--brand-primary);
  font-size: 0.74rem;
  font-weight: 800;
  line-height: 1.35;
}

.chat-citation-body {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.chat-citation strong {
  display: block;
  font-size: 0.78rem;
  font-weight: 700;
  color: var(--text);
  overflow-wrap: anywhere;
}

.chat-citation small {
  display: block;
  color: var(--muted);
  font-size: 0.73rem;
  font-weight: 500;
}

.chat-no-citations {
  color: var(--muted);
}

.chat-markdown :deep(h1),
.chat-markdown :deep(h2),
.chat-markdown :deep(h3),
.chat-markdown :deep(h4),
.chat-markdown :deep(h5),
.chat-markdown :deep(h6) {
  margin: 1.1em 0 0.45em;
  font-weight: 800;
  line-height: 1.35;
  color: var(--black, inherit);
}

.chat-markdown :deep(h1:first-child),
.chat-markdown :deep(h2:first-child),
.chat-markdown :deep(h3:first-child) {
  margin-top: 0;
}

.chat-markdown :deep(h1) {
  font-size: 1.35rem;
}

.chat-markdown :deep(h2) {
  font-size: 1.18rem;
}

.chat-markdown :deep(h3) {
  font-size: 1.05rem;
}

.chat-markdown :deep(h4) {
  font-size: 0.95rem;
}

.chat-markdown :deep(p) {
  margin: 0 0 0.75em;
}

.chat-markdown :deep(p:last-child) {
  margin-bottom: 0;
}

.chat-markdown :deep(hr) {
  border: none;
  border-top: 1px solid var(--line);
  margin: 1.2em 0;
  opacity: 0.8;
}

.chat-markdown :deep(ul) {
  list-style-type: disc !important;
  padding-left: 1.5em;
  margin: 0.5em 0 0.75em;
}

.chat-markdown :deep(ol) {
  list-style-type: decimal !important;
  padding-left: 1.5em;
  margin: 0.5em 0 0.75em;
}

.chat-markdown :deep(li) {
  display: list-item !important;
  margin-bottom: 0.35em;
  line-height: 1.55;
}

.chat-markdown :deep(li::marker) {
  color: var(--brand-primary);
  font-weight: 700;
}

.chat-markdown :deep(li > ul),
.chat-markdown :deep(li > ol) {
  margin: 0.3em 0 0.2em;
  padding-left: 1.3em;
}

.chat-markdown :deep(table) {
  display: block;
  overflow-x: auto;
  width: fit-content;
  max-width: 100%;
  margin: 0.9em 0;
  border-collapse: separate;
  border-spacing: 0;
  border: 1px solid var(--line);
  border-radius: 10px;
  font-size: 0.86rem;
}

.chat-markdown :deep(th) {
  padding: 8px 12px;
  font-weight: 700;
  background: color-mix(in srgb, var(--brand-primary) 8%, var(--panel));
  border-bottom: 2px solid var(--line);
  border-right: 1px solid var(--line);
  text-align: left;
}

.chat-markdown :deep(td) {
  padding: 7px 12px;
  border-bottom: 1px solid var(--line);
  border-right: 1px solid var(--line);
  vertical-align: top;
  background: var(--panel);
}

.chat-markdown :deep(th:last-child),
.chat-markdown :deep(td:last-child) {
  border-right: none;
}

.chat-markdown :deep(tr:last-child td) {
  border-bottom: none;
}

.chat-markdown :deep(tr:nth-child(even) td) {
  background: color-mix(in srgb, var(--bg-secondary) 50%, var(--panel));
}

.chat-markdown :deep(code) {
  font-family: ui-monospace, SFMono-Regular, Consolas, monospace;
}

.chat-markdown :deep(:not(pre) > code) {
  padding: 2px 6px;
  border-radius: 6px;
  background: color-mix(in srgb, var(--brand-primary) 8%, var(--panel));
  border: 1px solid var(--line);
  font-size: 0.88em;
  color: var(--brand-primary);
}

.chat-markdown :deep(pre) {
  margin: 0.85em 0;
  padding: 12px 15px;
  border-radius: 12px;
  background: var(--code-surface);
  color: var(--code-text);
  overflow-x: auto;
  font-size: 0.84rem;
  line-height: 1.5;
  border: 1px solid color-mix(in srgb, var(--on-brand) 8%, transparent);
}

.chat-markdown :deep(pre code) {
  background: transparent;
  border: none;
  padding: 0;
  color: inherit;
  font-size: inherit;
}

.chat-markdown :deep(blockquote) {
  margin: 0.8em 0;
  padding: 8px 14px;
  border-left: 3px solid var(--brand-primary);
  background: color-mix(in srgb, var(--brand-primary) 6%, transparent);
  border-radius: 0 8px 8px 0;
  color: var(--text);
}

.chat-markdown :deep(blockquote p:last-child) {
  margin-bottom: 0;
}

.chat-markdown :deep(a) {
  color: var(--brand-primary);
  font-weight: 700;
  text-decoration: underline;
  text-underline-offset: 2px;
}

.chat-markdown :deep(.chat-citation-badge) {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  max-width: 100%;
  min-width: 0;
  white-space: normal;
  overflow-wrap: anywhere;
  box-sizing: border-box;
  padding: 1px 6px;
  border-radius: 6px;
  background: color-mix(in srgb, var(--brand-primary) 14%, var(--panel));
  color: var(--brand-primary);
  font-size: 0.8em;
  font-weight: 800;
  line-height: 1.35;
  text-decoration: none;
  margin: 0 2px;
  vertical-align: baseline;
  user-select: text;
  cursor: default;
}

.chat-markdown :deep(.katex-display) {
  overflow: auto hidden;
  margin: 0.85em 0;
  padding: 6px 0;
  text-align: center;
}

.chat-markdown :deep(.katex) {
  font-size: 1.05em;
}

@media (width <= 640px) {
  .chat-message {
    gap: 7px;
  }

  .chat-message-avatar {
    width: 28px;
    height: 28px;
    flex-basis: 28px;
  }

  .chat-message-content {
    padding: 10px 12px;
  }
}
</style>

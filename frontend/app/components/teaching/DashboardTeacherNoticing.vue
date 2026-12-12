<script setup lang="ts">
const props = defineProps<{
  developmentId?: string
  questions: string[]
}>()
const assistant = useTeacherAssistant()
function ask(question: string): void {
  if (props.developmentId) {
    assistant.startDevelopmentChat(props.developmentId, question)
  }
}
</script>

<template>
  <aside
    class="teacher-noticing"
    :aria-label="$t('deliveries.detail.dashboard.noticing.ariaLabel')"
  >
    <header>
      <span
        class="material-symbols-rounded"
        aria-hidden="true"
      >
        psychology_alt
      </span>
      <div>
        <strong>{{ $t('deliveries.detail.dashboard.noticing.title') }}</strong>
        <small>{{ $t('deliveries.detail.dashboard.noticing.text') }}</small>
      </div>
    </header>
    <ul>
      <li
        v-for="question in questions"
        :key="question"
      >
        <button
          v-if="developmentId"
          class="noticing-question"
          type="button"
          @click="ask(question)"
        >
          {{ question }}
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            auto_awesome
          </span>
        </button>
        <span v-else>{{ question }}</span>
      </li>
    </ul>
  </aside>
</template>

<style scoped>
.teacher-noticing {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  min-width: 0;
  gap: 11px;
  padding: 14px 16px;
  border: 1px solid color-mix(in srgb, var(--brand-primary) 20%, transparent);
  border-radius: 16px;
  background: linear-gradient(
    135deg,
    color-mix(in srgb, var(--brand-primary) 7%, transparent),
    color-mix(in srgb, var(--accent) 5%, transparent)
  );
}

.teacher-noticing header {
  display: flex;
  align-items: flex-start;
  gap: 9px;
}

.teacher-noticing header > span {
  flex: 0 0 21px;
  color: var(--brand-primary);
  font-size: 21px;
}

.teacher-noticing header div {
  display: grid;
  min-width: 0;
  gap: 2px;
}

.teacher-noticing strong {
  color: var(--text);
  font-size: 0.78rem;
}

.teacher-noticing small {
  color: var(--muted);
  font-size: 0.68rem;
  line-height: 1.4;
}

.teacher-noticing ul {
  display: grid;
  gap: 7px;
  padding: 0 0 0 19px;
  margin: 0;
}

.teacher-noticing li {
  padding-left: 2px;
  color: var(--text);
  font-size: 0.75rem;
  font-weight: 750;
  line-height: 1.45;
}

.teacher-noticing li::marker {
  color: var(--brand-primary);
}

.noticing-question {
  display: inline-flex;
  align-items: flex-start;
  gap: 8px;
  padding: 0;
  font: inherit;
  text-align: left;
}

.noticing-question:hover {
  color: var(--brand-primary);
}

.noticing-question .material-symbols-rounded {
  flex: 0 0 auto;
  font-size: 18px;
}
</style>

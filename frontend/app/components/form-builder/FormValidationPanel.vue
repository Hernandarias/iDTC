<script setup lang="ts">
import type { FormIssue } from '~/types/forms'

const props = defineProps<{
  issues: FormIssue[]
}>()

const emit = defineEmits<{
  select: [issue: FormIssue]
}>()

const statusIcon = computed(() => {
  if (props.issues.length) {
    return 'assignment_late'
  }
  return 'verified'
})

function issueIcon(severity: FormIssue['severity']): string {
  if (severity === 'VIOLATION') {
    return 'error'
  }
  if (severity === 'WARNING') {
    return 'warning'
  }
  return 'info'
}
</script>

<template>
  <section
    class="builder-problems"
    :class="{ valid: !issues.length }"
    aria-live="polite"
  >
    <header>
      <span
        class="material-symbols-rounded"
        aria-hidden="true"
      >
        {{ statusIcon }}
      </span>
      <div>
        <strong>
          <template v-if="issues.length">
            {{ $t('forms.builder.problems.count', { count: issues.length }) }}
          </template>
          <template v-else>{{ $t('forms.builder.problems.none') }}</template>
        </strong>
        <small>{{ $t('forms.builder.problems.help') }}</small>
      </div>
    </header>
    <div
      v-if="issues.length"
      class="builder-problem-list"
    >
      <button
        v-for="issue in issues"
        :key="`${issue.nodeKey}-${issue.code}-${issue.message}`"
        type="button"
        :class="issue.severity.toLocaleLowerCase()"
        @click="emit('select', issue)"
      >
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          {{ issueIcon(issue.severity) }}
        </span>
        <span>{{ issue.message }}</span>
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          arrow_forward
        </span>
      </button>
    </div>
  </section>
</template>

<script setup lang="ts">
defineProps<{ disabled: boolean }>()
const date = defineModel<string>('date', { required: true })
const description = defineModel<string>('description', { required: true })
</script>

<template>
  <div class="logbook-fields">
    <label class="field logbook-date-field">
      <span>{{ $t('deliveries.detail.logbookDate') }}</span>
      <input
        v-model.lazy="date"
        class="input"
        type="datetime-local"
        min="1900-01-01T00:00"
        max="9999-12-31T23:59"
        required
        :disabled="disabled"
      />
    </label>
    <label class="field">
      <span>{{ $t('deliveries.detail.logbookDescription') }}</span>
      <textarea
        v-model="description"
        class="textarea"
        maxlength="4000"
        required
        :disabled="disabled"
        :placeholder="$t('deliveries.detail.logbookPlaceholder')"
      />
    </label>
  </div>
</template>

<style scoped>
.logbook-fields {
  display: grid;
  min-width: 0;
  gap: 18px;
}

.logbook-date-field {
  width: 100%;
  max-width: 24rem;
}

.logbook-fields .input,
.logbook-fields .textarea {
  min-width: 0;
  width: 100%;
  background: var(--panel);
}

.logbook-fields .textarea {
  min-height: 128px;
  resize: vertical;
  font-weight: 400;
  line-height: 1.6;
}
</style>

<script setup lang="ts">
definePageMeta({ layout: 'admin', middleware: ['auth', 'admin'] })

const { t } = useI18n()
useHead({ title: computed(() => `${t('ai.sources.title')} · ${t('common.appName')}`) })
</script>

<template>
  <section class="ai-admin-page">
    <header class="admin-topbar">
      <div>
        <span class="eyebrow">{{ $t('ai.sources.eyebrow') }}</span>
        <h1>{{ $t('ai.sources.title') }}</h1>
        <p>{{ $t('ai.sources.description') }}</p>
      </div>
    </header>
    <AiSourceManager endpoint="/admin/ai/sources" />
  </section>
</template>

<style scoped>
.ai-admin-page {
  display: grid;
  gap: 22px;
}
</style>

<script setup lang="ts">
import type { AcademicLineageNode } from '~/types/lineage'

interface TeachingTab {
  key: string
  label: string
  icon: string
  locked?: boolean
}

const props = defineProps<{
  eyebrow: string
  title: string
  description: string
  statusLabel: string
  backTo: string
  backLabel: string
  tabs: TeachingTab[]
  activeTab: string
  lineage?: AcademicLineageNode[]
}>()

const emit = defineEmits<{
  'select-tab': [key: string]
}>()

const hasSidebar = computed(() => props.tabs.length > 0 || Boolean(props.lineage?.length))
</script>

<template>
  <div class="teaching-workspace-shell">
    <div class="course-cover-hero delivery-cover-hero">
      <div class="course-cover-content">
        <div>
          <span class="eyebrow">{{ eyebrow }}</span>
          <h1>{{ title }}</h1>
          <p v-if="description">{{ description }}</p>
          <AppBadge
            variant="surface"
            class="teaching-workspace-status"
          >
            {{ statusLabel }}
          </AppBadge>
        </div>
        <div class="cover-actions">
          <NuxtLink
            class="secondary-btn"
            :to="backTo"
          >
            <span
              class="material-symbols-rounded"
              aria-hidden="true"
            >
              arrow_back
            </span>
            {{ backLabel }}
          </NuxtLink>
          <slot name="actions" />
        </div>
      </div>
    </div>

    <div
      class="course-workspace"
      :class="{ 'without-menu': !hasSidebar }"
    >
      <div
        v-if="hasSidebar"
        class="course-workspace-sidebar"
      >
        <aside
          v-if="tabs.length"
          class="course-workspace-menu"
        >
          <button
            v-for="tab in tabs"
            :key="tab.key"
            :class="{ active: activeTab === tab.key }"
            type="button"
            :disabled="tab.locked"
            @click="emit('select-tab', tab.key)"
          >
            <span
              class="material-symbols-rounded"
              aria-hidden="true"
            >
              {{ tab.icon }}
            </span>
            {{ tab.label }}
            <span
              v-if="tab.locked"
              class="material-symbols-rounded delivery-lock"
              aria-hidden="true"
            >
              lock
            </span>
          </button>
        </aside>

        <AcademicLineageMap
          v-if="lineage?.length"
          :nodes="lineage"
        />
      </div>

      <main class="course-workspace-main">
        <slot />
      </main>
    </div>
  </div>
</template>

<style scoped>
.teaching-workspace-shell {
  width: 100%;
  min-width: 0;
  max-width: 100%;
}

.delivery-cover-hero {
  min-height: 224px;
}

.teaching-workspace-status {
  margin-top: 12px;
}

.course-workspace {
  margin-top: 24px;
}

.course-workspace.without-menu {
  grid-template-columns: minmax(0, 1fr);
}

.course-workspace-menu button:disabled {
  cursor: not-allowed;
  opacity: 0.58;
}

.delivery-lock {
  margin-left: auto;
  font-size: 1rem;
}
</style>

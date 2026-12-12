<script setup lang="ts">
import type { AcademicLineageNode } from '~/types/lineage'

const props = defineProps<{
  nodes: AcademicLineageNode[]
}>()

const { t } = useI18n()
const mobileOpen = ref(false)
const helpOpen = ref(false)
const expandedGroups = ref<Record<string, boolean>>({})

interface RenderEntry {
  kind: 'station' | 'collapsed-toggle' | 'collapse-control'
  id: string
  node?: AcademicLineageNode
  groupId?: string
  count?: number
  isFirst: boolean
  isLast: boolean
}

const renderEntries = computed<RenderEntry[]>(() => {
  const flat: Array<Omit<RenderEntry, 'isFirst' | 'isLast'>> = []

  for (const node of props.nodes) {
    if (node.collapsedNodes?.length) {
      const expanded = Boolean(expandedGroups.value[node.id])
      if (!expanded) {
        flat.push({
          kind: 'collapsed-toggle',
          id: `toggle-${node.id}`,
          groupId: node.id,
          count: node.collapsedNodes.length,
        })
      } else {
        for (const child of node.collapsedNodes) {
          flat.push({
            kind: 'station',
            id: child.id,
            node: child,
          })
        }
        flat.push({
          kind: 'collapse-control',
          id: `collapse-${node.id}`,
          groupId: node.id,
          count: node.collapsedNodes.length,
        })
      }
      continue
    }

    flat.push({
      kind: 'station',
      id: node.id,
      node,
    })
  }

  return flat.map((entry, index) => ({
    ...entry,
    isFirst: index === 0,
    isLast: index === flat.length - 1,
  }))
})

const currentStation = computed(() => {
  return props.nodes.find((node) => node.current) || props.nodes[props.nodes.length - 1]
})

const mobileToggleIcon = computed(() => {
  if (mobileOpen.value) {
    return 'expand_less'
  }
  return 'expand_more'
})

function stationKindClass(entry: RenderEntry): string {
  if (entry.kind === 'station' && entry.node) {
    return `is-${entry.node.kind}`
  }
  return ''
}

function stationTitle(node: AcademicLineageNode): string {
  if (node.restricted) {
    return `${node.label} — ${t('deliveries.lineage.restrictedHint')}`
  }
  return node.label
}

function currentAria(node: AcademicLineageNode): 'page' | undefined {
  if (node.current) {
    return 'page'
  }
  return undefined
}

function toggleGroup(groupId: string): void {
  expandedGroups.value = {
    ...expandedGroups.value,
    [groupId]: !expandedGroups.value[groupId],
  }
}

watch(
  () => props.nodes.map((node) => node.id).join('|'),
  () => {
    expandedGroups.value = {}
  },
)
</script>

<template>
  <nav
    v-if="nodes.length"
    class="lineage-map"
    :class="{ 'is-mobile-open': mobileOpen }"
    :aria-label="$t('deliveries.lineage.ariaLabel')"
  >
    <div class="lineage-map-header">
      <div class="lineage-map-heading">
        <span class="lineage-map-title">{{ $t('deliveries.lineage.title') }}</span>
        <button
          class="icon-btn lineage-info"
          type="button"
          :aria-label="$t('deliveries.lineage.help.title')"
          :title="$t('deliveries.lineage.help.title')"
          aria-haspopup="dialog"
          @click="helpOpen = true"
        >
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            info
          </span>
        </button>
      </div>
      <button
        class="lineage-mobile-toggle"
        type="button"
        :aria-expanded="mobileOpen"
        @click="mobileOpen = !mobileOpen"
      >
        <span class="lineage-mobile-summary">
          {{ currentStation?.eyebrow }}
        </span>
        <span
          class="material-symbols-rounded"
          aria-hidden="true"
        >
          {{ mobileToggleIcon }}
        </span>
      </button>
    </div>

    <ol class="lineage-track">
      <li
        v-for="entry in renderEntries"
        :key="entry.id"
        class="lineage-step"
        :class="[
          stationKindClass(entry),
          {
            'is-first': entry.isFirst,
            'is-last': entry.isLast,
            'is-current': entry.node?.current,
            'is-restricted': entry.node?.restricted,
            'is-collapsed-toggle': entry.kind === 'collapsed-toggle',
            'is-collapse-control': entry.kind === 'collapse-control',
          },
        ]"
      >
        <span
          class="lineage-rail"
          aria-hidden="true"
        >
          <span class="lineage-dot" />
        </span>

        <template v-if="entry.kind === 'collapsed-toggle' && entry.groupId">
          <button
            class="lineage-group-btn"
            type="button"
            :aria-expanded="false"
            @click="toggleGroup(entry.groupId)"
          >
            <span>
              {{ t('deliveries.lineage.showPrevious', { count: entry.count || 0 }, entry.count || 0) }}
            </span>
            <span
              class="material-symbols-rounded"
              aria-hidden="true"
            >
              expand_more
            </span>
          </button>
        </template>

        <template v-else-if="entry.kind === 'collapse-control' && entry.groupId">
          <button
            class="lineage-group-btn is-subtle"
            type="button"
            :aria-expanded="true"
            @click="toggleGroup(entry.groupId)"
          >
            <span>{{ $t('deliveries.lineage.hidePrevious') }}</span>
            <span
              class="material-symbols-rounded"
              aria-hidden="true"
            >
              expand_less
            </span>
          </button>
        </template>

        <template v-else-if="entry.node">
          <NuxtLink
            v-if="entry.node.to && !entry.node.current"
            class="lineage-station is-link"
            :to="entry.node.to"
            :title="stationTitle(entry.node)"
            @click="mobileOpen = false"
          >
            <span class="lineage-station-meta">
              <span class="lineage-station-eyebrow">{{ entry.node.eyebrow }}</span>
              <span
                v-if="entry.node.tag"
                class="lineage-station-tag"
              >
                {{ entry.node.tag }}
              </span>
              <span
                v-if="entry.node.restricted"
                class="material-symbols-rounded lineage-lock"
                :title="$t('deliveries.lineage.restrictedHint')"
                :aria-label="$t('deliveries.lineage.restrictedHint')"
              >
                lock
              </span>
            </span>
            <span class="lineage-station-label">{{ entry.node.label }}</span>
          </NuxtLink>

          <div
            v-else
            class="lineage-station is-active"
            :aria-current="currentAria(entry.node)"
            :title="entry.node.label"
          >
            <span class="lineage-station-meta">
              <span class="lineage-station-eyebrow">{{ entry.node.eyebrow }}</span>
              <span
                v-if="entry.node.current"
                class="lineage-here-badge"
              >
                {{ $t('deliveries.lineage.here') }}
              </span>
              <span
                v-else-if="entry.node.tag"
                class="lineage-station-tag"
              >
                {{ entry.node.tag }}
              </span>
            </span>
            <span class="lineage-station-label">{{ entry.node.label }}</span>
          </div>
        </template>
      </li>
    </ol>
    <AppDialog
      :open="helpOpen"
      size="small"
      :title="$t('deliveries.lineage.help.title')"
      @close="helpOpen = false"
    >
      <dl class="lineage-help">
        <div
          v-for="kind in ['program', 'planning', 'development']"
          :key="kind"
        >
          <dt>{{ $t(`deliveries.lineage.kinds.${kind}`) }}</dt>
          <dd>{{ $t(`deliveries.lineage.help.${kind}`) }}</dd>
        </div>
      </dl>
      <template #footer>
        <button
          class="secondary-btn"
          type="button"
          @click="helpOpen = false"
        >
          {{ $t('common.close') }}
        </button>
      </template>
    </AppDialog>
  </nav>
</template>

<style scoped>
.lineage-map {
  display: grid;
  gap: 10px;
  padding: 14px 12px 12px;
  border: 1px solid var(--line);
  border-radius: 22px;
  background: var(--panel);
  box-shadow: var(--shadow);
}

.lineage-map-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding-inline: 4px;
}

.lineage-map-heading {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  min-width: 0;
}

.lineage-info.icon-btn {
  width: 28px;
  height: 28px;
  min-height: 28px;
  color: var(--brand-primary);
}

.lineage-info .material-symbols-rounded {
  font-size: 18px;
}

.lineage-help {
  display: grid;
  gap: 16px;
  margin: 0;
}

.lineage-help dt {
  color: var(--text);
  font-weight: 900;
}

.lineage-help dd {
  margin: 4px 0 0;
  color: var(--text);
  line-height: 1.6;
}

.lineage-map-title {
  display: inline-flex;
  align-items: center;
  color: var(--brand-primary);
  font-size: 0.72rem;
  font-weight: 900;
  letter-spacing: 0.06em;
  text-transform: uppercase;
}

.lineage-mobile-toggle {
  display: none;
  align-items: center;
  gap: 4px;
  padding: 4px 8px;
  border: 1px solid var(--line-soft);
  border-radius: 999px;
  background: var(--bg-secondary);
  color: var(--text);
  font-size: 0.75rem;
  font-weight: 800;
}

.lineage-mobile-toggle .material-symbols-rounded {
  font-size: 1.05rem;
  color: var(--brand-primary);
}

.lineage-mobile-summary {
  max-width: 160px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.lineage-track {
  display: grid;
  margin: 0;
  padding: 0;
  list-style: none;
}

.lineage-step {
  position: relative;
  display: grid;
  grid-template-columns: 20px minmax(0, 1fr);
  gap: 8px;
  align-items: stretch;
}

.lineage-rail {
  position: relative;
  display: flex;
  justify-content: center;
}

.lineage-rail::before,
.lineage-rail::after {
  content: '';
  position: absolute;
  left: 50%;
  width: 2px;
  transform: translateX(-50%);
  background: color-mix(in srgb, var(--brand-primary) 32%, var(--line));
}

.lineage-rail::before {
  top: 0;
  height: 16px;
}

.lineage-rail::after {
  top: 16px;
  bottom: 0;
}

.lineage-step.is-first .lineage-rail::before,
.lineage-step.is-last .lineage-rail::after {
  display: none;
}

.lineage-step.is-collapsed-toggle .lineage-rail::before,
.lineage-step.is-collapsed-toggle .lineage-rail::after,
.lineage-step.is-collapse-control .lineage-rail::before,
.lineage-step.is-collapse-control .lineage-rail::after {
  width: 0;
  background: transparent;
  border-left: 2px dashed color-mix(in srgb, var(--brand-primary) 36%, var(--line));
}

.lineage-dot {
  position: relative;
  z-index: 1;
  width: 10px;
  height: 10px;
  margin-top: 12px;
  border: 2px solid var(--brand-primary);
  border-radius: 999px;
  background: var(--panel);
  transition:
    transform 0.16s ease,
    background-color 0.16s ease,
    box-shadow 0.16s ease;
}

.lineage-step.is-restricted .lineage-dot {
  border-color: var(--muted);
}

.lineage-step.is-current .lineage-dot {
  width: 12px;
  height: 12px;
  margin-top: 11px;
  border-color: var(--brand-primary);
  background: var(--brand-primary);
  box-shadow: 0 0 0 4px color-mix(in srgb, var(--brand-primary) 18%, transparent);
}

.lineage-step.is-collapsed-toggle .lineage-dot,
.lineage-step.is-collapse-control .lineage-dot {
  width: 6px;
  height: 6px;
  margin-top: 13px;
  border-width: 1.5px;
  border-color: color-mix(in srgb, var(--brand-primary) 55%, var(--muted));
}

.lineage-step:has(.lineage-station.is-link:hover) .lineage-dot,
.lineage-step:has(.lineage-station.is-link:focus-visible) .lineage-dot {
  background: var(--brand-primary);
  border-color: var(--brand-primary);
  transform: scale(1.18);
}

.lineage-station {
  display: grid;
  gap: 2px;
  min-width: 0;
  margin-bottom: 4px;
  padding: 6px 8px;
  border-radius: 12px;
  color: inherit;
  text-decoration: none;
  transition:
    background-color 0.16s ease,
    color 0.16s ease;
}

.lineage-step.is-last .lineage-station {
  margin-bottom: 0;
}

.lineage-station.is-link:hover,
.lineage-station.is-link:focus-visible {
  background: color-mix(in srgb, var(--brand-primary) 8%, transparent);
  text-decoration: none;
}

.lineage-station.is-link:focus-visible,
.lineage-group-btn:focus-visible,
.lineage-mobile-toggle:focus-visible {
  outline: 2px solid var(--brand-primary);
  outline-offset: 1px;
}

.lineage-station.is-active {
  background: color-mix(in srgb, var(--brand-primary) 10%, transparent);
}

.lineage-station-meta {
  display: flex;
  align-items: center;
  gap: 5px;
  min-width: 0;
}

.lineage-station-eyebrow {
  color: var(--muted);
  font-size: 0.64rem;
  font-weight: 900;
  letter-spacing: 0.04em;
  text-transform: uppercase;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.lineage-station.is-active .lineage-station-eyebrow {
  color: var(--brand-primary);
}

.lineage-station-tag,
.lineage-here-badge {
  flex: 0 0 auto;
  padding: 1px 6px;
  border-radius: 999px;
  font-size: 0.58rem;
  font-weight: 900;
  letter-spacing: 0.03em;
  text-transform: uppercase;
}

.lineage-station-tag {
  background: var(--bg-secondary);
  border: 1px solid var(--line-soft);
  color: var(--muted);
}

.lineage-here-badge {
  margin-left: auto;
  background: var(--brand-primary);
  color: var(--on-brand);
}

.lineage-lock {
  margin-left: auto;
  flex: 0 0 auto;
  color: var(--muted);
  font-size: 0.88rem;
  opacity: 0.75;
}

.lineage-station-label {
  display: -webkit-box;
  overflow: hidden;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  color: var(--text);
  font-size: 0.82rem;
  font-weight: 800;
  line-height: 1.28;
  overflow-wrap: anywhere;
}

.lineage-step.is-restricted .lineage-station-label {
  color: var(--muted);
}

.lineage-station.is-link:hover .lineage-station-label {
  color: var(--brand-primary);
}

.lineage-group-btn {
  display: inline-flex;
  align-items: center;
  justify-content: space-between;
  gap: 4px;
  width: 100%;
  min-height: 30px;
  margin: 2px 0 6px;
  padding: 4px 8px;
  border: 1px dashed var(--line);
  border-radius: 10px;
  background: var(--bg-secondary);
  color: var(--muted);
  font-size: 0.72rem;
  font-weight: 800;
  text-align: left;
  transition:
    border-color 0.16s ease,
    color 0.16s ease,
    background-color 0.16s ease;
}

.lineage-group-btn:hover {
  border-color: var(--brand-primary);
  color: var(--brand-primary);
  background: color-mix(in srgb, var(--brand-primary) 6%, transparent);
}

.lineage-group-btn.is-subtle {
  background: transparent;
}

.lineage-group-btn .material-symbols-rounded {
  font-size: 0.95rem;
  flex: 0 0 auto;
}

@media (width <= 900px) {
  .lineage-map {
    gap: 0;
    padding: 10px 12px;
    border-radius: 18px;
  }

  .lineage-map.is-mobile-open {
    gap: 10px;
  }

  .lineage-mobile-toggle {
    display: inline-flex;
  }

  .lineage-track {
    display: none;
  }

  .lineage-map.is-mobile-open .lineage-track {
    display: grid;
    padding-top: 6px;
    border-top: 1px solid var(--line-soft);
  }
}
</style>

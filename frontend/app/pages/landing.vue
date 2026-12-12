<script setup lang="ts">
import { manualChapters, manualLanguage, normalizeManualText } from '~/assets/content/teacherManual'

definePageMeta({ layout: false })

const route = useRoute()
const localePath = useLocalePath()
const { t, locale } = useI18n()
const search = ref('')
const mounted = ref(false)
const manualIndexOpen = ref(false)
const selectedCapture = ref<{ src: string; description: string } | null>(null)

useSeoMeta({
  title: () => t('landing.manualTitle') + ' · ' + t('common.appName'),
  description: () => t('landing.description'),
})

const flow = [
  { key: 'program', icon: 'library_books', chapter: 'programas' },
  { key: 'planning', icon: 'calendar_month', chapter: 'planificaciones' },
  { key: 'development', icon: 'monitoring', chapter: 'desarrollos' },
] as const

const projectCredits = [
  { role: 'authors', names: ['Lucas Ausquiz', 'Federico Gutierrez', 'Valentina Pereira'] },
  { role: 'supervisor', names: ['Regina Motz'] },
  { role: 'coSupervisor', names: ['Edelweis Rohrer'] },
  { role: 'teachingExpert', names: ['Mariana Porta'] },
] as const
const creditListFormat = computed(() => new Intl.ListFormat(locale.value))

const legacyTaskIds: Record<string, string> = {
  'buscar-crear-y-publicar': 'buscar-y-abrir-un-programa',
  'duplicar-archivar-e-incorporar-bibliografia': 'duplicar-archivar-o-planificar-desde-un-programa',
  'fuentes-de-ia-del-programa': 'fuentes-para-asistente-ia',
  'crear-y-completar-el-diseno': 'crear-o-abrir-una-planificacion',
  'organizar-modulos-y-unidades': 'organizar-modulos-unidades',
  'publicar-consultar-el-historial-y-reutilizar': 'publicar-duplicar-o-archivar-una-planificacion',
  'iniciar-duplicar-y-archivar': 'iniciar-un-desarrollo',
  'registrar-una-observacion-o-revisar-el-diseno': 'registrar-novedades-en-la-bitacora',
  'cargar-o-actualizar-datos-de-moodle': 'importar-o-actualizar-datos-de-eva-moodle',
  'consultar-indicadores-alertas-y-participacion': 'filtrar-fechas-y-entender-los-indicadores',
  'revisar-entregas-notas-y-evaluacion': 'consultar-entregas-notas-e-interacciones',
  'abrir-una-ficha-o-pedir-sugerencias': 'abrir-la-ficha-de-un-estudiante',
}

const selectedChapter = computed(
  () => manualChapters.find((chapter) => chapter.id === route.query.tema) || manualChapters[0]!,
)
const selectedTask = computed(() => {
  let id = route.query.tarea
  if (!id && mounted.value && route.hash.startsWith('#tema-')) {
    id = route.hash.slice(6)
  }
  if (typeof id !== 'string') {
    return
  }
  const taskId = legacyTaskIds[id] || id
  return selectedChapter.value.topics.find((task) => task.id === taskId)
})
const reader = computed(() => selectedTask.value || selectedChapter.value)
const locationCapture = computed(() => reader.value.locationCapture)
const expandedChapter = ref(selectedChapter.value.id)
const readerTitleId = computed(() => {
  if (selectedTask.value) {
    return 'tema-' + selectedTask.value.id
  }
  return 'chapter-title'
})
function manualWords(value: string) {
  return normalizeManualText(value).match(/[\p{L}\p{N}]+/gu) || []
}

const searchWords = computed(() => [...new Set(manualWords(search.value))])
const searchableTopics = manualChapters.flatMap((chapter) =>
  chapter.topics.map((task) => ({
    chapter: chapter.id,
    chapterTitle: chapter.title,
    title: task.title,
    titleWords: new Set(manualWords(task.title)),
    words: new Set(manualWords(chapter.title + ' ' + task.searchText)),
    task: task.id,
  })),
)
const searchResults = computed(() => {
  const terms = searchWords.value.map((word) => ({
    word,
    exact: searchableTopics.some((item) => item.words.has(word)),
  }))

  return searchableTopics
    .flatMap((item) => {
      let score = 0
      for (const term of terms) {
        if (item.titleWords.has(term.word)) {
          score += 3
        } else if (item.words.has(term.word)) {
          score++
        } else if (term.exact || !Array.from(item.words).some((word) => word.startsWith(term.word))) {
          return []
        }
      }
      return [{ ...item, score }]
    })
    .sort((first, second) => second.score - first.score)
})

function manualLink(chapter: string, task = '') {
  if (task) {
    return { query: { tema: chapter, tarea: task }, hash: '#tema-' + task }
  }
  return { query: { tema: chapter }, hash: '#chapter-title' }
}

function toggleChapter(chapter: string) {
  if (expandedChapter.value === chapter) {
    expandedChapter.value = ''
    return
  }
  expandedChapter.value = chapter
}

function currentManualPosition(chapter: string, task?: string) {
  if (selectedChapter.value.id === chapter && selectedTask.value?.id === task) {
    return 'location'
  }
  return 'false'
}

watch(
  () => route.fullPath,
  () => {
    if (route.hash === '#chapter-title' || route.hash.startsWith('#tema-')) {
      expandedChapter.value = selectedChapter.value.id
      manualIndexOpen.value = false
      document.getElementById(readerTitleId.value)?.focus({ preventScroll: true })
    }
  },
  { flush: 'post' },
)

onMounted(async () => {
  mounted.value = true
  if (!route.query.tarea && selectedTask.value) {
    await nextTick()
    document.getElementById(readerTitleId.value)?.scrollIntoView()
  }
})
</script>

<template>
  <div class="landing-shell">
    <header class="landing-header">
      <NuxtLink
        class="landing-brand"
        :to="localePath('/')"
      >
        <strong class="idtc-wordmark">{{ $t('common.appName') }}</strong>
      </NuxtLink>
      <div class="landing-header-actions">
        <LanguageSwitcher />
        <ThemeToggle />
        <NuxtLink
          class="secondary-btn open-app"
          :to="localePath('/')"
          :aria-label="$t('landing.openApp')"
          :title="$t('landing.openApp')"
        >
          <span class="open-app-label">{{ $t('landing.openApp') }}</span>
          <span
            class="material-symbols-rounded"
            aria-hidden="true"
          >
            arrow_outward
          </span>
        </NuxtLink>
      </div>
    </header>

    <main class="landing-main">
      <section
        class="landing-hero"
        aria-labelledby="project-title"
      >
        <div>
          <p class="project-name">{{ $t('landing.projectName') }}</p>
          <h1 id="project-title">
            {{ $t('landing.headline') }}
            <span>{{ $t('landing.headlineAccent') }}</span>
          </h1>
          <p class="hero-description">{{ $t('landing.description') }}</p>
          <div class="hero-actions">
            <a
              class="primary-btn"
              href="#manual"
            >
              <span
                class="material-symbols-rounded"
                aria-hidden="true"
              >
                auto_stories
              </span>
              {{ $t('landing.manualAction') }}
              <span
                class="material-symbols-rounded section-arrow"
                aria-hidden="true"
              >
                south
              </span>
            </a>
            <a
              class="secondary-btn"
              href="#acerca-del-proyecto"
            >
              {{ $t('landing.about.title') }}
              <span
                class="material-symbols-rounded section-arrow"
                aria-hidden="true"
              >
                south
              </span>
            </a>
          </div>
        </div>

        <div class="flow-panel">
          <h2>{{ $t('landing.flowTitle') }}</h2>
          <ol>
            <li
              v-for="(step, index) in flow"
              :key="step.key"
            >
              <NuxtLink :to="manualLink(step.chapter)">
                <span
                  class="material-symbols-rounded flow-icon"
                  aria-hidden="true"
                >
                  {{ step.icon }}
                </span>
                <span class="flow-label">
                  <strong>{{ $t('landing.' + step.key + '.label') }}</strong>
                  <small>{{ $t('landing.' + step.key + '.description') }}</small>
                </span>
                <span
                  class="material-symbols-rounded flow-arrow"
                  aria-hidden="true"
                >
                  chevron_right
                </span>
              </NuxtLink>
              <span
                v-if="index < flow.length - 1"
                class="material-symbols-rounded flow-connector"
                aria-hidden="true"
              >
                south
              </span>
            </li>
          </ol>
        </div>
      </section>

      <section
        id="acerca-del-proyecto"
        class="project-about"
        aria-labelledby="about-title"
        tabindex="-1"
      >
        <div class="about-copy">
          <h2 id="about-title">{{ $t('landing.about.title') }}</h2>
          <p>{{ $t('landing.about.origin') }}</p>
          <h3>{{ $t('landing.about.purposeTitle') }}</h3>
          <p>{{ $t('landing.about.purpose') }}</p>
          <a
            class="about-manual-link"
            href="#manual"
          >
            <span
              class="material-symbols-rounded"
              aria-hidden="true"
            >
              auto_stories
            </span>
            {{ $t('landing.about.manualLink') }}
          </a>
        </div>

        <div class="about-team">
          <h3>{{ $t('landing.about.team') }}</h3>
          <dl>
            <div
              v-for="credit in projectCredits"
              :key="credit.role"
            >
              <dt>{{ $t('landing.about.' + credit.role) }}</dt>
              <dd>{{ creditListFormat.format(credit.names) }}</dd>
            </div>
          </dl>
        </div>
      </section>

      <section
        id="manual"
        class="manual"
        aria-labelledby="manual-title"
        tabindex="-1"
      >
        <div class="manual-heading">
          <span
            class="material-symbols-rounded manual-icon"
            aria-hidden="true"
          >
            auto_stories
          </span>
          <div>
            <h2 id="manual-title">{{ $t('landing.manualTitle') }}</h2>
            <p>{{ $t('landing.manualDescription') }}</p>
          </div>
        </div>
        <p
          v-if="locale !== manualLanguage"
          class="manual-language"
        >
          {{ $t('landing.manualLanguage') }}
        </p>
        <div class="manual-layout">
          <aside class="manual-index">
            <label class="manual-search">
              <span
                class="material-symbols-rounded"
                aria-hidden="true"
              >
                search
              </span>
              <input
                v-model="search"
                type="search"
                :placeholder="$t('landing.searchLabel')"
                :aria-label="$t('landing.searchLabel')"
              />
            </label>
            <template v-if="!searchWords.length">
              <button
                class="manual-chapter-picker"
                type="button"
                :disabled="!mounted"
                aria-controls="manual-chapter-list"
                :aria-expanded="manualIndexOpen"
                @click="manualIndexOpen = !manualIndexOpen"
              >
                <span>
                  {{ $t('landing.chapters') }}
                  <small :lang="manualLanguage">{{ selectedChapter.title }}</small>
                </span>
                <span
                  class="material-symbols-rounded"
                  aria-hidden="true"
                >
                  chevron_right
                </span>
              </button>
              <nav
                id="manual-chapter-list"
                class="manual-chapter-links"
                :class="{ 'is-open': manualIndexOpen }"
                :aria-label="$t('landing.chapters')"
              >
                <ul :lang="manualLanguage">
                  <li
                    v-for="chapter in manualChapters"
                    :key="chapter.id"
                  >
                    <button
                      class="manual-chapter-toggle"
                      :class="{ 'is-current': selectedChapter.id === chapter.id }"
                      type="button"
                      :disabled="!mounted"
                      :aria-expanded="expandedChapter === chapter.id"
                      :aria-controls="'manual-subtasks-' + chapter.id"
                      @click="toggleChapter(chapter.id)"
                    >
                      {{ chapter.title }}
                      <span
                        class="material-symbols-rounded"
                        aria-hidden="true"
                      >
                        chevron_right
                      </span>
                    </button>
                    <ul
                      v-show="expandedChapter === chapter.id"
                      :id="'manual-subtasks-' + chapter.id"
                      class="manual-subtasks"
                    >
                      <li>
                        <NuxtLink
                          :to="manualLink(chapter.id)"
                          :aria-current="currentManualPosition(chapter.id)"
                          no-prefetch
                          @click="manualIndexOpen = false"
                        >
                          <span :lang="locale">{{ $t('landing.manualOverview') }}</span>
                        </NuxtLink>
                      </li>
                      <li
                        v-for="task in chapter.topics"
                        :key="task.id"
                      >
                        <NuxtLink
                          :to="manualLink(chapter.id, task.id)"
                          :aria-current="currentManualPosition(chapter.id, task.id)"
                          no-prefetch
                          @click="manualIndexOpen = false"
                        >
                          {{ task.title }}
                        </NuxtLink>
                      </li>
                    </ul>
                  </li>
                </ul>
              </nav>
            </template>
            <nav
              v-else-if="searchResults.length"
              class="manual-result-links"
              :aria-label="$t('landing.searchResults')"
            >
              <ul :lang="manualLanguage">
                <li
                  v-for="result in searchResults"
                  :key="result.chapter + '/' + result.task"
                >
                  <NuxtLink
                    :to="manualLink(result.chapter, result.task)"
                    :aria-current="currentManualPosition(result.chapter, result.task)"
                    no-prefetch
                  >
                    <span class="manual-result-copy">
                      <strong>{{ result.title }}</strong>
                      <small>{{ result.chapterTitle }}</small>
                    </span>
                    <span
                      class="material-symbols-rounded"
                      aria-hidden="true"
                    >
                      chevron_right
                    </span>
                  </NuxtLink>
                </li>
              </ul>
            </nav>
            <p
              v-else
              class="search-empty"
              role="status"
            >
              {{ $t('landing.searchEmpty', { query: search }) }}
            </p>
          </aside>

          <article
            class="manual-reader"
            :aria-labelledby="readerTitleId"
          >
            <NuxtLink
              v-if="selectedTask"
              class="manual-back"
              :to="manualLink(selectedChapter.id)"
            >
              <span
                class="material-symbols-rounded"
                aria-hidden="true"
              >
                arrow_forward
              </span>
              {{ $t('landing.manualBack', { chapter: selectedChapter.title }) }}
            </NuxtLink>
            <h3
              :id="readerTitleId"
              :lang="manualLanguage"
              tabindex="-1"
            >
              {{ reader.title }}
            </h3>
            <div
              v-if="reader.locationHtml"
              class="manual-location"
              :class="{ 'has-location-capture': locationCapture }"
            >
              <div class="manual-location-copy">
                <strong>{{ $t('landing.manualLocation') }}</strong>
                <div
                  :lang="manualLanguage"
                  v-html="reader.locationHtml"
                />
              </div>
              <figure
                v-if="locationCapture"
                class="manual-capture manual-location-capture"
              >
                <button
                  type="button"
                  aria-haspopup="dialog"
                  @click="selectedCapture = locationCapture"
                >
                  <img
                    :src="locationCapture.src"
                    :alt="locationCapture.description"
                    :lang="manualLanguage"
                    loading="lazy"
                    decoding="async"
                  />
                  <span class="manual-capture-label">
                    <span class="manual-capture-label-text">{{ $t('landing.manualLocationCapture') }}</span>
                    <span
                      class="material-symbols-rounded"
                      aria-hidden="true"
                    >
                      arrow_outward
                    </span>
                  </span>
                </button>
              </figure>
            </div>
            <div
              class="manual-reader-content"
              :class="{ 'has-captures': reader.captures.length }"
            >
              <div
                v-if="reader.html"
                class="manual-copy"
                :lang="manualLanguage"
                v-html="reader.html"
              />
              <div
                v-if="reader.captures.length"
                class="manual-captures"
              >
                <figure
                  v-for="capture in reader.captures"
                  :key="capture.src"
                  class="manual-capture"
                >
                  <button
                    type="button"
                    aria-haspopup="dialog"
                    @click="selectedCapture = capture"
                  >
                    <img
                      :src="capture.src"
                      :alt="capture.description"
                      :lang="manualLanguage"
                      loading="lazy"
                      decoding="async"
                    />
                    <span class="manual-capture-label">
                      <span class="manual-capture-label-text">{{ $t('landing.manualCapture') }}</span>
                      <span
                        class="material-symbols-rounded"
                        aria-hidden="true"
                      >
                        arrow_outward
                      </span>
                    </span>
                  </button>
                </figure>
              </div>
            </div>
            <nav
              v-if="!selectedTask && selectedChapter.topics.length"
              class="manual-task-links"
              :aria-label="$t('landing.manualTasks')"
            >
              <ul :lang="manualLanguage">
                <li
                  v-for="task in selectedChapter.topics"
                  :key="task.id"
                >
                  <NuxtLink :to="manualLink(selectedChapter.id, task.id)">
                    {{ task.title }}
                    <span
                      class="material-symbols-rounded"
                      aria-hidden="true"
                    >
                      arrow_forward
                    </span>
                  </NuxtLink>
                </li>
              </ul>
            </nav>
          </article>
        </div>
      </section>
    </main>

    <footer class="landing-footer">
      <strong class="idtc-wordmark">{{ $t('common.appName') }}</strong>
      <p>{{ $t('landing.projectCredit') }}</p>
    </footer>
    <AppDialog
      :open="Boolean(selectedCapture)"
      size="wide"
      :title="$t('landing.manualCapture')"
      @close="selectedCapture = null"
    >
      <img
        v-if="selectedCapture"
        class="manual-capture-preview"
        :src="selectedCapture.src"
        :alt="selectedCapture.description"
        :lang="manualLanguage"
      />
    </AppDialog>
  </div>
</template>

<style scoped src="~/assets/css/landing.css"></style>

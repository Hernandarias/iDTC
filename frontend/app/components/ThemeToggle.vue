<script setup lang="ts">
type Theme = 'light' | 'dark'

const theme = ref<Theme>('light')
const themeInitialized = ref(false)

function applyTheme(value: Theme): void {
  if (!import.meta.client) {
    return
  }
  theme.value = value
  document.documentElement.dataset.theme = value
  try {
    localStorage.setItem('idtc-theme', value)
  } catch {
    //si el navegador bloquea el almacenamiento, el tema sigue activo en esta pestaña;
  }
}

function toggleTheme(): void {
  let nextTheme: Theme = 'dark'
  if (document.documentElement.dataset.theme === 'dark') {
    nextTheme = 'light'
  }
  applyTheme(nextTheme)
}

const themeIcon = computed(() => {
  if (theme.value === 'dark') {
    return 'light_mode'
  }
  return 'dark_mode'
})

onMounted(() => {
  //el botón espera a la hidratación para que el primer clic no se pierda;
  themeInitialized.value = true
  const applied = document.documentElement.dataset.theme
  if (applied === 'dark' || applied === 'light') {
    theme.value = applied
    return
  }
  let saved: string | null = null
  try {
    saved = localStorage.getItem('idtc-theme')
  } catch {
    //sin una preferencia guardada se conserva la elección del sistema;
  }
  if (saved === 'dark' || saved === 'light') {
    applyTheme(saved)
    return
  }
  if (window.matchMedia('(prefers-color-scheme: dark)').matches) {
    applyTheme('dark')
    return
  }
  applyTheme('light')
})
</script>

<template>
  <button
    class="icon-button"
    type="button"
    :disabled="!themeInitialized"
    :aria-label="$t('common.theme')"
    @click="toggleTheme"
  >
    <span
      class="material-symbols-rounded"
      aria-hidden="true"
    >
      {{ themeIcon }}
    </span>
  </button>
</template>

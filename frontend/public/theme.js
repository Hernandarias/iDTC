function initializeTheme() {
  let theme = 'light'
  if (window.matchMedia('(prefers-color-scheme: dark)').matches) {
    theme = 'dark'
  }
  try {
    const saved = localStorage.getItem('idtc-theme')
    if (saved === 'dark' || saved === 'light') {
      theme = saved
    }
  } catch {
    //el modo del sistema sigue funcionando si el navegador bloquea el almacenamiento
  }
  document.documentElement.dataset.theme = theme
}

initializeTheme()

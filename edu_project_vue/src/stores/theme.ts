import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { STORAGE_KEY_PREFIX } from '@/constants'

type ThemeMode = 'light' | 'dark' | 'system'

export const useThemeStore = defineStore('theme', () => {
  const theme = ref<ThemeMode>('light')
  const systemDark = ref(false)
  let media: MediaQueryList | undefined
  const currentTheme = computed(() =>
    theme.value === 'system' ? (systemDark.value ? 'dark' : 'light') : theme.value
  )
  const isDarkMode = computed(() => currentTheme.value === 'dark')

  function sync() {
    systemDark.value = media?.matches ?? false
    document.documentElement.classList.toggle('dark-mode', isDarkMode.value)
  }

  function destroyTheme() {
    media?.removeEventListener('change', sync)
    media = undefined
  }

  function initTheme() {
    destroyTheme()
    try {
      const stored = localStorage.getItem(STORAGE_KEY_PREFIX + 'theme')
      theme.value = stored === 'system' || stored === 'dark' ? stored : 'light'
    } catch {
      // Keep the in-memory preference if storage is disabled.
    }
    media = window.matchMedia('(prefers-color-scheme: dark)')
    media.addEventListener('change', sync)
    sync()
  }

  function setTheme(value: ThemeMode) {
    theme.value = value
    sync()
    try {
      localStorage.setItem(STORAGE_KEY_PREFIX + 'theme', value)
    } catch {
      // The preference is still active for this session.
    }
  }

  function toggleTheme() {
    setTheme(theme.value === 'light' ? 'dark' : theme.value === 'dark' ? 'system' : 'light')
  }

  return { theme, currentTheme, isDarkMode, initTheme, destroyTheme, setTheme, toggleTheme }
})

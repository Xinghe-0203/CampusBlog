import { reactive, watch } from 'vue'
import { STORAGE_KEY_PREFIX } from '@/constants'

export const campusDefaults = {
  glass: true,
  radius: 24,
  blur: 22,
  fontSize: 18,
  showCover: true
}

const key = STORAGE_KEY_PREFIX + 'campus_appearance'
function intInRange(value: unknown, min: number, max: number, fallback: number) {
  return typeof value === 'number' && Number.isInteger(value) && value >= min && value <= max
    ? value
    : fallback
}

export function readAppearance(raw: string | null) {
  try {
    const value = JSON.parse(raw || '{}')
    return {
      glass: value.glass !== false,
      showCover: value.showCover !== false,
      radius: intInRange(value.radius, 8, 36, campusDefaults.radius),
      blur: intInRange(value.blur, 8, 36, campusDefaults.blur),
      fontSize: intInRange(value.fontSize, 15, 24, campusDefaults.fontSize)
    }
  } catch {
    return { ...campusDefaults }
  }
}

// One instance per app, attached to the shell. No profile or server writes.
export function useCampusAppearance() {
  let raw: string | null = null
  try {
    raw = localStorage.getItem(key)
  } catch {
    // Private browsing may block storage.
  }
  const appearance = reactive(readAppearance(raw))
  watch(appearance, () => {
    try {
      localStorage.setItem(key, JSON.stringify(appearance))
    } catch {
      // Keep the current tab usable even when storage is unavailable.
    }
  })
  return appearance
}

export type CampusAppearance = ReturnType<typeof useCampusAppearance>

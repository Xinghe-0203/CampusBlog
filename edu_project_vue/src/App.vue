<script setup lang="ts">
import { computed, onMounted, onUnmounted } from 'vue'
import { useRoute, type RouteLocationNormalizedLoaded } from 'vue-router'
import { useThemeStore } from '@/stores/theme'
import { useCampusAppearance } from '@/composables/useCampusAppearance'
import { destroyLogger } from '@/utils/logger'
import Navbar from '@/components/layout/Navbar.vue'
import Footer from '@/components/layout/Footer.vue'
import BackToTop from '@/components/common/BackToTop.vue'
import Toast from '@/components/common/Toast.vue'

const route = useRoute()
const themeStore = useThemeStore()
const appearance = useCampusAppearance()
const isAuthPage = computed(() =>
  ['Login', 'Register', 'PasswordReset'].includes(String(route.name))
)
const isAdminPage = computed(() => route.path.startsWith('/admin'))

// Draft IDs identify distinct editor sessions; changing ordinary filters must not remount a view.
function pageKey(current: RouteLocationNormalizedLoaded) {
  if (current.name !== 'PostEdit') return current.path
  const draft = current.query.draft
  return current.path + ':' + (typeof draft === 'string' ? draft.trim() : '')
}

onMounted(themeStore.initTheme)
onUnmounted(() => {
  themeStore.destroyTheme()
  destroyLogger()
})
</script>

<template>
  <div
    id="campus-blog"
    :class="{ 'dark-mode': themeStore.isDarkMode }"
    :data-material="appearance.glass ? 'glass' : 'solid'"
    :data-cover="appearance.showCover ? 'visible' : 'hidden'"
    :style="{
      '--campus-radius': appearance.radius + 'px',
      '--campus-blur': appearance.blur + 'px',
      '--reading-size': appearance.fontSize + 'px'
    }"
  >
    <a href="#main-content" class="skip-link">跳转到主要内容</a>
    <Navbar
      v-if="!isAuthPage"
      :appearance="appearance"
      @change-appearance="Object.assign(appearance, $event)"
    />
    <main id="main-content" tabindex="-1" :class="{ 'with-nav': !isAuthPage }">
      <router-view v-slot="{ Component, route: current }">
        <div :key="pageKey(current)" class="page-wrapper">
          <component :is="Component" />
        </div>
      </router-view>
    </main>
    <Footer v-if="!isAuthPage && !isAdminPage" />
    <BackToTop />
    <Toast />
  </div>
</template>

<style scoped>
#main-content {
  min-height: 100vh;
  outline: none;
}
.with-nav {
  padding-top: calc(var(--navbar-height) + 20px);
}
.skip-link {
  position: fixed;
  top: 0;
  transform: translateY(-130%);
  left: 20px;
  background: var(--surface);
  padding: 12px;
  border-radius: var(--radius);
  z-index: 2000;
}
.skip-link:focus {
  transform: none;
}
</style>

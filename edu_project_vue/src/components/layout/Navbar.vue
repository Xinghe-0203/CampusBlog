<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { useUserStore } from '@/stores/user'
import type { CampusAppearance } from '@/composables/useCampusAppearance'
import CampusAppearancePanel from './CampusAppearance.vue'
import CampusSearch from './CampusSearch.vue'

defineProps<{ appearance: CampusAppearance }>()
const emit = defineEmits<{ changeAppearance: [value: Partial<CampusAppearance>] }>()
const user = useUserStore()
const router = useRouter()
const route = useRoute()
const links = [
  { to: '/', label: '首页' },
  { to: '/circle', label: '校园动态' },
  { to: '/trending', label: '热搜' }
]
const memberLinks = computed(() => [
  { to: '/profile', label: '我的主页' },
  { to: '/drafts', label: '我的草稿' },
  { to: '/collections', label: '我的收藏' },
  { to: '/my-reports', label: '我的举报' },
  { to: '/notifications', label: '消息通知', count: user.unreadNotifications },
  { to: '/messages', label: '私信', count: user.unreadMessages },
  ...(user.isAdmin ? [{ to: '/admin', label: '管理后台' }] : [])
])
const guestLinks = [
  { to: '/login', label: '登录' },
  { to: '/register', label: '注册' }
]

const dialog = ref<HTMLDialogElement>()
const panel = ref<'menu' | 'account' | 'appearance'>()
const title = computed(() =>
  panel.value === 'appearance' ? '外观设置' : panel.value === 'account' ? '我的账户' : '校园导航'
)
function openPanel(value: NonNullable<typeof panel.value>) {
  panel.value = value
  dialog.value?.showModal()
}
function closePanel() {
  dialog.value?.close()
  panel.value = undefined
}
async function logout() {
  closePanel()
  await user.logout()
  void router.push('/')
}
watch(() => route.fullPath, closePanel)
let timer: ReturnType<typeof setInterval> | undefined
function scheduleUnread() {
  clearInterval(timer)
  if (!user.isLoggedIn || document.hidden) return
  const refresh = () =>
    user.fetchUnreadCounts().catch(() => {
      // Polling must not interrupt navigation when temporarily offline.
    })
  void refresh()
  timer = setInterval(refresh, 30000)
}
watch(() => user.isLoggedIn, scheduleUnread)
onMounted(() => {
  document.addEventListener('visibilitychange', scheduleUnread)
  scheduleUnread()
})
onUnmounted(() => {
  document.removeEventListener('visibilitychange', scheduleUnread)
  clearInterval(timer)
})
</script>

<template>
  <nav class="campus-nav" aria-label="主导航">
    <router-link to="/" class="brand" aria-label="校园圈首页">
      <svg width="29" height="29" viewBox="0 0 32 32" fill="none" aria-hidden="true">
        <path
          d="M26 14a11 11 0 0 1-13 13l-8 1.5 1.8-7A11 11 0 0 1 18 5"
          stroke="currentColor"
          stroke-width="2.8"
          stroke-linecap="round"
          stroke-linejoin="round"
        />
        <path
          d="M14 11 29 3l-6 16-3-6-6-2Z"
          fill="currentColor"
          stroke="currentColor"
          stroke-width="1.6"
          stroke-linejoin="round"
        />
      </svg>
      <span>校园圈</span>
    </router-link>
    <div class="desktop links">
      <router-link
        v-for="link in links"
        :key="link.to"
        :to="link.to"
        :class="{ current: link.to === '/circle' && route.path.startsWith('/circle/') }"
      >
        {{ link.label }}
      </router-link>
    </div>
    <CampusSearch class="desktop search" />
    <div class="utilities">
      <button
        class="icon"
        aria-label="外观设置"
        title="外观设置"
        aria-haspopup="dialog"
        @click="openPanel('appearance')"
      >
        <svg
          width="20"
          height="20"
          viewBox="0 0 24 24"
          fill="none"
          stroke="currentColor"
          stroke-width="1.8"
          stroke-linecap="round"
          aria-hidden="true"
        >
          <path d="M3 7h4m6 0h8M3 17h8m6 0h4" />
          <circle cx="10" cy="7" r="3" />
          <circle cx="14" cy="17" r="3" />
        </svg>
      </button>
      <template v-if="user.isLoggedIn">
        <router-link to="/post-edit" class="primary desktop">写文章</router-link>
        <router-link to="/notifications" class="icon desktop" aria-label="消息通知">
          <svg
            width="19"
            height="19"
            viewBox="0 0 24 24"
            stroke="currentColor"
            fill="none"
            stroke-width="1.8"
            stroke-linecap="round"
            aria-hidden="true"
          >
            <path d="M6 9a6 6 0 0 1 12 0c0 6 3 6 3 9H3c0-3 3-3 3-9M10 21a3 3 0 0 0 4 0" />
          </svg>
          <small v-if="user.unreadNotifications">{{
            Math.min(99, user.unreadNotifications)
          }}</small>
        </router-link>
        <button
          class="icon desktop"
          aria-label="我的账户"
          aria-haspopup="dialog"
          @click="openPanel('account')"
        >
          <img :src="user.avatar || '/default-avatar.png'" alt="" />
          <small v-if="user.unreadMessages">{{ Math.min(99, user.unreadMessages) }}</small>
        </button>
      </template>
      <template v-else>
        <router-link class="login" to="/login">登录</router-link>
        <router-link class="primary desktop" to="/register">注册</router-link>
      </template>
      <button
        class="icon mobile"
        aria-label="打开菜单"
        aria-haspopup="dialog"
        :aria-expanded="panel === 'menu'"
        @click="openPanel('menu')"
      >
        <svg
          width="20"
          height="20"
          viewBox="0 0 24 24"
          stroke="currentColor"
          fill="none"
          stroke-width="2"
          stroke-linecap="round"
          aria-hidden="true"
        >
          <path d="M4 7h16M4 12h16M4 17h16" />
        </svg>
        <small v-if="user.isLoggedIn && (user.unreadNotifications || user.unreadMessages)">{{
          Math.min(99, user.unreadNotifications + user.unreadMessages)
        }}</small>
      </button>
    </div>
  </nav>
  <dialog
    ref="dialog"
    aria-labelledby="nav-panel-title"
    class="campus-dialog"
    @close="panel = undefined"
    @click.self="closePanel"
  >
    <div class="panel">
      <div class="panel-header">
        <h2 id="nav-panel-title">{{ title }}</h2>
        <button class="icon" aria-label="关闭" @click="closePanel">
          <svg
            width="18"
            height="18"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            stroke-width="2"
            aria-hidden="true"
          >
            <path d="M5 5l14 14M19 5 5 19" />
          </svg>
        </button>
      </div>
      <CampusAppearancePanel
        v-if="panel === 'appearance'"
        :appearance="appearance"
        @change="emit('changeAppearance', $event)"
      />
      <template v-else-if="panel">
        <template v-if="panel === 'menu'">
          <CampusSearch @submitted="closePanel" />
          <div class="mobile-links">
            <router-link v-for="link in links" :key="link.to" :to="link.to" @click="closePanel">{{
              link.label
            }}</router-link>
          </div>
        </template>
        <template v-if="user.isLoggedIn">
          <div class="account">
            <img :src="user.avatar || '/default-avatar.png'" alt="" />
            <div>
              {{ user.nickname }}
              <p>{{ user.user?.email }}</p>
            </div>
          </div>
          <router-link to="/post-edit" class="primary" @click="closePanel">写文章</router-link>
          <div class="account-links">
            <router-link
              v-for="link in memberLinks"
              :key="link.to"
              :to="link.to"
              @click="closePanel"
            >
              {{ link.label }}
              <span v-if="'count' in link && link.count">{{ link.count }}</span>
            </router-link>
          </div>
          <button class="logout" @click="logout">退出登录</button>
        </template>
        <div v-else class="account-links">
          <router-link
            v-for="link in guestLinks"
            :key="link.to"
            :to="link.to"
            @click="closePanel"
            >{{ link.label }}</router-link
          >
        </div>
      </template>
    </div>
  </dialog>
</template>

<style scoped>
.campus-nav,
.brand,
.links,
.utilities,
.mobile-links,
.icon,
.panel-header,
.account {
  display: flex;
  align-items: center;
}
.campus-nav {
  position: fixed;
  inset: 18px 0 auto;
  margin: auto;
  width: min(1080px, calc(100% - clamp(28px, 9vw, 108px)));
  min-height: 64px;
  padding: 9px 12px 9px 24px;
  z-index: var(--z-fixed);
  gap: clamp(12px, 2.6vw, 38px);
  background: var(--journal-glass);
  border: 1px solid var(--journal-edge);
  border-radius: calc(var(--campus-radius) * 1.5);
  box-shadow: var(--journal-shadow);
  -webkit-backdrop-filter: var(--campus-filter);
  backdrop-filter: var(--campus-filter);
  font-size: 15px;
  white-space: nowrap;
}
.brand {
  gap: 9px;
  font-size: 21px;
  line-height: 1;
  font-weight: 750;
  letter-spacing: -0.02em;
  color: var(--text-primary);
}
.search {
  flex: 1;
  margin-left: auto;
  max-width: 230px;
}
.links a,
.login,
.mobile-links a,
.account-links a {
  color: var(--text-secondary);
  padding: 9px 15px;
  border-radius: 22px;
}
.links a.router-link-exact-active,
.links a.current,
.links a:hover,
.icon:hover,
.account-links a:hover {
  color: var(--text-primary);
  background: var(--campus-inset);
}
.utilities {
  gap: 6px;
}
.primary {
  border-radius: 22px;
  padding: 9px 19px;
  background: var(--text-primary);
  color: var(--surface);
  display: block;
  text-align: center;
}
.primary:hover {
  background: var(--primary);
  color: white;
}
.icon {
  position: relative;
  justify-content: center;
  width: 42px;
  height: 42px;
  color: var(--text-primary);
  border-radius: 50%;
}
img {
  width: 32px;
  height: 32px;
  border-radius: 50%;
  object-fit: cover;
}
small {
  position: absolute;
  top: -2px;
  right: -2px;
  font-size: 11px;
  background: #c6273e;
  border-radius: 20px;
  padding: 1px 5px;
  color: white;
}
.mobile {
  display: none;
}
.campus-dialog {
  margin: auto;
  width: min(380px, calc(100% - 24px));
  max-width: none;
  max-height: calc(100dvh - 40px);
  overscroll-behavior: contain;
  background: var(--campus-nav);
  color: var(--text-primary);
  border: 1px solid var(--journal-edge);
  box-shadow: var(--campus-shadow);
  border-radius: var(--campus-radius);
  -webkit-backdrop-filter: var(--campus-filter);
  backdrop-filter: var(--campus-filter);
}
.campus-dialog::backdrop {
  background: rgb(12 25 47 / 24%);
}
.panel {
  padding: 12px 20px 20px;
}
.panel-header {
  justify-content: space-between;
  margin-bottom: 12px;
}
.panel-header h2 {
  font-size: 19px;
}
.mobile-links {
  justify-content: space-between;
  margin: 16px 0;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--border-light);
}
.mobile-links a {
  padding: 10px 12px;
}
.account {
  gap: 12px;
  overflow-wrap: anywhere;
  font-size: 16px;
  margin-bottom: 18px;
}
.account p {
  font-size: 13px;
}
.account-links {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 6px;
  margin-top: 12px;
}
.account-links a {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 4px;
  padding-inline: 6px;
  min-height: 44px;
  background: var(--campus-inset);
  font-size: 15px;
}
.account-links span {
  color: var(--primary);
}
.logout {
  color: var(--error);
  margin-top: 12px;
  min-height: 42px;
  width: 100%;
}
@media (max-width: 920px) {
  .desktop {
    display: none;
  }
  .mobile {
    display: flex;
  }
  .utilities {
    margin-left: auto;
    gap: 2px;
  }
  .campus-nav {
    inset: 12px 0 auto;
    padding: 6px 6px 6px 15px;
    min-height: 56px;
    gap: 4px;
  }
  .brand {
    font-size: 18px;
    gap: 6px;
  }
  .brand svg {
    width: 24px;
  }
  .login {
    padding-inline: 8px;
  }
}
</style>

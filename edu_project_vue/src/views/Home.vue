<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import WallStream from '@/components/home/WallStream.vue'
import WallReading from '@/components/home/WallReading.vue'
import { filters, useCampusFeed } from '@/composables/useCampusFeed'
import HomeFilters from '@/components/home/HomeFilters.vue'
import CampusDiscovery from '@/components/home/CampusDiscovery.vue'
import PostCardList from '@/components/home/PostCardList.vue'

const route = useRoute()
const articles = computed(
  () => route.query.view === 'articles' || !!route.query.sort || !!route.query.page
)
const { posts, page, sort, loading, error, totalPages, displayedPages, navigate, load } =
  useCampusFeed()
</script>

<template>
  <section class="campus-home" aria-labelledby="articles-heading">
    <header>
      <div class="mast">
        <div class="eyebrow" aria-hidden="true">
          <svg
            width="19"
            height="19"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            stroke-width="1.7"
            stroke-linejoin="round"
          >
            <path d="m3 10 18-7-7 18-3-8-8-3ZM11 13 21 3" />
          </svg>
          CAMPUS CIRCLE
        </div>
        <h1 id="articles-heading">校园圈</h1>
      </div>
      <div class="tools">
        <nav aria-label="内容类型" class="switch">
          <router-link
            to="/"
            :aria-current="!articles ? 'page' : undefined"
            :class="{ selected: !articles }"
            >动态</router-link
          >
          <router-link
            to="/?view=articles"
            :aria-current="articles ? 'page' : undefined"
            :class="{ selected: articles }"
            >文章</router-link
          >
        </nav>
        <CampusDiscovery />
      </div>
    </header>
    <div class="wall" v-if="!articles">
      <WallStream />
      <WallReading :posts="posts" :loading="loading" :error="error" @retry="load" />
    </div>
    <template v-else>
      <div class="options">
        <HomeFilters :filters="filters" :current-filter="sort" @update="navigate(1, $event)" />
        <router-link to="/post-edit">写文章 ↗</router-link>
      </div>
      <PostCardList :posts="posts" :loading="loading" :error="error" @retry="load" />
      <nav v-if="!loading && !error && totalPages > 1" aria-label="分页导航">
        <button :disabled="page <= 1" @click="navigate(page - 1)" aria-label="上一页">‹</button>
        <button
          v-for="n in displayedPages"
          :key="n"
          :aria-current="n === page ? 'page' : undefined"
          @click="navigate(n)"
        >
          {{ n }}
        </button>
        <button :disabled="page >= totalPages" @click="navigate(page + 1)" aria-label="下一页">
          ›
        </button>
      </nav>
    </template>
  </section>
</template>

<style scoped>
:global(#campus-blog:has(.campus-home)) {
  background:
    radial-gradient(ellipse 64% 550px at 10% 90px, rgb(157 208 255 / 55%), transparent),
    radial-gradient(ellipse 58% 500px at 96% 30px, rgb(201 182 248 / 44%), transparent),
    radial-gradient(ellipse 50% 550px at 97% 730px, rgb(181 221 229 / 26%), transparent), #f9fafc;
}
:global(#campus-blog.dark-mode:has(.campus-home)) {
  background:
    radial-gradient(ellipse 55% 380px at 12% 0, rgb(68 111 172 / 24%), transparent),
    radial-gradient(ellipse 52% 330px at 84% 0, rgb(114 88 160 / 22%), transparent), #16191f;
}
.campus-home {
  --wall-ink: #315cb7;
  width: min(1040px, calc(100% - clamp(28px, 9vw, 108px)));
  margin: clamp(26px, 3vw, 38px) auto 68px;
  padding: clamp(28px, 3vw, 38px) clamp(22px, 4vw, 48px) 34px;
  border: 1px solid var(--journal-edge);
  border-radius: calc(var(--campus-radius) * 1.5);
  background: var(--journal-paper);
  box-shadow: var(--journal-shadow);
}
.dark-mode .campus-home {
  --wall-ink: #a5c7ff;
}
.eyebrow {
  display: flex;
  gap: 8px;
  align-items: center;
  color: var(--wall-ink);
  letter-spacing: 0.18em;
  font: 650 11px/1.2 var(--font-sans);
  margin-bottom: 6px;
}
.wall {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(230px, 33%);
  gap: clamp(24px, 3vw, 38px);
  padding-top: 28px;
}
.wall aside {
  border-left: 1px solid var(--journal-line);
  padding-left: clamp(24px, 3vw, 38px);
}
.options {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 24px;
}
.options a {
  font-size: 14px;
  color: var(--wall-ink);
}
nav.switch {
  margin: 0;
  padding: 3px;
  gap: 3px;
  background: var(--journal-tint);
  border-radius: 44px;
  border: 1px solid var(--journal-edge);
  box-shadow: var(--journal-shadow);
}
.switch a {
  border-radius: 22px;
  font-size: 15px;
  line-height: 1.4;
  color: var(--text-secondary);
  padding: 8px 24px;
}
.switch .selected {
  color: var(--text-primary);
  background: var(--surface);
  font-weight: 650;
  box-shadow: 0 1px 5px rgb(32 44 68 / 15%);
}
header,
.tools,
nav {
  display: flex;
  align-items: center;
}
header {
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 20px;
  padding-bottom: 26px;
  border-bottom: 1px solid var(--journal-line);
}
h1 {
  font-size: clamp(31px, 3.2vw, 42px);
  font-weight: 760;
  letter-spacing: -0.03em;
  line-height: 1.25;
}
.tools {
  gap: 14px;
}
nav {
  justify-content: center;
  gap: 4px;
  margin-top: 32px;
  flex-wrap: wrap;
}
nav button {
  min-width: 36px;
  min-height: 38px;
  border-radius: 20px;
  color: var(--text-secondary);
}
nav button[aria-current] {
  color: var(--surface);
  background: var(--text-primary);
}
nav button:disabled {
  opacity: 0.5;
  cursor: default;
}
@media (max-width: 780px) {
  .wall {
    display: block;
    padding-top: 20px;
  }
  .wall aside {
    border-left: 0;
    border-top: 1px solid var(--journal-line);
    padding: 24px 0 0;
    margin-top: 22px;
  }
}
@media (max-width: 650px) {
  .campus-home {
    width: calc(100% - 24px);
    margin-top: 14px;
    padding: 26px 20px;
  }
  header {
    gap: 14px;
    padding-bottom: 16px;
  }
  .tools {
    width: 100%;
    justify-content: space-between;
  }
}
@media (max-width: 370px) {
  .campus-home {
    padding-inline: 14px;
  }
  .tools {
    gap: 5px;
  }
}
</style>

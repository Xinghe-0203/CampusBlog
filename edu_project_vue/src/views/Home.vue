<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { trendingApi } from '@/api/trending'
import { statsApi } from '@/api/admin'
import type { Post, Tag, CommunityStats } from '@/types'
import { filters, useCampusFeed } from '@/composables/useCampusFeed'
import CampusMasthead from '@/components/home/CampusMasthead.vue'
import HomeFilters from '@/components/home/HomeFilters.vue'
import HomeSidebar from '@/components/home/HomeSidebar.vue'
import PostCardList from '@/components/home/PostCardList.vue'

const { posts, page, sort, loading, error, totalPages, displayedPages, navigate, load } =
  useCampusFeed()
const hotPosts = ref<Post[]>([])
const hotTags = ref<Tag[]>([])
const stats = ref<Partial<CommunityStats>>({})
const sidebarLoading = ref(true)

onMounted(async () => {
  const [popular, tags, summary] = await Promise.allSettled([
    trendingApi.getHotPosts({ pageNum: 1, pageSize: 5 }),
    trendingApi.getHotTags(),
    statsApi.getCommunityStats()
  ])
  if (popular.status === 'fulfilled') hotPosts.value = popular.value.data?.records || []
  if (tags.status === 'fulfilled') hotTags.value = tags.value.data?.records || []
  if (summary.status === 'fulfilled') stats.value = summary.value.data || {}
  sidebarLoading.value = false
})
</script>

<template>
  <div class="campus-home">
    <CampusMasthead />
    <div class="home-grid">
      <section aria-labelledby="articles-heading">
        <header class="section-header">
          <h2 id="articles-heading">校园文章</h2>
          <HomeFilters :filters="filters" :current-filter="sort" @update="navigate(1, $event)" />
        </header>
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
      </section>
      <HomeSidebar
        :hot-posts="hotPosts"
        :hot-tags="hotTags"
        :stats="stats"
        :loading="sidebarLoading"
      />
    </div>
  </div>
</template>

<style scoped>
.campus-home {
  width: var(--campus-width);
  margin: 16px auto 60px;
}
.home-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(268px, 28%);
  gap: 24px;
  align-items: start;
  margin-top: 24px;
}
.section-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
  margin: 0 0 16px;
}
h2 {
  font-size: clamp(19px, 2vw, 24px);
}
nav {
  display: flex;
  justify-content: center;
  gap: 6px;
  margin-top: 24px;
  flex-wrap: wrap;
}
nav button {
  min-width: 36px;
  min-height: 40px;
  border-radius: 14px;
  background: var(--surface);
  color: var(--text-secondary);
}
nav button[aria-current] {
  color: white;
  background: #235cd7;
}
nav button:disabled {
  opacity: 0.52;
  cursor: default;
}
@media (max-width: 840px) {
  .home-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}
@media (max-width: 480px) {
  .campus-home {
    margin-top: 6px;
  }
  .home-grid {
    margin-top: 18px;
  }
  nav {
    gap: 3px;
  }
}
</style>

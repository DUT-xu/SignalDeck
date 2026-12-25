<script setup lang="ts">
import type { Headline } from './types/ui'
import { ChevronRight, Layers } from 'lucide-vue-next'
import { computed } from 'vue'
import { newsAge, newsDay, newsTime, topicImage } from './news'

const props = defineProps<{item: Headline; featured?: boolean; now?: number}>()

// 让短语优先整体换行，长句和超长代码仍然可以在窄屏内折行。
const phrases = computed(() => props.item.title.split(/(?<=[，、：；！？])/u))

// 缩略图失败时只重试一次原图。若原图也失败，保留底图和标题，避免循环触发 error。
function fallback(event: Event) {
  const img = event.currentTarget as HTMLImageElement
  if (img.getAttribute('src') !== props.item.cover) img.src = props.item.cover!
  else img.hidden = true
}
</script>

<template>
  <span class="cover" :class="{ featured }">
    <!-- 底图始终保留，换图时用新节点重置加载失败状态。 -->
    <img v-if="item.cover" :key="item.cover" :src="topicImage(item.cover, featured)" alt=""
      loading="lazy" decoding="async" referrerpolicy="no-referrer" @error="fallback" />
    <template v-if="featured">
      <span class="caption"><Layers :size="15" />{{ item.label || (item.important ? '重点专题' : '深度专题') }}</span>
      <strong><span v-for="(phrase, index) in phrases" :key="index"
        :class="{ phrase: phrase.length <= 9 }">{{ phrase }}</span></strong>
      <span class="read">
        <time v-if="item.time" :title="newsDay(item.time) + ' ' + newsTime(item.time)">{{ newsAge(item.time, now ?? Date.now()) }}</time>
        阅读专题 <ChevronRight :size="14" />
      </span>
    </template>
  </span>
</template>

<style scoped>
.cover {
  display: block;
  position: relative;
  overflow: hidden;
  isolation: isolate;
  border-radius: 8px;
  background: url(./news-skyline.svg) right bottom / auto 100% no-repeat,
    linear-gradient(125deg, #193962, #5286cc);
}
img {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  object-fit: cover;
  z-index: -2;
}
.featured {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  padding: 17px 18px;
  min-height: clamp(178px, 15vw, 224px);
  color: white;
  border-radius: 11px;
  text-shadow: 0 1px 4px #03102266;
}
.featured::before {
  content: '';
  position: absolute;
  inset: 0;
  z-index: -1;
  background: linear-gradient(0deg, #04132bf5, #07182faa 49%, #07182f06 84%);
}
.caption, .read { display: flex; align-items: center; gap: 4px; font-size: 12px; line-height: 18px }
.caption {
  padding: 3px 8px;
  margin-bottom: auto;
  border-radius: 6px;
  background: #0a1c36c4;
  max-width: 100%;
}
.caption svg { flex: none }
.read { color: #dfedff }
.read time { padding-right: 10px; margin-right: 6px; border-right: 1px solid #ffffff59; line-height: 1 }
strong {
  font-size: clamp(17px, 1.3vw, 19px);
  line-height: 1.45;
  margin-block: 30px 10px;
  display: -webkit-box;
  -webkit-line-clamp: 3;
  -webkit-box-orient: vertical;
  overflow: hidden;
  text-wrap: balance;
  line-break: strict;
}
.phrase { white-space: nowrap }
@media (min-width: 681px) {
  .feed .featured {
    min-height: clamp(210px, 18.5vw, 278px);
    padding: 24px 26px;
    background-color: #091d37;
    background-size: 56% auto, 100%;
    background-position: right center;
  }
  .feed .featured img { width: 60%; left: auto }
  .feed .featured::before {
    background: linear-gradient(90deg, #0a1e38 40%, #0a1e38cc 49%, #0a1e3800 70%);
  }
  .feed .caption { background: #ffffff1a; color: #e4eeff; max-width: 55% }
  .feed strong { max-width: 53%; font-size: clamp(20px, 1.75vw, 26px); margin-bottom: 18px }
}
@media (max-width: 900px) {
  .feed .featured { min-height: clamp(178px, 48vw, 252px) }
}
@media (prefers-reduced-motion: no-preference) {
  img { transition: transform .4s ease }
  button:is(:hover, :focus-visible) img { transform: scale(1.04) }
}
</style>

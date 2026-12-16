<script setup>
import { computed, ref, defineAsyncComponent } from 'vue'
import {
  Search,
  Plus,
  ChevronDown,
  Star,
  Bell,
  X,
  LogOut,
} from 'lucide-vue-next'
import Brand from './Brand.vue'
import { stocks, price, pct, color, series } from './market'
const Chart = defineAsyncComponent(() => import('./Chart.vue'))
const props = defineProps(['user'])
defineEmits(['logout'])
const key = 'sd.watch.' + (props.user?.id || 'guest')
const watched = ref(
  JSON.parse(localStorage.getItem(key) || 'null') ??
    stocks.slice(3, 8).map((s) => s.code),
)
const list = computed(() =>
  watched.value
    .map((code) => stocks.find((s) => s.code === code))
    .filter(Boolean),
)
const selected = ref(stocks[0]),
  period = ref(0),
  panel = ref(''),
  query = ref(''),
  avatarFailed = ref(false)
const matches = computed(() =>
  stocks.filter((s) => (s.name + s.code).includes(query.value.trim())),
)
const nickname = computed(
  () => props.user?.userName || props.user?.userAccount || '用户',
)
function open(name) {
  panel.value = panel.value === name ? '' : name
  query.value = ''
}
function showMarket() {
  select(stocks[0])
  period.value = 0
}
function select(s) {
  selected.value = s
  panel.value = ''
  query.value = ''
}
function toggle(s) {
  const i = watched.value.indexOf(s.code)
  if (i < 0) watched.value.push(s.code)
  else watched.value.splice(i, 1)
  localStorage.setItem(key, JSON.stringify(watched.value))
}
const indices = stocks.slice(0, 3).map((s) => {
  const data = series(s)
    .filter((_, i) => i % 3 === 0)
    .map((r) => r.close)
  const lo = Math.min(...data),
    span = Math.max(...data) - lo
  return {
    ...s,
    points: data
      .map((v, i) => i * 1.5 + ',' + (47 - (44 * (v - lo)) / span))
      .join(' '),
  }
})
</script>
<template>
  <div class="market" @click="panel = ''" @keydown.esc="panel = ''">
    <header>
      <div class="wrap bar">
        <Brand />
        <nav>
          <button
            :class="{ active: !['自选股', '资讯'].includes(panel) }"
            @click="showMarket"
          >
            行情
          </button>
          <button
            v-for="name in ['自选股', '资讯']"
            :key="name"
            :class="{ active: panel === name }"
            @click.stop="open(name)"
          >
            {{ name }}
          </button>
        </nav>
        <div class="search" @click.stop>
          <Search :size="20" /><input
            placeholder="搜索股票 / 代码"
            aria-label="搜索股票"
            v-model="query"
            @focus="panel = '搜索'"
            @click="panel = '搜索'"
            @input="panel = '搜索'"
            @keydown.enter="matches.length && select(matches[0])"
          />
        </div>
        <button aria-label="通知" @click.stop="open('通知')">
          <Bell :size="22" />
        </button>
        <button
          v-if="user"
          class="profile"
          aria-label="账户"
          @click.stop="open('账户')"
        >
          <img
            v-if="user.userAvatar && !avatarFailed"
            :src="user.userAvatar"
            @error="avatarFailed = true"
            alt=""
          /><b v-else>{{ nickname[0] }}</b
          ><ChevronDown :size="16" />
        </button>
        <a v-else href="#/login">登录</a>
        <section v-if="panel" class="popover" @click.stop>
          <h3>
            {{ panel === '搜索' ? '模拟行情' : panel
            }}<button aria-label="关闭" @click="panel = ''">
              <X :size="18" />
            </button>
          </h3>
          <template v-if="['自选股', '搜索'].includes(panel)">
            <p v-if="panel === '自选股'">点击星标添加或移除自选股</p>
            <p v-if="!matches.length">模拟列表中未找到该股票</p>
            <div class="result" v-for="s in matches" :key="s.code">
              <button @click="select(s)">
                {{ s.name }} <small>{{ s.code }}</small>
              </button>
              <button
                :aria-label="
                  (watched.includes(s.code) ? '移除' : '添加') + s.name
                "
                @click="toggle(s)"
              >
                <Star
                  :size="18"
                  :fill="watched.includes(s.code) ? '#ffbf33' : 'none'"
                />
              </button>
            </div>
          </template>
          <template v-if="panel === '账户'"
            ><p>{{ nickname }}</p>
            <button @click="$emit('logout')">
              <LogOut :size="16" /> 退出登录
            </button></template
          >
          <p v-if="panel === '通知'">暂无新通知</p>
          <template v-if="panel === '资讯'"
            ><p>模拟市场简报</p>
            <p v-for="s in indices" :key="s.code">
              {{ s.name }}收于 {{ price(s.price) }} 点，{{ pct(s) }}。
            </p></template
          >
        </section>
      </div>
    </header>
    <main class="wrap">
      <h2>市场概览 <small>模拟数据</small></h2>
      <div class="indices">
        <button v-for="s in indices" :key="s.code" @click="select(s)">
          <span
            >{{ s.name
            }}<span :class="color(s)"
              ><strong>{{ price(s.price) }}</strong> {{ pct(s) }}</span
            ></span
          >
          <svg :class="color(s)" viewBox="0 0 120 60" aria-hidden="true">
            <linearGradient :id="'g' + s.code" x2="0" y2="1">
              <stop stop-color="currentColor" stop-opacity=".23" />
              <stop offset="1" stop-color="currentColor" stop-opacity="0" />
            </linearGradient>
            <polygon
              :points="'0,60 ' + s.points + ' 120,60'"
              :fill="'url(#g' + s.code + ')'"
            />
            <polyline
              :points="s.points"
              stroke="currentColor"
              stroke-width="1.6"
              fill="none"
            />
          </svg>
        </button>
      </div>
      <div class="columns">
        <section class="prices">
          <div class="top">
            <div>
              <h2>
                {{ selected.name }} <small>{{ selected.code }}</small>
              </h2>
              <span :class="color(selected)"
                ><strong>{{ price(selected.price) }}</strong>
                {{ pct(selected) }}</span
              >
            </div>
            <div class="tabs">
              <button
                v-for="(t, i) in ['分时', '日K', '周K', '月K']"
                :key="t"
                :class="{ active: period === i }"
                @click="period = i"
              >
                {{ t }}
              </button>
            </div>
          </div>
          <Chart :stock="selected" :period="period" />
        </section>
        <section class="watch">
          <h2>
            自选股<button aria-label="管理自选股" @click.stop="open('自选股')">
              <Plus />
            </button>
          </h2>
          <div class="row captions">
            <span>名称</span><span>最新价</span><span>涨跌幅</span>
          </div>
          <button
            class="row"
            v-for="s in list"
            :key="s.code"
            @click="select(s)"
            :class="{ chosen: selected.code === s.code }"
          >
            <span
              >{{ s.name }}<small>{{ s.code }}</small></span
            ><span :class="color(s)">{{ price(s.price) }}</span
            ><span :class="color(s)">{{ pct(s) }}</span>
          </button>
          <button
            v-if="!list.length"
            class="empty"
            @click.stop="open('自选股')"
          >
            ＋ 添加自选股
          </button>
        </section>
      </div>
    </main>
  </div>
</template>

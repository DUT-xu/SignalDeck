<script setup>
import { computed, defineAsyncComponent, ref } from 'vue'
import {
  Search,
  Plus,
  ChevronDown,
  Star,
  Bell,
  X,
  LogOut,
  RefreshCw,
  Moon,
  Sun,
  Maximize,
  Minimize,
} from 'lucide-vue-next'
import Brand from './Brand.vue'
import TrendLine from './TrendLine.vue'
import SectorBoard from './SectorBoard.vue'
import { price, pct, color } from './market'
import { isIndex, timestamp } from './quotes'
import { useMarket } from './useMarket'
import { useMarketLayout } from './useMarketLayout'

const Chart = defineAsyncComponent(() => import('./Chart.vue'))
const NewsCenter = defineAsyncComponent(() => import('./NewsCenter.vue'))
const props = defineProps(['user'])
const emit = defineEmits(['logout', 'expired'])
const {
  preview,
  sectors,
  heatmap,
  sectorQuery,
  loadSectors,
  tab,
  switchTab,
  watched,
  selected,
  period,
  adjust,
  panel,
  query,
  status,
  list,
  matches,
  overview,
  chartRows,
  chartStale,
  toggle,
  select,
  refresh,
  loadHistory,
} = useMarket(props.user, () => emit('expired'))
const avatarFailed = ref(false)
const nickname = computed(
  () => props.user?.userName || props.user?.userAccount || '用户',
)
const periods = ['分时', '日K', '周K', '月K']
const overviewTime = computed(() =>
  timestamp(overview.value.find((s) => s.time)?.time),
)
const watching = computed(() => tab.value === '自选股')
const {
  dark, workspace, expanded, dragging, columns, ratio, min, max,
  startDrag, move, stopDrag, reset, resizeKey,
} = useMarketLayout(panel, watching, selected)
const split = computed(() => watching.value && selected.value && !expanded.value)
const inWatchlist = computed(() => watched.value.includes(selected.value?.code))
const watchFull = computed(() => !preview && watched.value.length >= 20)
const failed = computed(() =>
  watching.value
    ? status.quotes === 'error' ||
      (watched.value.some(isIndex) && status.overview === 'error')
    : status.overview === 'error',
)
const partial = computed(() => chartRows.value.some((r) => r.partial))
function open(name) {
  panel.value = panel.value === name ? '' : name
  query.value = ''
}
function submitSearch() {
  if (query.value.trim() && matches.value.length && !status.search)
    select(matches.value[0])
}
</script>
<template>
  <div class="market" :class="{ dark }" @click="panel = ''">
    <header>
      <div class="wrap bar">
        <Brand />
        <nav aria-label="主导航">
          <button
            v-for="name in ['行情', '自选股', '资讯']"
            :key="name"
            :class="{ active: tab === name }"
            :aria-current="tab === name ? 'page' : undefined"
            @click="switchTab(name)"
          >
            {{ name }}
          </button>
        </nav>
        <div class="search" @click.stop>
          <Search :size="20" />
          <input
            placeholder="搜索股票 / 代码"
            aria-label="搜索股票"
            maxlength="40"
            v-model="query"
            @focus="panel = '搜索'"
            @click="panel = '搜索'"
            @input="panel = '搜索'"
            @keydown.enter="submitSearch"
          />
        </div>
        <button
          class="theme-switch"
          :aria-label="dark ? '切换浅色模式' : '切换深色模式'"
          :title="dark ? '切换浅色模式' : '切换深色模式'"
          @click="dark = !dark"
        >
          <Sun v-if="dark" :size="20" />
          <Moon v-else :size="20" />
        </button>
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
          />
          <b v-else>{{ nickname[0] }}</b><ChevronDown :size="16" />
        </button>
        <a v-else href="#/login">登录</a>
        <section v-if="panel" class="popover" @click.stop>
          <h3>
            {{
              panel === '搜索'
                ? preview
                  ? '模拟行情'
                  : query.trim()
                    ? '搜索结果'
                    : '我的自选'
                : panel
            }}
            <button aria-label="关闭" @click="panel = ''">
              <X :size="18" />
            </button>
          </h3>
          <template v-if="['管理自选股', '搜索'].includes(panel)">
            <input
              v-if="panel === '管理自选股' && !preview"
              class="watch-search"
              v-model="query"
              placeholder="输入名称或代码添加自选"
              aria-label="搜索自选股"
              maxlength="40"
              @keydown.enter="submitSearch"
            />
            <p v-if="watchFull">
              已选满 20 个标的，可先移除再添加
            </p>
            <p v-else-if="panel === '管理自选股'">
              点击星标添加或移除自选股
            </p>
            <p v-if="status.search === 'loading'" role="status">正在搜索…</p>
            <p v-else-if="status.search === 'error'">
              暂时无法搜索，请稍后重试。
            </p>
            <p v-else-if="!matches.length">
              {{
                query.trim() ? '未找到相关股票或指数' : '输入名称或代码搜索股票'
              }}
            </p>
            <div class="result" v-for="s in matches" :key="s.code">
              <button @click="select(s)">
                {{ s.name }}
                <small v-if="s.name !== s.code">{{ s.code }}</small>
              </button>
              <button
                :disabled="watchFull && !watched.includes(s.code)"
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
            <button @click="emit('logout')">
              <LogOut :size="16" /> 退出登录
            </button></template
          >
          <p v-if="panel === '通知'">暂无新通知</p>
        </section>
      </div>
    </header>
    <NewsCenter v-if="tab === '资讯'" :preview="preview" @expired="emit('expired')" />
    <main v-show="tab !== '资讯'" class="wrap">
      <div class="summary">
        <h2 v-if="watching">
          自选股
          <small>{{ list.length }} 只{{ preview ? ' · 模拟数据' : '' }}</small>
        </h2>
        <h2 v-else>
          市场概览 <small v-if="preview">模拟数据</small>
          <small v-else>{{
            overviewTime
              ? '同花顺 · ' + overviewTime
              : status.overview === 'loading'
                ? '正在获取行情…'
                : '暂无指数快照'
          }}</small>
        </h2>
        <div class="summary-actions">
          <button v-if="watching" @click.stop="open('管理自选股')">
            <Plus :size="17" /> 管理自选股
          </button>
          <button v-if="!preview" @click="refresh()" aria-label="刷新行情">
            <RefreshCw :size="16" /> 刷新
          </button>
        </div>
      </div>
      <p v-if="failed" class="notice" role="status">
        部分行情暂时无法更新，请稍后重试。
      </p>
      <div v-if="tab === '行情'" class="indices">
        <button
          v-for="s in overview"
          :key="s.code"
          :aria-pressed="selected.code === s.code"
          @click="select(s)"
        >
          <span class="index-data">
            {{ s.name }} <small v-if="s.stale" class="stale">缓存</small>
            <strong :class="color(s)">{{ price(s.price) }}</strong>
            <span :class="color(s)">
              <span v-if="Number.isFinite(s.delta)" class="delta">
                {{ s.delta > 0 ? '+' : '' }}{{ price(s.delta) }}
              </span>
              {{ pct(s) }}
            </span>
          </span>
          <TrendLine :stock="s" />
        </button>
      </div>
      <div
        ref="workspace"
        class="workspace"
        :class="{ columns: split, expanded, dragging }"
        :style="columns"
      >
        <section v-if="watching" v-show="!expanded" class="watch" aria-label="自选股列表">
          <div v-if="list.length" class="row captions">
            <span>名称</span><span>近 20 日</span><span>最新价</span><span>涨跌幅</span>
          </div>
          <button
            class="row"
            v-for="s in list"
            :key="s.code"
            @click="select(s, '自选股')"
            :title="timestamp(s.time)"
            :aria-pressed="selected.code === s.code"
          >
            <span class="stock-label">
              <span :title="s.name">{{ s.name }}</span>
              <small v-if="s.name !== s.code">{{ s.code }}</small>
              <small class="industry" :title="s.industry || '暂无行业信息'">{{ s.industry || '—' }}</small>
            </span>
            <TrendLine :stock="s" />
            <span :class="color(s)">{{ price(s.price) }}</span>
            <span :class="color(s)"
              >{{ pct(s)
              }}<small v-if="s.stale" class="stale">缓存</small></span
            >
          </button>
          <button
            v-if="!list.length"
            class="empty"
            @click.stop="open('管理自选股')"
          >
            <Plus :size="18" /> 添加自选股
          </button>
        </section>
        <div
          v-if="split"
          class="divider"
          tabindex="0"
          role="separator"
          aria-orientation="vertical"
          aria-label="调整自选股列表宽度"
          :aria-valuemin="min"
          :aria-valuemax="max"
          :aria-valuenow="ratio"
          :aria-valuetext="ratio + '% / ' + (100 - ratio) + '%'"
          title="拖动调整宽度，双击恢复默认"
          @pointerdown="startDrag"
          @pointermove="move"
          @lostpointercapture="stopDrag"
          @dblclick="reset"
          @keydown="resizeKey"
        ></div>
        <section v-if="selected" class="prices">
          <div class="top">
            <div class="quote-title">
              <h2>
                {{ selected.name }}
                <small v-if="selected.name !== selected.code">{{
                  selected.code
                }}</small>
                <button
                  v-if="watching"
                  class="watch-star"
                  :aria-label="inWatchlist ? '移除自选' : '加入自选'"
                  :disabled="watchFull && !inWatchlist"
                  @click="toggle(selected)"
                >
                  <Star :size="19" :fill="inWatchlist ? '#eda923' : 'none'" :color="inWatchlist ? '#eda923' : 'currentColor'" />
                </button>
              </h2>
              <span :class="color(selected)"
                ><strong>{{ price(selected.price) }}</strong>
                {{ pct(selected) }}
                <small v-if="selected.stale" class="stale">缓存</small></span
              >
            </div>
            <div class="tabs">
              <div class="periods">
              <button
                v-for="(t, i) in periods"
                :key="t"
                v-show="preview || i > 0"
                :class="{ active: period === i }"
                :aria-pressed="period === i"
                @click="period = i"
              >
                {{ t }}
              </button>
              </div>
              <button
                v-if="watching"
                class="expand"
                :aria-label="expanded ? '还原自选股列表' : '最大化图表'"
                :title="expanded ? '还原自选股列表 (Esc)' : '最大化图表'"
                @click="expanded = !expanded"
              >
                <Minimize v-if="expanded" :size="17" />
                <Maximize v-else :size="17" />
              </button>
            </div>
          </div>
          <Chart
            :stock="selected"
            :period="period"
            :rows="chartRows"
            :preview="preview"
            :dark="dark"
          >
            {{
              status.bars === 'loading'
                ? '正在加载走势…'
                : status.bars === 'error'
                  ? '暂时无法获取走势'
                  : '该时间段暂无数据'
            }}
            <button v-if="status.bars === 'error'" @click="loadHistory()">
              重新加载
            </button>
          </Chart>
          <div v-if="watching && inWatchlist" class="industry-detail">
            {{ selected.industry === '指数' ? '标的类型' : '所属行业' }}
            <span>{{ selected.industry || '—' }}</span>
          </div>
          <div v-if="!preview" class="chart-meta">
            <span v-if="selected.time"
              >快照 {{ timestamp(selected.time) }}</span
            >
            <span>K 线截至 <time>{{ chartRows.at(-1)?.label ?? '—' }}</time></span>
            <span v-if="partial">含未完成或缺失数据的周期</span>
            <span
              class="stale"
              v-if="chartStale || (status.bars === 'error' && chartRows.length)"
              >当前图表未更新</span
            >
            <select
              v-if="!isIndex(selected.code)"
              v-model="adjust"
              aria-label="复权方式"
            >
              <option value="forward">前复权</option>
              <option value="none">不复权</option>
              <option value="backward">后复权</option>
            </select>
          </div>
        </section>
      </div>
      <SectorBoard
        v-if="tab === '行情'"
        v-model:query="sectorQuery"
        v-model:heatmap="heatmap"
        :dark="dark"
        @expired="emit('expired')"
        :data="sectors"
        :status="status.sectors"
        :preview="preview"
        @retry="loadSectors"
      />
    </main>
  </div>
</template>

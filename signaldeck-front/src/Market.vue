<script setup lang="ts">
import type { LoginUser } from './types/account'
import type { StockId } from './types/ui'
import { computed, defineAsyncComponent, nextTick, ref } from 'vue'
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
  ArrowUp,
  ArrowDown,
  Pin,
  GripVertical,
  PencilLine,
} from 'lucide-vue-next'
import Brand from './Brand.vue'
import TrendLine from './TrendLine.vue'
import StockFacts from './StockFacts.vue'
import SectorBoard from './SectorBoard.vue'
import IndexConstituents from './IndexConstituents.vue'
import { price, pct, color } from './market'
import { followStats, isIndex, timestamp } from './quotes'
import { useMarket } from './useMarket'
import { tabs, insights } from './useNavigation'
import { WATCHLIST_LIMIT } from './useWatchlist'
import { useMarketLayout } from './useMarketLayout'
import { useWatchDrag } from './useWatchDrag'

const Chart = defineAsyncComponent(() => import('./Chart.vue'))
const NewsCenter = defineAsyncComponent(() => import('./NewsCenter.vue'))
const TechnicalAnalysis = defineAsyncComponent(() => import('./TechnicalAnalysis.vue'))
const IndustrySelection = defineAsyncComponent(() => import('./IndustrySelection.vue'))
const StrategyValidation = defineAsyncComponent(() => import('./StrategyValidation.vue'))
const industry = ref('')
const analysisTarget = ref<StockId|null>(null)
function openIndustry(code: string) {
  industry.value = code
  insight.value = '板块选股'
  switchTab('AI洞察')
  window.scrollTo(0, 0)
}
function analyzePick(stock: StockId) {
  analysisTarget.value = { code: stock.code, name: stock.name, industry: stock.industry }
  insight.value = '个股分析'
  window.scrollTo(0, 0)
}
const props = defineProps<{ user: LoginUser | null }>()
const emit = defineEmits(['logout', 'expired'])
const {
  preview,
  sectors,
  heatmap,
  sectorQuery,
  loadSectors,
  tab,
  insight,
  channel,
  switchTab,
  watched,
  pin, isPinned, reorder,
  watchFull,
  records, watchLocked, syncing, watchError, syncWatch, move: moveStock, version, canSkipImport, skipImport,
  vTrendRow,
  selected,
  valuation,
  period,
  adjust,
  panel,
  query,
  status,
  list,
  matches,
  overview,
  indexBoard,
  loadIndexBoard,
  groups,
  activeGroup,
  chartRows,
  chartStale,
  addToWatchlist,
  rememberName,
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
const inWatchlist = computed(() => !!selected.value && watched.value.includes(selected.value.code))
const follow = computed(() => selected.value ? records.value[selected.value.code] : undefined)
const performance = computed(() => follow.value && followStats(follow.value, selected.value!.price))
const stockDetail = computed(() => watching.value && selected.value && selected.value.industry !== '指数'
  && !isIndex(selected.value.code))
const editor = ref<HTMLDialogElement>()
const draft = ref<{name:string; thscode:string; remark:string; pinned:boolean; version:string} | null>(null)
function canMove(code: string, target: number) {
  const neighbor = matches.value[target]
  return !!neighbor && records.value[neighbor.code]?.pinned === records.value[code]?.pinned
}
async function edit(s: StockId) {
  const item = records.value[s.code]
  if (!item) return
  draft.value = { name: s.name, thscode: s.code, remark: item.remark || '', pinned: item.pinned, version: version.value }
  await nextTick()
  editor.value?.showModal()
}
async function saveEdit() {
  const { version, thscode, pinned, remark } = draft.value!
  if (await syncWatch('edit', { version, thscode, pinned, remark })) editor.value?.close()
}
const { draggingCode, insertion, begin, update, finish, cancel } =
  useWatchDrag(watched, isPinned, reorder, watchLocked, watching)
const failed = computed(() =>
  watching.value
    ? status.quotes === 'error' ||
      (watched.value.some(isIndex) && status.overview === 'error')
    : status.overview === 'error',
)
const partial = computed(() => (stockDetail.value ? chartRows.value.slice(-60) : chartRows.value).some(r => r.partial))
function open(name: string) {
  panel.value = panel.value === name ? '' : name
  query.value = ''
}
function submitSearch() {
  if (query.value.trim() && matches.value.length && !status.search)
    select(matches.value[0]!)
}
</script>
<template>
  <div class="market" :class="{ dark }" @click="panel = ''">
    <header>
      <div class="wrap bar">
        <Brand />
        <nav aria-label="主导航">
          <button
            v-for="name in tabs"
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
            <p v-if="watchError" role="alert" class="sync-error">
              {{ watchError }} <button @click="syncWatch()" :disabled="syncing">重试</button>
              <button v-if="canSkipImport" @click="skipImport">暂不导入</button>
            </p>
            <p v-else-if="watchFull">
              已选满 {{ WATCHLIST_LIMIT }} 个标的，可先移除再添加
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
            <div class="result" v-for="(s, i) in matches" :key="s.code">
              <button class="result-name" @click="select(s)">
                {{ s.name }}
                <small v-if="s.name !== s.code">{{ s.code }}</small>
              </button>
              <div class="watch-tools" v-if="panel === '管理自选股' && !query.trim() && records[s.code]">
                <button v-for="step in [-1, 1]" :key="step"
                  :disabled="watchLocked || !canMove(s.code, i + step)"
                  :aria-label="(step < 0 ? '上移' : '下移') + s.name" :title="step < 0 ? '上移' : '下移'"
                  @click="moveStock(s.code, step)">
                  <component :is="step < 0 ? ArrowUp : ArrowDown" :size="15" />
                </button>
                <button :class="{ active: records[s.code]!.pinned }" :disabled="watchLocked"
                  :aria-label="(records[s.code]!.pinned ? '取消置顶' : '置顶') + s.name"
                  :title="records[s.code]!.pinned ? '取消置顶' : '置顶'" @click="pin(s.code)">
                  <Pin :size="15" :fill="records[s.code]!.pinned ? 'currentColor' : 'none'" />
                </button>
                <button :disabled="watchLocked" :aria-label="'编辑备注' + s.name" title="编辑备注" @click="edit(s)">
                  <PencilLine :size="15" />
                </button>
              </div>
              <button
                :disabled="watchLocked || (watchFull && !watched.includes(s.code))"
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
    <NewsCenter v-if="tab === '资讯'" v-model:channel="channel" :preview="preview"
      :stocks="list" :syncing="syncing" :watch-error="watchError"
      @sync="syncWatch()" @stock-name="rememberName" @manage="open('管理自选股')" @expired="emit('expired')" />
    <div v-if="tab === 'AI洞察'" class="wrap insight-switch" role="group" aria-label="洞察类型">
      <button v-for="item in insights" :key="item" :aria-pressed="insight === item"
        @click="insight = item">{{ item }}</button>
    </div>
    <IndustrySelection v-if="tab === 'AI洞察' && insight === '板块选股'" v-model:industry="industry"
      :preview="preview" :stocks="list" :dark="dark" :add-to-watchlist="addToWatchlist"
      :watch-locked="watchLocked" :watch-full="watchFull" :watch-error="watchError"
      @retry-watch="syncWatch()" @expired="emit('expired')" @analyze="analyzePick" />
    <StrategyValidation v-else-if="tab === 'AI洞察' && insight === '策略验证'" :preview="preview" :dark="dark" @expired="emit('expired')" />
    <TechnicalAnalysis v-else-if="tab === 'AI洞察'" :initial-stock="analysisTarget" :preview="preview" :stocks="list" :dark="dark"
      @stock-name="rememberName"
      :add-to-watchlist="addToWatchlist" :watch-locked="watchLocked" :watch-full="watchFull"
      :watch-error="watchError" @retry-watch="syncWatch()" @expired="emit('expired')" />
    <main v-show="tab === '行情' || watching" class="wrap">
      <div class="summary">
        <h2 v-if="watching">
          自选股
          <small>{{ list.length }}{{ preview ? ' 只 · 模拟数据' : ' / ' + WATCHLIST_LIMIT + ' 只' }}</small>
        </h2>
        <div v-else class="overview-heading">
          <div class="index-groups" role="group" aria-label="指数分组">
            <button v-for="(group, i) in groups" :key="group.name" :aria-pressed="activeGroup === i"
              @click="activeGroup = i">{{ group.name }}</button>
          </div>
          <small v-if="preview">模拟数据</small>
          <small v-else>{{
            overviewTime
              ? '同花顺 · ' + overviewTime
              : status.overview === 'loading'
                ? '正在获取行情…'
                : '暂无指数快照'
          }}</small>
        </div>
        <div class="summary-actions">
          <button v-if="watching" @click.stop="open('管理自选股')">
            <Plus :size="17" /> 管理自选股
          </button>
          <button v-if="!preview" @click="refresh()" aria-label="刷新行情">
            <RefreshCw :size="16" /> 刷新
          </button>
        </div>
      </div>
      <p v-if="watching && watchError" role="alert" class="notice sync-error">
        {{ watchError }} <button @click="syncWatch()" :disabled="syncing">重试</button>
        <button v-if="canSkipImport" @click="skipImport">暂不导入</button>
      </p>
      <p v-if="failed" class="notice" role="status">
        部分行情暂时无法更新，请稍后重试。
      </p>
      <div v-if="tab === '行情'" class="indices" :class="{ pair: overview.length === 2 }">
        <button
          v-for="s in overview"
          :key="s.code"
          :aria-pressed="selected!.code === s.code"
          @click="select(s)"
        >
          <span class="index-name">
            {{ s.name }} <small v-if="s.stale" class="stale">缓存</small>
          </span>
          <span class="index-period">{{ s.points ? '近 ' + s.trendDays + ' 日' : '暂无走势' }}</span>
          <span class="index-data">
            <strong :class="color(s)">{{ price(s.price) }}</strong>
            <span class="index-change" :class="color(s)">
              <b>{{ pct(s) }}</b>
              <span v-if="Number.isFinite(s.delta)" class="delta">
                {{ s.delta! > 0 ? '+' : '' }}{{ price(s.delta) }}
              </span>
            </span>
          </span>
          <TrendLine :stock="s" highlight />
        </button>
      </div>
      <IndexConstituents v-if="tab === '行情' && activeGroup > 0 && selected"
        :index="selected" :board="indexBoard" :preview="preview" :status="status.constituents"
        @select="select($event)" @retry="loadIndexBoard" />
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
          <div v-for="(s, i) in list" :key="s.code" class="watch-item"
            :class="{ moving: draggingCode === s.code, before: insertion === i, after: insertion === list.length && i === list.length - 1 }"
            @pointerdown="begin($event, s.code)" @pointermove="update" @pointerup="finish"
            @pointercancel="cancel" @lostpointercapture="cancel" @keydown.esc="cancel">
            <div class="stock-actions">
              <button class="stock-pin" :aria-pressed="isPinned(s.code)" :disabled="watchLocked"
                :aria-label="(isPinned(s.code) ? '取消置顶' : '置顶') + s.name"
                :title="isPinned(s.code) ? '取消置顶' : '置顶'" @click.stop="pin(s.code)">
                <Pin :size="14" :fill="isPinned(s.code) ? 'currentColor' : 'none'" />
              </button>
              <button class="stock-grip" :disabled="watchLocked" title="拖动排序，或按 ↑ ↓ 调整组内顺序"
                @touchstart.prevent
                :aria-label="'调整' + s.name + '顺序，按上下方向键移动'"
                @keydown.up.prevent="moveStock(s.code, -1)" @keydown.down.prevent="moveStock(s.code, 1)">
                <GripVertical :size="16" />
              </button>
            </div>
          <button
            class="row"
            v-trend-row
            :data-code="s.code"
            @click="select(s, '自选股')"
            :title="timestamp(s.time)"
            :aria-pressed="selected!.code === s.code"
          >
            <span class="stock-label">
              <span class="stock-name" :title="s.name">
                <span class="name-text">{{ s.name }}</span>
                <span v-if="s.board" class="board-badge" :data-board="s.board.label"
                  :title="s.board.name" :aria-label="s.board.name">{{ s.board.label }}</span>
              </span>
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
          </div>
          <span v-if="!list.length && syncing" class="empty" role="status">正在同步自选股…</span>
          <button
            v-else-if="!list.length"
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
                <span v-if="watching && selected.board" class="board-badge"
                  :data-board="selected.board.label">{{ selected.board.name }}</span>
                <button
                  v-if="watching"
                  class="watch-star"
                  :aria-label="inWatchlist ? '移除自选' : '加入自选'"
                  :disabled="watchLocked || (watchFull && !inWatchlist)"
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
          <StockFacts v-if="stockDetail" :stock="selected" :valuation="valuation" />
          <Chart
            :detail="!!stockDetail"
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
            <div v-if="performance && follow" class="follow-summary">
              <span :title="follow.followPrice == null ? '加入时没有可用价格，无法计算涨跌幅' : '最新快照相对加入价格的涨跌幅，未计分红、送转或交易费用'">
                关注以来 <b :class="color(performance)">{{ pct(performance) }}</b>
              </span>
              <span>加入价 <b>{{ price(follow.followPrice) }}</b></span>
              <span>{{ performance.date }} 加入</span>
              <span v-if="performance.days != null">已关注 {{ performance.days }} 天</span>
            </div>
            {{ selected.industry === '指数' ? '标的类型' : '所属行业' }}
            <span class="industry-name">{{ selected.industry || '—' }}</span>
            <template v-if="follow">
              <button class="note-link" :disabled="watchLocked" @click="edit(selected)">
                <PencilLine :size="13" />{{ follow.remark ? '编辑备注' : '添加备注' }}
              </button>
              <p v-if="follow.remark" class="stock-note" :title="follow.remark">{{ follow.remark }}</p>
            </template>
          </div>
          <div v-if="!preview" class="chart-meta">
            <span v-if="selected.time"
              >快照 {{ timestamp(selected.time) }}</span
            >
            <span>K 线截至 <time>{{ chartRows.at(-1)?.label ?? '—' }}</time></span>
            <span v-if="partial">{{ stockDetail ? '* ' : '' }}含未完成或缺失数据的周期</span>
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
        @selection="openIndustry"
      />
    </main>
    <dialog ref="editor" class="watch-editor" aria-labelledby="edit-title" @click.stop @close="draft = null">
      <form v-if="draft" @submit.prevent="saveEdit">
        <h3 id="edit-title">{{ draft.name }} <small>{{ draft.thscode }}</small>
          <button type="button" aria-label="关闭备注" @click="editor?.close()"><X :size="18" /></button>
        </h3>
        <label for="watch-note">自选备注</label>
        <textarea id="watch-note" autofocus v-model="draft.remark" rows="5" maxlength="500"
          placeholder="记录关注这只标的的原因" />
        <div class="editor-line">
          <label><input type="checkbox" v-model="draft.pinned" /> 置顶</label>
          <small>{{ draft.remark.length }} / 500</small>
        </div>
        <p v-if="watchError" class="notice" role="alert">{{ watchError }}</p>
        <p v-if="version !== draft.version" class="notice">列表已更新，请重新打开备注核对。</p>
        <div class="editor-actions">
          <button type="button" @click="editor?.close()">取消</button>
          <button type="submit" :disabled="watchLocked || version !== draft.version">保存</button>
        </div>
      </form>
    </dialog>
  </div>
</template>

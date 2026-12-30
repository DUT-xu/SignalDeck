// 仅由 vue-tsc 编译。没有网络调用，错误示例在约束被意外放宽时也会导致检查失败。
import { marketApi, userApi } from '../src/api.ts'
import { readAnalysis } from '../src/analysisStream.ts'
import type { LoginUser, WatchChange } from '../src/types/account'
import type { History, NewsPage, Instrument, Quotes, IndexBoard } from '../src/types/market'
import type { SelectionResult, CombinedView, SelectionDetail, SelectionView } from '../src/types/selection'
import type { ValidationRoutes, Horizon } from '../src/types/validation'
import type { AnalysisFacts, TechnicalRequest } from '../src/types/analysis'

declare function expectType<T>(value: T): void

export async function checkEndpoints(signal: AbortSignal, response: Response) {
  expectType<LoginUser | null>(await userApi('get/login'))
  expectType<LoginUser>(await userApi('login', { userAccount: 'test', userPassword: 'example' }))
  // @ts-expect-error 注册需要二次确认
  userApi('register', { userAccount: 'test', userPassword: 'example' })
  expectType<WatchChange<'sort'>>({ version: '1', codes: ['600000.SH'] })
  // @ts-expect-error 乐观锁版本必须是字符串
  expectType<WatchChange<'remove'>>({ version: 1, thscode: '600000.SH' })

  expectType<Quotes>(await marketApi('overview', {}, signal))
  expectType<IndexBoard>(await marketApi('constituents', { code: '000300.SH' }, signal))
  expectType<History>(await marketApi('bars', { code: '600000.SH', interval: '1mo' }, signal))
  expectType<Instrument[]>(await marketApi('search', { q: '6000', limit: 8 }, signal))
  expectType<NewsPage>(await marketApi('news', { channel: 'flash', cursor: '123' }, signal))
  // @ts-expect-error 分页游标应按原字符串回传
  marketApi('news', { cursor: 123 }, signal)
  // @ts-expect-error 行情批量查询使用 codes
  marketApi('quotes', { code: '600000.SH' }, signal)
  // @ts-expect-error 仅支持日、周、月
  marketApi('bars', { code: '600000.SH', interval: '1h' }, signal)
  // @ts-expect-error 实时市盈率允许缺失
  expectType<number>((await marketApi('valuation', { code: '600000.SH' }, signal)).peTtm)
  // @ts-expect-error 资讯分页没有 K 线数据
  expectType<History>(await marketApi('news', {}, signal))

  expectType<TechnicalRequest>({ code: '600000.SH', focus: 'risk' })
  await readAnalysis(response, (...[event, data]) => {
    if (event === 'facts') expectType<AnalysisFacts>(data)
    if (event === 'delta') {
      expectType<string>(data)
      // @ts-expect-error 文本片段不能作为指标数据使用
      expectType<AnalysisFacts>(data)
    }
  })
}

export function checkSelection(
  board: SelectionResult<'boards/881273.TI'>,
  comparison: SelectionResult<'boards/881273.TI/combined/test'>,
  stock: SelectionResult<'runs/test/stocks/600000.SH'>,
  detail: ValidationRoutes['validation/batches/881273.TI/2026-12-01?horizon=5'],
) {
  expectType<SelectionView>(board)
  expectType<CombinedView>(comparison)
  expectType<SelectionDetail>(stock)
  expectType<Horizon>(detail.horizon)
  // @ts-expect-error 尚未结算时没有结果
  void detail.window.results
  // @ts-expect-error 仅支持 1、5、10、20、60 个交易日
  expectType<Horizon>(30)
}

import test from 'node:test'
import assert from 'node:assert/strict'
import { mergeNews, newsAge, newsDay, newsDelay, newsLink, topicImage } from '../src/news.js'

test('相对时间按分钟更新，跨日满 24 小时显示上海日期', () => {
  const t = Date.parse('2026-12-17T23:56:00+08:00')
  assert.equal(newsAge(null, t), '—')
  assert.equal(newsAge(t, t + 59999), '刚刚')
  assert.equal(newsAge(t, t + 300000), '5 分钟前')
  assert.equal(newsAge(t, t + 3600000), '1 小时前')
  assert.equal(newsAge(t, t + 86400000), '2026-12-17')
  assert.equal(newsAge(t, t - 600000), '2026-12-17 23:56')
})

test('专题首图、缩略图分别缓存，WebP 直接加载', () => {
  const root = 'https://u.thsi.cn/imgsrc/news/'
  assert.equal(topicImage(root + 'a.jpg', false), '/api/market/news/cover?file=a.jpg')
  assert.equal(topicImage(root + 'a.jpg', true), '/api/market/news/cover?file=a.jpg&featured=true')
  assert.equal(topicImage(root + 'a.webp', false), root + 'a.webp')
  assert.equal(topicImage('', true), '')
})

test('快讯按 ID 去重并保留长序号，增量更新不丢历史', () => {
  const first = { id: '9007199254740992', time: 2 }
  const newer = { id: '9007199254740993', time: 3 }
  const previous = { id: 'a', time: 1 }
  assert.deepEqual(mergeNews([first, previous], [newer, first], 'flash'), [newer, first, previous])
  assert.deepEqual(mergeNews([previous], [first, previous], 'topics'), [previous, first])
})

test('资讯以北京时间显示，午休和周末只降低快讯刷新频率', () => {
  assert.equal(newsDay(Date.parse('2026-12-17T16:01:00Z')), '2026-12-18')
  assert.equal(newsDelay(Date.parse('2026-12-18T02:01:00Z')), 60000)
  assert.equal(newsDelay(Date.parse('2026-12-18T04:01:00Z')), 300000)
  assert.equal(newsDelay(Date.parse('2026-12-19T02:01:00Z')), 300000)
})

test('原文链接限制到同花顺域名，拒绝脚本和伪装域名', () => {
  const article = 'https://news.10jqka.com.cn/20261218/abc.shtml'
  assert.equal(newsLink(article), article)
  for (const url of ['javascript:alert(1)', 'https://10jqka.com.cn.invalid/', 'https://invalid10jqka.com.cn/',
      'https://other.com@news.10jqka.com.cn/', '']) assert.equal(newsLink(url), '')
})

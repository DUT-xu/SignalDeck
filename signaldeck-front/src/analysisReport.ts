// 与 TechnicalAgent 的五个标题对应。模型输出只作为纯文本，不解析任意 HTML。
const titles = ['核心判断', '趋势与动能', '量价与关键区间', '观察建议', '风险与局限']
const heading = new RegExp('【(' + titles.join('|') + ')】', 'gu')

// 只在完整的句子或分句边界拆分，保留小数、语句顺序和同一句中的跨周期比较。
function paragraphs(text: string, title: string) {
  const technical = title === '趋势与动能' || title === '量价与关键区间'
  const advice = title === '观察建议'
  const boundary = technical
    ? /(?<=[。！？；])\s*(?=[日周月]线|上方压力|下方支撑)/gu
    : /(?<=[。！？；])\s*(?=[上下]行情[景形况]\s*[:：])/gu
  if (technical || advice) text = text.replace(boundary, '\n')
  if (title === '风险与局限') text = text.replace(/。(?=\S)/gu, '。\n')
  return text.split(/\n+/u).map(s => s.trim()).filter(Boolean).map(line => {
    let label
    if (technical) label = line.match(/^(上方压力|下方支撑|[日周月]线(?![与和及、或]))/u)?.[0]
    if (advice) label = line.match(/^[上下]行情[景形况](?=\s*[:：])/u)?.[0]
    return label ? { label, text: line.slice(label.length).replace(/^\s*[:：]\s*/u, '') } : { text: line }
  })
}

export function reportSections(answer: string, streaming = false) {
  // 标题可能跨多个 SSE 分片。只暂存可能组成标题的尾巴，停止生成后保留未完成的原文。
  const tail = answer.lastIndexOf('【')
  if (streaming && tail !== -1 && titles.some(t => ('【' + t).startsWith(answer.slice(tail)))) {
    answer = answer.slice(0, tail)
  }
  const chunks = answer.split(heading)
  const result = []
  for (let i = 0; i < chunks.length; i += 2) {
    const title = chunks[i - 1] || ''
    const lines = paragraphs(chunks[i]!, title)
    if (title || lines.length) result.push({ title, lines })
  }
  return result
}

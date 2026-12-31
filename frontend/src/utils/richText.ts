/**
 * 轻量富文本渲染：先整体转义 HTML，再识别受控标记，杜绝注入。
 * - 【关键信息】 → <mark> 高亮
 * - **加粗**    → <strong>（模型若仍输出 Markdown 时的兜底）
 */
function escapeHtml(text: string): string {
  return text
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;')
}

export function renderRichText(text?: string | null): string {
  if (!text) {
    return ''
  }
  let html = escapeHtml(text)
  html = html.replace(/【([^】\n]{1,60})】/g, '<mark>$1</mark>')
  html = html.replace(/\*\*(.+?)\*\*/g, '<strong>$1</strong>')
  return html
}

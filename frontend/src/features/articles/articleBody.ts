/** Bật/tắt tiêu đề nhỏ ("## ") cho dòng đang đặt con trỏ; trả về chữ mới và vị trí con trỏ mới. */
export function toggleHeading(text: string, caret: number) {
  const start = text.lastIndexOf('\n', caret - 1) + 1
  const line = text.slice(start)
  const marked = /^## ?/.exec(line)?.[0]
  if (marked) return { text: text.slice(0, start) + line.slice(marked.length), caret: Math.max(start, caret - marked.length) }
  return { text: `${text.slice(0, start)}## ${line}`, caret: caret + 3 }
}

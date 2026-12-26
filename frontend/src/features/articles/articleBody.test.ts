import { expect, test } from 'vitest'
import { toggleHeading } from './articleBody'

test('đặt và bỏ tiêu đề nhỏ cho đúng dòng đang đứng', () => {
  const marked = toggleHeading('Đoạn một\nĐiều kiện\nĐoạn ba', 12)
  expect(marked).toEqual({ text: 'Đoạn một\n## Điều kiện\nĐoạn ba', caret: 15 })
  expect(toggleHeading(marked.text, marked.caret)).toEqual({ text: 'Đoạn một\nĐiều kiện\nĐoạn ba', caret: 12 })
  expect(toggleHeading('', 0)).toEqual({ text: '## ', caret: 3 })
})

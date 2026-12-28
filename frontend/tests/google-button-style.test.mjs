import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { test } from 'vitest'

// Google bỏ qua cú bấm khi nút của họ trong suốt hoặc bị ẩn, mà không báo lỗi (#233).
test('the official Google button is never hidden by CSS', async () => {
  const css = await readFile('src/features/shop/shop.css', 'utf8')
  const rules = [...css.matchAll(/\.af-google-signin(?: > div)? \{[^}]*\}/g)].map(([rule]) => rule)
  assert.equal(rules.length, 2)
  for (const rule of rules) assert.doesNotMatch(rule, /opacity|visibility|clip|filter|absolute/)
})

import { describe, expect, it } from 'vitest'
import { cartHint } from './cartHint'

const plain = (text: string) => text.replace(/\s/g, ' ')

describe('cartHint', () => {
  it('giỏ không có bình đổi vỏ thì không nhắc cọc vỏ', () => {
    expect(cartHint({ count: 0, status: 'none' })).toBe('Chưa gồm phí giao.')
  })

  it('biết giá cọc thì ghi số tiền cọc dự kiến và số vỏ', () => {
    expect(plain(cartHint({ count: 2, status: 'ready', amount: 100000 }))).toBe(
      'Chưa gồm phí giao. Nếu chưa có vỏ để đổi, cọc vỏ dự kiến 100.000 ₫ (2 vỏ).',
    )
  })

  it('giá cọc bằng 0 thì không nhắc cọc', () => {
    expect(cartHint({ count: 1, status: 'ready', amount: 0 })).toBe('Chưa gồm phí giao.')
  })

  it('chưa biết giá cọc thì không ghi số, báo cửa hàng sẽ báo', () => {
    for (const status of ['loading', 'error', 'partial'] as const) {
      expect(cartHint({ count: 1, status })).toBe('Chưa gồm phí giao. Nếu chưa có vỏ để đổi, cửa hàng sẽ báo tiền cọc vỏ.')
    }
  })
})

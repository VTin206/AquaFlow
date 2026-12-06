import { describe, expect, it } from 'vitest'
import { jugsPerMonth } from './waterEstimate'

describe('jugsPerMonth', () => {
  it('làm tròn lên theo dung tích bình', () => {
    // 4 người x 2 lít x 30 ngày = 240 lít; 240 / 19 = 12,6 -> 13 bình
    expect(jugsPerMonth(4, 19)).toBe(13)
    expect(jugsPerMonth(1, 20)).toBe(3)
  })
  it('ít nhất 1 bình', () => {
    expect(jugsPerMonth(0, 19)).toBe(1)
  })
})

import { describe, expect, it } from 'vitest'
import { formatPhone } from './format'

describe('formatPhone', () => {
  it('tách số di động 10 số theo 4-3-3', () => {
    expect(formatPhone('0378786152')).toBe('0378 786 152')
    expect(formatPhone('0378.786.152')).toBe('0378 786 152')
    expect(formatPhone('+84378786152')).toBe('0378 786 152')
  })
  it('tách số bàn 11 số theo 3-4-4', () => {
    expect(formatPhone('02834567890')).toBe('028 3456 7890')
  })
  it('giữ nguyên số đã che, số lạ và rỗng', () => {
    expect(formatPhone('090****567')).toBe('090****567')
    expect(formatPhone('1900 6868')).toBe('1900 6868')
    expect(formatPhone(undefined)).toBe('')
  })
})

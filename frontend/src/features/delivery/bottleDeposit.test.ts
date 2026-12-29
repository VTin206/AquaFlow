import { expect, test } from 'vitest'
import { depositShortfall, expectedReturn, maxReturn } from './bottleDeposit'

const lines = [
  { bottleTypeId: 1, name: '20L', given: 3, returned: 1, unitDeposit: 50000 },
  { bottleTypeId: 2, name: '10L', given: 2, returned: 2, unitDeposit: 30000 },
]

test('tính cọc cho phần vỏ chưa thu theo từng loại', () => {
  expect(depositShortfall(lines)).toMatchObject({ bottles: 2, total: 100000 })
})

test('khách trả thêm vỏ nợ cũ: điền sẵn theo đơn, tối đa là số vỏ khách đang giữ', () => {
  const owing = { ...lines[0], returned: 0, returnable: 6 }
  expect([expectedReturn(owing), maxReturn(owing)]).toEqual([3, 6])
  // Khách đã trả bớt ở quầy thì không điền quá số đang giữ.
  expect(expectedReturn({ ...owing, returnable: 1 })).toBe(1)
  // Đã nhận dư ở lần trước: không ra số âm.
  expect([expectedReturn({ ...owing, returned: 5, returnable: 1 }), depositShortfall([{ ...owing, returned: 5 }]).total]).toEqual([0, 0])
  expect(maxReturn(lines[0])).toBe(2)
})

test('trừ số vỏ đang nhập và không âm khi khách trả đủ', () => {
  const result = depositShortfall(lines, { '1': 5 })
  expect(result.bottles).toBe(0)
  expect(result.total).toBe(0)
  expect(depositShortfall(lines, { '1': 1 }).total).toBe(50000)
})

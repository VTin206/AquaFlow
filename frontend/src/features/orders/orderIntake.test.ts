import { expect, test } from 'vitest'
import { toLiveOrderInput, toLiveOrderUpdate, type IntakeValues } from './orderIntake'

const values: IntakeValues = {
  phone: '0901234567',
  customer: 'Khách',
  method: 'Giao tận nơi',
  channel: 'Điện thoại',
  address: '12 Lê Lợi',
  stairFloor: 3,
  lines: [{ productId: '1', quantity: 2 }],
}

test('đơn giao tận nơi gửi số tầng để tính phí giao, đơn tại quầy thì không', () => {
  expect(toLiveOrderInput(values, undefined).stairFloor).toBe(3)
  expect(toLiveOrderInput({ ...values, stairFloor: undefined }, undefined).stairFloor).toBe(0)
  expect(toLiveOrderInput({ ...values, method: 'Tại quầy' }, undefined).stairFloor).toBe(0)
})

test('sửa đơn không gửi số tầng, phí tính theo số tầng đã lưu', () => {
  expect(toLiveOrderUpdate(values)).not.toHaveProperty('stairFloor')
})

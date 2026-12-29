import { expect, test } from 'vitest'
import { stopNote, stopPlace } from './stopDetails'

test('địa chỉ kèm phường, không lặp khi địa chỉ đã ghi phường', () => {
  expect(stopPlace('12 Nguyễn Trãi', 'Phường Bến Thành')).toBe('12 Nguyễn Trãi, Phường Bến Thành')
  expect(stopPlace('12 Nguyễn Trãi, phường Bến Thành', 'Phường Bến Thành')).toBe('12 Nguyễn Trãi, phường Bến Thành')
  expect(stopPlace('12 Nguyễn Trãi', null)).toBe('12 Nguyễn Trãi')
  expect(stopPlace(null, undefined)).toBe('')
})

test('ghi chú nhiều dòng gộp thành một dòng', () => {
  expect(stopNote('Gọi trước 15 phút\nSố tầng đi thang bộ: 3')).toBe('Gọi trước 15 phút · Số tầng đi thang bộ: 3')
  expect(stopNote('Gửi bảo vệ\nSố tầng đi thang bộ: 0')).toBe('Gửi bảo vệ')
  expect(stopNote('Số tầng đi thang bộ: 0')).toBe('')
  expect(stopNote(null)).toBe('')
})

import { expect, test } from 'vitest'
import type { Vehicle } from './deliveryApi'
import { driverLabel, operatorOptions, suggestVehicle, vehicleBlocker, vehicleLabel } from './vehiclePlan'

const vehicle = (id: number, capacity: number, extra: Partial<Vehicle> = {}): Vehicle => ({
  id,
  plate: `XE-${id}`,
  name: null,
  capacity,
  active: true,
  busyTripId: null,
  ...extra,
})

test('gợi ý xe nhỏ nhất còn rảnh mà chở đủ số kiện', () => {
  const fleet = [vehicle(1, 60), vehicle(2, 20), vehicle(3, 10), vehicle(4, 15, { busyTripId: 7 }), vehicle(5, 12, { active: false })]
  expect(suggestVehicle(fleet, 12)?.id).toBe(2)
  expect(suggestVehicle(fleet, 8)?.id).toBe(3)
  expect(suggestVehicle(fleet, 61)).toBeUndefined()
})

test('ghi rõ vì sao không chọn được xe', () => {
  expect(vehicleBlocker(vehicle(1, 10, { busyTripId: 3 }), 5)).toBe('đang ở chuyến #3')
  expect(vehicleBlocker(vehicle(1, 10), 14)).toBe('thiếu 4 kiện')
  expect(vehicleBlocker(vehicle(1, 10), 10)).toBeUndefined()
  expect(vehicleLabel(vehicle(1, 10, { name: 'Ba gác' }), 14)).toBe('Ba gác · 10 kiện · XE-1 · thiếu 4 kiện')
  expect(vehicleLabel(vehicle(1, 10), 4)).toBe('XE-1 · 10 kiện')
  expect(driverLabel({ id: 1, name: 'An', busyTripId: 9 })).toBe('An · đang ở chuyến #9')
  expect(driverLabel({ id: 2, name: 'Bình', busyTripId: null })).toBe('Bình')
})

test('người đang ở chuyến khác bị khóa và xếp sau người rảnh', () => {
  const staff = [
    { id: 1, name: 'An', busyTripId: 9 },
    { id: 2, name: 'Bình', busyTripId: null },
  ]
  expect(operatorOptions(staff)).toEqual([
    { value: 2, label: 'Bình', disabled: false },
    { value: 1, label: 'An · đang ở chuyến #9', disabled: true },
  ])
  // Đổi người cho chuyến #9: An là người phụ trách hiện tại, không phải đang bận chuyến khác.
  expect(operatorOptions(staff, 9)[0]).toEqual({ value: 1, label: 'An · đang phụ trách', disabled: false })
})

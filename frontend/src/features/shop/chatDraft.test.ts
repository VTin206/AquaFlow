import dayjs from 'dayjs'
import { expect, test } from 'vitest'
import { composerHint, missingParts, nextSlots, toDraftUpdate, withProduct } from './chatDraft'
import type { OrderDraft } from './messageOrderApi'

test('xếp câu còn thiếu của backend vào đúng dòng của đơn', () => {
  const parts = (missingInformation: string[]) => [...missingParts({ missingInformation })].sort()
  expect(parts(['sản phẩm và số lượng', 'tên người nhận', 'số điện thoại hợp lệ'])).toEqual(['items', 'recipient'])
  expect(parts(['địa chỉ giao hàng', 'phường/xã giao hàng'])).toEqual(['address'])
  for (const time of [
    'ngày và giờ giao',
    'ngày giao',
    'khung giờ giao hợp lệ',
    'khung giờ giao (chỉ có ngày chưa đủ)',
    'ngày và giờ giao trong tương lai',
  ])
    expect(parts([time])).toEqual(['time'])
})

test('chữ mờ trong ô chat là cú pháp của đúng phần còn thiếu', () => {
  const hint = (...missingInformation: string[]) => composerHint({ status: 'NEEDS_INFO', missingInformation })
  expect(hint('tên người nhận', 'phường/xã giao hàng', 'ngày và giờ giao')).toBe('[Tên], [Phường], [Ngày giao], [Từ giờ - đến giờ]')
  expect(hint('sản phẩm và số lượng', 'số điện thoại hợp lệ', 'địa chỉ giao hàng')).toBe('[Số lượng] [Sản phẩm], [SĐT], [Địa chỉ]')
  expect(hint('ngày giao')).toBe('[Ngày giao]')
  expect(hint('khung giờ giao (chỉ có ngày chưa đủ)')).toBe('[Từ giờ - đến giờ]')
  expect(hint('khung giờ giao hợp lệ')).toBe('[Từ giờ - đến giờ]')
  expect(hint('ngày và giờ giao trong tương lai')).toBe('[Ngày giao], [Từ giờ - đến giờ]')
  expect(composerHint({ status: 'READY', missingInformation: [] })).toBe('Nhập tin nhắn…')
  const start = '[Số lượng] [Sản phẩm], [Địa chỉ], [Ngày giao], [Từ giờ - đến giờ]'
  expect(composerHint(null)).toBe(start)
  expect(composerHint({ status: 'CONFIRMED', missingInformation: [] })).toBe(start)
})

test('gợi ý khung giờ bỏ khung đã bắt đầu và nối sang hôm sau', () => {
  const labels = (time: string) => nextSlots(3, dayjs(time)).map((slot) => slot.label)
  expect(labels('2030-03-04T09:00')).toEqual(['Trưa nay', 'Chiều nay', 'Tối nay'])
  expect(labels('2030-03-04T14:00')).toEqual(['Tối nay', 'Sáng mai', 'Trưa mai'])
  const [first] = nextSlots(1, dayjs('2030-03-04T21:00'))
  expect(first.from).toBe(dayjs('2030-03-05T08:00').toISOString())
  expect(first.until).toBe(dayjs('2030-03-05T11:00').toISOString())
})

test('số điện thoại và phường không hợp lệ không làm hỏng cả lần lưu', () => {
  const draft = { items: [], recipientPhone: '12345', deliveryArea: 'Gò Vấp' } as unknown as OrderDraft
  expect(toDraftUpdate(draft)).toMatchObject({ recipientPhone: null, deliveryArea: '' })
  expect(toDraftUpdate({ ...draft, recipientPhone: '090 123 4567', deliveryArea: 'Phường Bến Thành' })).toMatchObject({
    recipientPhone: '0901234567',
    deliveryArea: 'Phường Bến Thành',
  })
})

test('thêm sản phẩm đã có thì tăng số lượng, không tạo dòng trùng', () => {
  const lavie = { id: '2', name: 'Lavie', price: 15000 }
  const once = withProduct([], lavie)
  expect(withProduct(once, lavie)).toEqual([{ productId: 2, productName: 'Lavie', quantity: 2, unitPrice: 15000, lineTotal: 30000 }])
})

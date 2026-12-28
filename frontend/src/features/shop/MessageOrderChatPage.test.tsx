// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { MemoryRouter, Route, Routes } from 'react-router'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { MessageOrderChatPage } from './MessageOrderChatPage'
import { customerAccountApi } from './customerAccountApi'
import { messageOrderApi, type OrderDraft } from './messageOrderApi'
import { ApiError } from '@/shared/api/client'
import dayjs from 'dayjs'
import { slotWindow } from '@/shared/utils/deliveryWindow'

vi.mock('./messageOrderApi', () => ({
  messageOrderApi: { history: vi.fn(), send: vi.fn(), drafts: vi.fn(), draft: vi.fn(), update: vi.fn(), confirm: vi.fn(), cancel: vi.fn() },
}))
const catalog = vi.hoisted(() => ({ items: [] as { id: string; name: string; price: number; unit: string }[] }))
vi.mock('./shopService', () => ({ useShopProducts: () => ({ data: catalog.items }), useBestSellerIds: () => [] }))
vi.mock('@/features/auth/useAuth', () => ({ useAuth: () => ({ user: { email: 'khach@example.com' } }) }))
vi.mock('./customerAccountApi', async (original) => ({
  ...(await original<typeof import('./customerAccountApi')>()),
  customerAccountApi: { addresses: vi.fn() },
}))

const readyDraft: OrderDraft = {
  id: 8,
  channel: 'WEBSITE',
  status: 'READY',
  recipientName: 'Lan',
  recipientPhone: '0901234567',
  deliveryAddress: '12 Lê Lợi',
  deliveryArea: 'Phường Bến Thành',
  requestedDeliveryAt: '2026-12-17T02:00:00Z',
  requestedDeliveryUntil: '2026-12-17T05:00:00Z',
  phoneVerified: false,
  note: null,
  confirmedOrderId: null,
  expiresAt: '2026-12-17T00:00:00Z',
  updatedAt: '2026-12-16T00:00:00Z',
  subtotal: 20000,
  stairFloor: 0,
  deliveryFee: 15000,
  total: 35000,
  missingInformation: [],
  productQuestions: [],
  items: [{ productId: 1, productName: 'Aquafina', quantity: 2, unitPrice: 10000, lineTotal: 20000 }],
}

/** Giả lập bề rộng màn hình cho useNarrow và antd. */
const showOnPhone = (phone: boolean) =>
  vi.stubGlobal('matchMedia', (query: string) => ({
    matches: phone && query.includes('max-width: 850px'),
    media: query,
    addEventListener() {},
    removeEventListener() {},
    addListener() {},
    removeListener() {},
  }))

beforeEach(() => {
  vi.clearAllMocks()
  showOnPhone(false)
  catalog.items = []
  vi.mocked(customerAccountApi.addresses).mockResolvedValue([])
  vi.mocked(messageOrderApi.history).mockResolvedValue([])
  vi.mocked(messageOrderApi.drafts).mockResolvedValue([])
  vi.stubGlobal(
    'ResizeObserver',
    class {
      observe() {}
      unobserve() {}
      disconnect() {}
    },
  )
  vi.mocked(messageOrderApi.send).mockResolvedValue([
    { id: 1, direction: 'INBOUND', content: '2 thùng Aquafina', createdAt: new Date().toISOString() },
    { id: 2, direction: 'OUTBOUND', content: 'Bạn bổ sung địa chỉ giao giúp mình nhé.', createdAt: new Date().toISOString() },
  ])
})
afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

function showChat() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={['/shop/chat']}>
        <Routes>
          <Route path="/shop/chat" element={<MessageOrderChatPage />} />
          <Route path="/shop/orders/:id" element={<p>Trang đơn hàng</p>} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>,
  )
}

const message = () => screen.getByLabelText<HTMLTextAreaElement>('Nội dung tin nhắn')
const orderButton = () => screen.getByRole<HTMLButtonElement>('button', { name: 'Đặt hàng' })
/** Backend giả: lưu là trả lại đúng phần vừa gửi. */
const echoUpdates = () =>
  vi.mocked(messageOrderApi.update).mockImplementation(async (_id, body) => ({
    ...readyDraft,
    ...body,
    items: body.items.map((item) => ({ ...item, productName: `SP ${item.productId}`, unitPrice: 10000, lineTotal: item.quantity * 10000 })),
    updatedAt: '2026-12-16T01:00:00Z',
  }))

test('Enter gửi tin, tin hiện ngay và Shift+Enter thì không gửi', async () => {
  let reply: (messages: Awaited<ReturnType<typeof messageOrderApi.send>>) => void = () => {}
  vi.mocked(messageOrderApi.send).mockReturnValue(new Promise((resolve) => (reply = resolve)))
  showChat()
  await screen.findByText('Bạn cần đặt nước gì?')
  fireEvent.change(message(), { target: { value: '2 thùng Aquafina' } })
  fireEvent.keyDown(message(), { key: 'Enter', shiftKey: true })
  expect(messageOrderApi.send).not.toHaveBeenCalled()
  fireEvent.keyDown(message(), { key: 'Enter' })
  expect(await screen.findByText('2 thùng Aquafina', { selector: 'p' })).toBeTruthy()
  expect(screen.getByRole('status', { name: 'Đang trả lời' })).toBeTruthy()
  expect(message().value).toBe('')
  await waitFor(() => expect(messageOrderApi.send).toHaveBeenCalledWith('2 thùng Aquafina'))
  reply([{ id: 2, direction: 'OUTBOUND', content: 'Bạn bổ sung địa chỉ giao giúp mình nhé.', createdAt: new Date().toISOString() }])
  expect(await screen.findByText('Bạn bổ sung địa chỉ giao giúp mình nhé.')).toBeTruthy()
  expect(screen.queryByRole('status', { name: 'Đang trả lời' })).toBeNull()
})

test('câu mẫu lấy từ hàng đang bán và chỉ điền vào ô nhập', async () => {
  catalog.items = [{ id: '1', name: 'Aquafina', price: 10000, unit: 'Thùng' }]
  showChat()
  fireEvent.click(await screen.findByRole('button', { name: 'Cho tôi 2 thùng Aquafina' }))
  expect(message().value).toBe('Cho tôi 2 thùng Aquafina')
  expect(messageOrderApi.send).not.toHaveBeenCalled()
})

test('đơn thiếu địa chỉ và giờ: bấm gợi ý là lưu thẳng vào nháp, giữ tên khách đã nhắn', async () => {
  vi.mocked(customerAccountApi.addresses).mockResolvedValue([
    {
      id: 1,
      customerId: 1,
      recipientName: 'Mai',
      recipientPhone: '0912345678',
      addressLine: '5 Pasteur',
      area: 'Phường Sài Gòn',
      isDefault: true,
    },
    {
      id: 2,
      customerId: 1,
      recipientName: 'Mai',
      recipientPhone: '0912345678',
      addressLine: 'Ngoài vùng giao',
      area: 'Gò Vấp',
      isDefault: false,
    },
  ])
  vi.mocked(messageOrderApi.drafts).mockResolvedValue([
    {
      ...readyDraft,
      status: 'NEEDS_INFO',
      deliveryAddress: null,
      deliveryArea: null,
      recipientPhone: null,
      requestedDeliveryAt: null,
      requestedDeliveryUntil: null,
      missingInformation: ['số điện thoại hợp lệ', 'địa chỉ giao hàng', 'ngày và giờ giao'],
    },
  ])
  echoUpdates()
  showChat()
  fireEvent.click(await screen.findByRole('button', { name: '5 Pasteur' }))
  expect(screen.queryByRole('button', { name: 'Ngoài vùng giao' })).toBeNull()
  await waitFor(() =>
    expect(messageOrderApi.update).toHaveBeenCalledWith(
      8,
      expect.objectContaining({
        deliveryAddress: '5 Pasteur',
        deliveryArea: 'Phường Sài Gòn',
        recipientName: 'Lan',
        recipientPhone: '0912345678',
      }),
    ),
  )
})

/** Mở lịch, chọn ngày (và khung nếu có) rồi bấm OK. */
async function pickSlot(date: string, slot?: string) {
  const input = await screen.findByLabelText('Ngày và khung giờ giao')
  fireEvent.mouseDown(input)
  fireEvent.click(input)
  await screen.findByText('Sáng 08:00–11:00')
  fireEvent.click(document.querySelector(`td[title="${date}"]`)!)
  if (slot) fireEvent.click(screen.getByLabelText(slot))
  expect(messageOrderApi.update).not.toHaveBeenCalled()
  fireEvent.click(screen.getByRole('button', { name: 'OK' }))
}

test('chọn khung giờ mới thì tự lưu rồi mới cho đặt hàng', async () => {
  const morning = slotWindow(dayjs('2030-03-04'), 'morning')
  const afternoon = slotWindow(dayjs('2030-03-05'), 'afternoon')
  vi.mocked(messageOrderApi.drafts).mockResolvedValue([
    { ...readyDraft, requestedDeliveryAt: morning.from.toISOString(), requestedDeliveryUntil: morning.until.toISOString() },
  ])
  echoUpdates()
  showChat()
  expect((await screen.findByLabelText<HTMLInputElement>('Ngày và khung giờ giao')).value).toBe('04/03/2030 · Sáng 08:00–11:00')
  await pickSlot('2030-03-05', 'Chiều 14:00–17:00')
  expect(orderButton().disabled).toBe(true)
  await waitFor(() =>
    expect(messageOrderApi.update).toHaveBeenCalledWith(
      8,
      expect.objectContaining({
        requestedDeliveryAt: afternoon.from.toISOString(),
        requestedDeliveryUntil: afternoon.until.toISOString(),
      }),
    ),
  )
  await waitFor(() => expect(orderButton().disabled).toBe(false))
  expect(screen.getByLabelText<HTMLInputElement>('Ngày và khung giờ giao').value).toBe('05/03/2030 · Chiều 14:00–17:00')
})

test('đổi ngày mà chưa chọn khung giờ thì chưa lưu', async () => {
  const at = dayjs('2030-03-04T09:00:00').toISOString()
  const until = dayjs('2030-03-04T12:00:00').toISOString()
  vi.mocked(messageOrderApi.drafts).mockResolvedValue([{ ...readyDraft, requestedDeliveryAt: at, requestedDeliveryUntil: until }])
  showChat()
  // Giờ khách nhắn không khớp khung nào vẫn hiện đúng.
  expect((await screen.findByLabelText<HTMLInputElement>('Ngày và khung giờ giao')).value).toBe('04/03/2030 · 09:00–12:00')
  await pickSlot('2030-03-05')
  expect(await screen.findByText('Chọn khung giờ nhận hàng.')).toBeTruthy()
  expect(messageOrderApi.update).not.toHaveBeenCalled()
})

test('sửa người nhận giữ nguyên giờ giao khách đã nhắn', async () => {
  vi.mocked(messageOrderApi.drafts).mockResolvedValue([readyDraft])
  echoUpdates()
  showChat()
  fireEvent.click(await screen.findByRole('button', { name: /Người nhận/ }))
  fireEvent.change(await screen.findByLabelText('Tên người nhận'), { target: { value: 'Mai' } })
  fireEvent.click(screen.getByRole('button', { name: 'Xong' }))
  await waitFor(() =>
    expect(messageOrderApi.update).toHaveBeenCalledWith(
      8,
      expect.objectContaining({
        recipientName: 'Mai',
        deliveryAddress: '12 Lê Lợi',
        requestedDeliveryAt: readyDraft.requestedDeliveryAt,
        requestedDeliveryUntil: readyDraft.requestedDeliveryUntil,
      }),
    ),
  )
})

test('sửa số tầng rồi đặt hàng bằng tổng tiền backend vừa tính lại', async () => {
  vi.mocked(messageOrderApi.drafts).mockResolvedValue([readyDraft])
  vi.mocked(messageOrderApi.update).mockResolvedValue({ ...readyDraft, stairFloor: 3, deliveryFee: 27000, total: 47000 })
  vi.mocked(messageOrderApi.confirm).mockResolvedValue({
    draft: { ...readyDraft, status: 'CONFIRMED', confirmedOrderId: 23 },
    order: { orderCode: 'AF23', status: 'PENDING' },
  })
  showChat()
  expect(await screen.findByText('35.000 ₫')).toBeTruthy()
  fireEvent.click(screen.getByRole('button', { name: /Giao đến/ }))
  fireEvent.change(await screen.findByLabelText(/Số tầng đi thang bộ/), { target: { value: '3' } })
  fireEvent.click(screen.getByRole('button', { name: 'Xong' }))
  await waitFor(() => expect(messageOrderApi.update).toHaveBeenCalledWith(8, expect.objectContaining({ stairFloor: 3 })))
  expect(await screen.findByText('47.000 ₫')).toBeTruthy()
  fireEvent.click(orderButton())
  await waitFor(() =>
    expect(messageOrderApi.confirm).toHaveBeenCalledWith(8, { updatedAt: readyDraft.updatedAt, subtotal: 20000, total: 47000 }),
  )
  expect(await screen.findByText('Đã tạo đơn AF23. Cửa hàng sẽ kiểm tra hàng và xác nhận lại với bạn.')).toBeTruthy()
})

test('bấm + nhiều lần chỉ lưu một lần với số cuối', async () => {
  vi.mocked(messageOrderApi.drafts).mockResolvedValue([readyDraft])
  echoUpdates()
  showChat()
  const more = await screen.findByRole('button', { name: 'Thêm Aquafina' })
  fireEvent.click(more)
  fireEvent.click(more)
  fireEvent.click(more)
  expect(screen.getByText('Đang tính…')).toBeTruthy()
  expect(orderButton().disabled).toBe(true)
  await waitFor(() => expect(messageOrderApi.update).toHaveBeenCalled(), { timeout: 2000 })
  expect(messageOrderApi.update).toHaveBeenCalledTimes(1)
  expect(messageOrderApi.update).toHaveBeenCalledWith(8, expect.objectContaining({ items: [{ productId: 1, quantity: 5 }] }))
})

test('thêm và bỏ sản phẩm thì lưu ngay', async () => {
  catalog.items = [
    { id: '1', name: 'Aquafina', price: 10000, unit: 'Thùng' },
    { id: '2', name: 'Lavie', price: 15000, unit: 'Bình' },
  ]
  vi.mocked(messageOrderApi.drafts).mockResolvedValue([readyDraft])
  echoUpdates()
  showChat()
  fireEvent.mouseDown(await screen.findByLabelText('Thêm sản phẩm'))
  fireEvent.click(await screen.findByText(/^Lavie · /))
  await waitFor(() =>
    expect(messageOrderApi.update).toHaveBeenLastCalledWith(
      8,
      expect.objectContaining({
        items: [
          { productId: 1, quantity: 2 },
          { productId: 2, quantity: 1 },
        ],
      }),
    ),
  )
  fireEvent.click(await screen.findByRole('button', { name: 'Bỏ SP 1 khỏi đơn' }))
  await waitFor(() =>
    expect(messageOrderApi.update).toHaveBeenLastCalledWith(8, expect.objectContaining({ items: [{ productId: 2, quantity: 1 }] })),
  )
})

test('nhắn tin khi vừa sửa đơn: lưu phần sửa trước rồi mới gửi', async () => {
  const calls: string[] = []
  vi.mocked(messageOrderApi.drafts).mockResolvedValue([readyDraft])
  vi.mocked(messageOrderApi.update).mockImplementation(async () => {
    calls.push('update')
    return readyDraft
  })
  vi.mocked(messageOrderApi.send).mockImplementation(async () => {
    calls.push('send')
    return []
  })
  showChat()
  fireEvent.click(await screen.findByRole('button', { name: 'Thêm Aquafina' }))
  fireEvent.change(message(), { target: { value: 'Giao buổi sáng nhé' } })
  fireEvent.click(screen.getByRole('button', { name: 'Gửi' }))
  await waitFor(() => expect(calls).toEqual(['update', 'send']))
})

test('lưu hỏng thì trở về bản đã lưu và báo lý do của backend', async () => {
  vi.mocked(messageOrderApi.drafts).mockResolvedValue([readyDraft])
  vi.mocked(messageOrderApi.update).mockRejectedValue(new ApiError(409, 'Đơn nháp đã hết hạn hoặc đã đóng'))
  showChat()
  fireEvent.click(await screen.findByRole('button', { name: 'Thêm Aquafina' }))
  expect(screen.getByLabelText<HTMLInputElement>('Số lượng Aquafina').value).toBe('3')
  expect(await screen.findByText('Đơn nháp đã hết hạn hoặc đã đóng', undefined, { timeout: 2000 })).toBeTruthy()
  expect(screen.getByLabelText<HTMLInputElement>('Số lượng Aquafina').value).toBe('2')
})

test('sửa đơn không làm mất câu hỏi về sản phẩm chưa rõ', async () => {
  vi.mocked(messageOrderApi.drafts).mockResolvedValue([
    { ...readyDraft, status: 'NEEDS_INFO', productQuestions: ['Bạn muốn Lavie loại nào?'] },
  ])
  vi.mocked(messageOrderApi.update).mockResolvedValue(readyDraft)
  showChat()
  expect(await screen.findByText('Bạn muốn Lavie loại nào?')).toBeTruthy()
  expect(orderButton().disabled).toBe(true)
  fireEvent.click(screen.getByRole('button', { name: 'Thêm Aquafina' }))
  await waitFor(() => expect(orderButton().disabled).toBe(false), { timeout: 2000 })
  expect(screen.getByText('Bạn muốn Lavie loại nào?')).toBeTruthy()
})

test('hủy nháp phải xác nhận, hủy xong không còn sửa được', async () => {
  vi.mocked(messageOrderApi.drafts).mockResolvedValue([readyDraft])
  vi.mocked(messageOrderApi.cancel).mockResolvedValue({ ...readyDraft, status: 'CANCELLED' })
  showChat()
  fireEvent.click(await screen.findByRole('button', { name: 'Hủy' }))
  expect(await screen.findByText('Hủy đơn nháp này?')).toBeTruthy()
  expect(messageOrderApi.cancel).not.toHaveBeenCalled()
  fireEvent.click(screen.getByRole('button', { name: 'Hủy nháp' }))
  expect(await screen.findByText('Đã hủy đơn nháp.')).toBeTruthy()
  expect(messageOrderApi.cancel).toHaveBeenCalledWith(8)
  expect(screen.getByText('Đã hủy')).toBeTruthy()
  expect(screen.queryByRole('button', { name: 'Đặt hàng' })).toBeNull()
  expect(screen.queryByLabelText('Thêm sản phẩm')).toBeNull()
})

test('giá đổi lúc đặt: báo lỗi, đặt lại được, tạo đơn xong thì không đặt lần hai', async () => {
  vi.mocked(messageOrderApi.drafts).mockResolvedValue([readyDraft])
  vi.mocked(messageOrderApi.confirm)
    .mockRejectedValueOnce(new ApiError(409, 'Bản nháp hoặc giá đã thay đổi. Vui lòng tải lại và kiểm tra trước khi xác nhận.'))
    .mockResolvedValueOnce({
      draft: { ...readyDraft, status: 'CONFIRMED', confirmedOrderId: 22 },
      order: { orderCode: 'AF22', status: 'CONFIRMED' },
    })
  showChat()
  fireEvent.click(await screen.findByRole('button', { name: 'Đặt hàng' }))
  expect(await screen.findByText(/Bản nháp hoặc giá đã thay đổi/)).toBeTruthy()
  expect(messageOrderApi.confirm).toHaveBeenCalledWith(8, { updatedAt: readyDraft.updatedAt, subtotal: 20000, total: 35000 })
  const confirm = screen.getByRole<HTMLButtonElement>('button', { name: /Đặt hàng/ })
  await waitFor(() => expect(confirm.disabled || confirm.classList.contains('ant-btn-loading')).toBe(false))
  fireEvent.click(confirm)
  expect(await screen.findByText('Đã tạo đơn AF22.')).toBeTruthy()
  expect(screen.queryByRole('button', { name: 'Đặt hàng' })).toBeNull()
  expect(messageOrderApi.confirm).toHaveBeenCalledTimes(2)
  fireEvent.click(screen.getByRole('button', { name: 'Xem đơn hàng' }))
  expect(await screen.findByText('Trang đơn hàng')).toBeTruthy()
})

test('đơn còn thiếu thông tin thì tô đúng dòng và khóa nút đặt hàng', async () => {
  vi.mocked(messageOrderApi.drafts).mockResolvedValue([
    { ...readyDraft, status: 'NEEDS_INFO', deliveryAddress: null, deliveryArea: null, missingInformation: ['địa chỉ giao hàng'] },
  ])
  showChat()
  expect((await screen.findByRole('button', { name: /Chọn địa chỉ/ })).classList.contains('is-missing')).toBe(true)
  expect(screen.getByRole('button', { name: /Người nhận/ }).classList.contains('is-missing')).toBe(false)
  expect(orderButton().disabled).toBe(true)
})

test('gửi được nhưng không tải lại được nháp thì bỏ nháp cũ và mời tải lại', async () => {
  vi.mocked(messageOrderApi.drafts).mockResolvedValueOnce([readyDraft]).mockRejectedValueOnce(new Error('network'))
  showChat()
  await screen.findByRole('button', { name: 'Đặt hàng' })
  fireEvent.change(message(), { target: { value: 'Thêm 2 Aquafina' } })
  fireEvent.click(screen.getByRole('button', { name: 'Gửi' }))
  expect(await screen.findByText('Tin nhắn đã gửi. Tải lại để xem đơn nháp mới nhất.')).toBeTruthy()
  expect(screen.queryByRole('button', { name: 'Đặt hàng' })).toBeNull()
  expect(message().value).toBe('')
  expect(messageOrderApi.send).toHaveBeenCalledTimes(1)
})

test('không rõ đã gửi hay chưa thì giữ lại câu nhắn và bắt tải lại trước khi gửi tiếp', async () => {
  vi.mocked(messageOrderApi.send).mockRejectedValueOnce(new Error('timeout'))
  showChat()
  await screen.findByText('Bạn cần đặt nước gì?')
  fireEvent.change(message(), { target: { value: 'Thêm 2 Aquafina' } })
  fireEvent.click(screen.getByRole('button', { name: 'Gửi' }))
  expect(await screen.findByText(/Chưa xác định được tin nhắn đã gửi hay chưa/)).toBeTruthy()
  await waitFor(() => expect(message().value).toBe('Thêm 2 Aquafina'))
  expect(screen.getByRole<HTMLButtonElement>('button', { name: 'Gửi' }).disabled).toBe(true)
  fireEvent.click(screen.getByRole('button', { name: 'Tải lại' }))
  await waitFor(() => expect(screen.getByRole<HTMLButtonElement>('button', { name: 'Gửi' }).disabled).toBe(false))
  expect(messageOrderApi.send).toHaveBeenCalledTimes(1)
})

test('điện thoại: đơn nháp thu thành thanh ở đáy, bấm mới mở', async () => {
  showOnPhone(true)
  vi.mocked(messageOrderApi.drafts).mockResolvedValue([readyDraft])
  showChat()
  const bar = await screen.findByRole('button', { name: /Đơn nháp · 2 sản phẩm/ })
  expect(screen.queryByRole('button', { name: 'Đặt hàng' })).toBeNull()
  fireEvent.click(bar)
  expect(await screen.findByRole('button', { name: 'Đặt hàng' })).toBeTruthy()
})

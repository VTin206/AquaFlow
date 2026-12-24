// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { MemoryRouter, Route, Routes } from 'react-router'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { MessageOrderChatPage } from './MessageOrderChatPage'
import { messageOrderApi, type OrderDraft } from './messageOrderApi'
import { ApiError } from '@/shared/api/client'

vi.mock('./messageOrderApi', () => ({
  messageOrderApi: { history: vi.fn(), send: vi.fn(), drafts: vi.fn(), draft: vi.fn(), update: vi.fn(), confirm: vi.fn(), cancel: vi.fn() },
}))
const catalog = vi.hoisted(() => ({ items: [] as { id: string; name: string; price: number }[] }))
vi.mock('./shopService', () => ({ useShopProducts: () => ({ data: catalog.items }) }))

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

beforeEach(() => {
  vi.clearAllMocks()
  catalog.items = []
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

test('loads website chat, sends a message and displays the system reply', async () => {
  showChat()
  expect(await screen.findByText('Trợ lý đặt nước AquaFlow')).toBeTruthy()
  fireEvent.change(screen.getByLabelText('Nội dung tin nhắn'), { target: { value: '2 thùng Aquafina' } })
  fireEvent.click(screen.getByRole('button', { name: 'Gửi' }))
  await waitFor(() => expect(messageOrderApi.send).toHaveBeenCalledWith('2 thùng Aquafina'))
  expect(await screen.findByText('Bạn bổ sung địa chỉ giao giúp mình nhé.')).toBeTruthy()
})

test('saves an edited delivery time in Vietnam time before confirming', async () => {
  const draft: OrderDraft = {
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
    subtotal: 10000,
    stairFloor: 0,
    deliveryFee: 15000,
    total: 25000,
    missingInformation: [],
    productQuestions: [],
    items: [{ productId: 1, productName: 'Aquafina', quantity: 1, unitPrice: 10000, lineTotal: 10000 }],
  }
  vi.mocked(messageOrderApi.drafts).mockResolvedValue([draft])
  vi.mocked(messageOrderApi.update).mockResolvedValue({ ...draft, requestedDeliveryAt: '2026-12-17T03:00:00Z' })
  vi.mocked(messageOrderApi.confirm).mockResolvedValue({
    draft: { ...draft, status: 'CONFIRMED', confirmedOrderId: 22 },
    order: { orderCode: 'AF123', status: 'CONFIRMED' },
  })
  showChat()
  const from = await screen.findByLabelText<HTMLInputElement>('Giao từ')
  expect(from.value).toBe('2026-12-17T09:00')
  fireEvent.change(from, { target: { value: '2026-12-17T10:00' } })
  const confirm = screen.getByRole<HTMLButtonElement>('button', { name: 'Xác nhận đặt hàng' })
  expect(confirm.disabled).toBe(true)
  fireEvent.click(screen.getByRole('button', { name: 'Lưu chỉnh sửa' }))
  await waitFor(() =>
    expect(messageOrderApi.update).toHaveBeenCalledWith(
      8,
      expect.objectContaining({
        requestedDeliveryAt: '2026-12-17T10:00:00+07:00',
      }),
    ),
  )
  fireEvent.click(await screen.findByRole('button', { name: 'Xác nhận đặt hàng' }))
  expect(await screen.findByText('Đã tạo đơn AF123.')).toBeTruthy()
})

test('swaps, adds and removes draft products and saves the edited lines', async () => {
  catalog.items = [
    { id: '1', name: 'Aquafina', price: 10000 },
    { id: '2', name: 'Lavie', price: 15000 },
    { id: '3', name: 'Dasani', price: 12000 },
  ]
  vi.mocked(messageOrderApi.drafts).mockResolvedValue([readyDraft])
  vi.mocked(messageOrderApi.update).mockResolvedValue({ ...readyDraft, updatedAt: '2026-12-16T01:00:00Z' })
  showChat()
  fireEvent.change(await screen.findByLabelText('Chọn sản phẩm thay cho Aquafina'), { target: { value: '2' } })
  fireEvent.change(screen.getByLabelText('Thêm sản phẩm'), { target: { value: '3' } })
  fireEvent.click(screen.getByRole('button', { name: 'Thêm' }))
  // Đổi Aquafina (2) sang Lavie giữ số lượng, thêm 1 Dasani: tạm tính 2 × 15.000 + 12.000.
  expect(screen.getByText(`${(42000).toLocaleString('vi-VN')} ₫`)).toBeTruthy()
  expect(screen.getByText('Lưu thay đổi trước khi gửi tin nhắn hoặc xác nhận.')).toBeTruthy()
  expect(screen.getByRole<HTMLButtonElement>('button', { name: 'Xác nhận đặt hàng' }).disabled).toBe(true)
  expect(screen.getByRole<HTMLButtonElement>('button', { name: 'Gửi' }).disabled).toBe(true)
  fireEvent.click(screen.getByRole('button', { name: 'Lưu chỉnh sửa' }))
  await waitFor(() =>
    expect(messageOrderApi.update).toHaveBeenCalledWith(
      8,
      expect.objectContaining({
        items: [
          { productId: 2, quantity: 2 },
          { productId: 3, quantity: 1 },
        ],
      }),
    ),
  )
})

test('cancels a draft and closes the edit form', async () => {
  vi.mocked(messageOrderApi.drafts).mockResolvedValue([readyDraft])
  vi.mocked(messageOrderApi.cancel).mockResolvedValue({ ...readyDraft, status: 'CANCELLED' })
  showChat()
  fireEvent.click(await screen.findByRole('button', { name: 'Hủy nháp' }))
  expect(await screen.findByText('Đã hủy bản nháp.')).toBeTruthy()
  expect(messageOrderApi.cancel).toHaveBeenCalledWith(8)
  expect(screen.getByText('Đã hủy')).toBeTruthy()
  expect(screen.queryByRole('button', { name: 'Xác nhận đặt hàng' })).toBeNull()
  expect(screen.queryByLabelText('Tên người nhận')).toBeNull()
})

test('shows a stale-draft conflict, keeps the draft editable, then confirms once and opens the order', async () => {
  vi.mocked(messageOrderApi.drafts).mockResolvedValue([readyDraft])
  vi.mocked(messageOrderApi.confirm)
    .mockRejectedValueOnce(new ApiError(409, 'Bản nháp hoặc giá đã thay đổi. Vui lòng tải lại và kiểm tra trước khi xác nhận.'))
    .mockResolvedValueOnce({
      draft: { ...readyDraft, status: 'CONFIRMED', confirmedOrderId: 22 },
      order: { orderCode: 'AF22', status: 'CONFIRMED' },
    })
  showChat()
  fireEvent.click(await screen.findByRole('button', { name: 'Xác nhận đặt hàng' }))
  expect(await screen.findByText(/Bản nháp hoặc giá đã thay đổi/)).toBeTruthy()
  expect(messageOrderApi.confirm).toHaveBeenCalledWith(8, { updatedAt: readyDraft.updatedAt, subtotal: 20000, total: 35000 })
  // Hết trạng thái đang gửi thì nút xác nhận dùng lại được với bản nháp đang có.
  const confirm = screen.getByRole<HTMLButtonElement>('button', { name: /Xác nhận đặt hàng/ })
  await waitFor(() => expect(confirm.disabled || confirm.classList.contains('ant-btn-loading')).toBe(false))
  fireEvent.click(confirm)
  expect(await screen.findByText('Đã tạo đơn AF22.')).toBeTruthy()
  // Nháp đã tạo đơn thì không còn nút xác nhận, tránh gửi lần hai.
  expect(screen.queryByRole('button', { name: 'Xác nhận đặt hàng' })).toBeNull()
  expect(messageOrderApi.confirm).toHaveBeenCalledTimes(2)
  fireEvent.click(screen.getByRole('button', { name: 'Xem đơn hàng' }))
  expect(await screen.findByText('Trang đơn hàng')).toBeTruthy()
})

test('keeps confirmation locked while the draft still needs information', async () => {
  vi.mocked(messageOrderApi.drafts).mockResolvedValue([
    { ...readyDraft, status: 'NEEDS_INFO', deliveryAddress: null, missingInformation: ['Địa chỉ giao hàng'] },
  ])
  showChat()
  expect(await screen.findByText('Cần bổ sung thông tin')).toBeTruthy()
  expect(screen.getByText('Địa chỉ giao hàng', { selector: '.ant-alert-description, .ant-alert-description *' })).toBeTruthy()
  expect(screen.getByRole<HTMLButtonElement>('button', { name: 'Xác nhận đặt hàng' }).disabled).toBe(true)
})

test('saves the stair floor, shows the delivery fee and tells the customer when the store must confirm', async () => {
  vi.mocked(messageOrderApi.drafts).mockResolvedValue([readyDraft])
  vi.mocked(messageOrderApi.update).mockResolvedValue({ ...readyDraft, stairFloor: 3, deliveryFee: 27000, total: 47000 })
  vi.mocked(messageOrderApi.confirm).mockResolvedValue({
    draft: { ...readyDraft, status: 'CONFIRMED', confirmedOrderId: 23 },
    order: { orderCode: 'AF23', status: 'PENDING' },
  })
  showChat()
  expect(await screen.findByText('35.000 ₫')).toBeTruthy()
  fireEvent.change(screen.getByLabelText(/Số tầng đi thang bộ/), { target: { value: '3' } })
  expect(screen.getByText('Lưu chỉnh sửa để tính lại')).toBeTruthy()
  fireEvent.click(screen.getByRole('button', { name: 'Lưu chỉnh sửa' }))
  await waitFor(() => expect(messageOrderApi.update).toHaveBeenCalledWith(8, expect.objectContaining({ stairFloor: 3 })))
  expect(await screen.findByText('47.000 ₫')).toBeTruthy()
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận đặt hàng' }))
  await waitFor(() =>
    expect(messageOrderApi.confirm).toHaveBeenCalledWith(8, { updatedAt: readyDraft.updatedAt, subtotal: 20000, total: 47000 }),
  )
  expect(await screen.findByText('Đã tạo đơn AF23. Cửa hàng sẽ kiểm tra hàng và xác nhận lại với bạn.')).toBeTruthy()
})

test('clears stale draft and reports sent message when refreshing its draft fails', async () => {
  vi.mocked(messageOrderApi.drafts).mockResolvedValueOnce([readyDraft]).mockRejectedValueOnce(new Error('network'))
  showChat()
  await screen.findByRole('button', { name: 'Xác nhận đặt hàng' })
  fireEvent.change(screen.getByLabelText('Nội dung tin nhắn'), { target: { value: 'Thêm 2 Aquafina' } })
  fireEvent.click(screen.getByRole('button', { name: 'Gửi' }))
  expect(await screen.findByText('Tin nhắn đã gửi. Tải lại để xem bản nháp mới nhất.')).toBeTruthy()
  expect(screen.queryByRole('button', { name: 'Xác nhận đặt hàng' })).toBeNull()
  expect(screen.getByLabelText<HTMLTextAreaElement>('Nội dung tin nhắn').value).toBe('')
  expect(messageOrderApi.send).toHaveBeenCalledTimes(1)
})


test('requires refreshing history before retrying an uncertain send', async () => {
  vi.mocked(messageOrderApi.send).mockRejectedValueOnce(new Error('timeout'))
  showChat()
  await screen.findByText('Trợ lý đặt nước AquaFlow')
  fireEvent.change(screen.getByLabelText('Nội dung tin nhắn'), { target: { value: 'Thêm 2 Aquafina' } })
  fireEvent.click(screen.getByRole('button', { name: 'Gửi' }))
  expect(await screen.findByText(/Chưa xác định được tin nhắn đã gửi hay chưa/)).toBeTruthy()
  await waitFor(() => expect(screen.getByRole<HTMLButtonElement>('button', { name: /Gửi/ }).disabled).toBe(true))
  fireEvent.click(screen.getByRole('button', { name: 'Tải lại' }))
  await waitFor(() => expect(screen.getByRole<HTMLButtonElement>('button', { name: 'Gửi' }).disabled).toBe(false))
  expect(messageOrderApi.send).toHaveBeenCalledTimes(1)
})

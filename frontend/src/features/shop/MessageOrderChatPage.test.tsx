// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { MessageOrderChatPage } from './MessageOrderChatPage'
import { messageOrderApi, type OrderDraft } from './messageOrderApi'

vi.mock('./messageOrderApi', () => ({
  messageOrderApi: { history: vi.fn(), send: vi.fn(), drafts: vi.fn(), draft: vi.fn(), update: vi.fn(), confirm: vi.fn(), cancel: vi.fn() },
}))
vi.mock('./shopService', () => ({ useShopProducts: () => ({ data: [] }) }))

beforeEach(() => {
  vi.clearAllMocks()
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
      <MemoryRouter>
        <MessageOrderChatPage />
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
    missingInformation: [],
    productQuestions: [],
    items: [{ productId: 1, productName: 'Aquafina', quantity: 1, unitPrice: 10000, lineTotal: 10000 }],
  }
  vi.mocked(messageOrderApi.drafts).mockResolvedValue([draft])
  vi.mocked(messageOrderApi.update).mockResolvedValue({ ...draft, requestedDeliveryAt: '2026-12-17T03:00:00Z' })
  vi.mocked(messageOrderApi.confirm).mockResolvedValue({
    draft: { ...draft, status: 'CONFIRMED', confirmedOrderId: 22 },
    order: { orderCode: 'AF123' },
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

// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { App } from 'antd'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { MemoryRouter, Route, Routes, useParams } from 'react-router'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import type { PublicOrder } from '@/features/orders/types'
import { TrackPage } from './TrackPage'
import { useTrackedOrder } from './shopService'

vi.mock('@/features/settings/settingsService', () => ({
  useSettings: () => ({ data: undefined }),
}))

const auth = vi.hoisted(() => ({
  user: null as { name: string; role: string } | null,
}))

vi.mock('@/features/auth/useAuth', () => ({
  useAuth: () => auth,
}))

const lookup = vi.hoisted(() => ({ byPhone: vi.fn(), byCode: vi.fn() }))

vi.mock('./shopService', () => ({
  useLookupOrdersByPhone: () => lookup.byPhone,
  useLookupOrderByCode: () => lookup.byCode,
  useTrackedOrder: vi.fn(),
  useShopProducts: () => ({ data: [{ id: '1', bottleTypeId: 7 }] }),
  useTrackedPaymentRequest: () => ({ data: undefined }),
  useShopContact: () => ({ phone: '0283 456 7890' }),
  useTransferAccount: () => undefined,
}))

vi.mock('@/features/live/bottleTypeApi', () => ({
  bottleTypeApi: { list: () => Promise.resolve([{ id: 7, name: 'Vỏ 19L', depositUnitAmount: 50000, active: true }]) },
}))

const renderPage = () =>
  render(
    <App>
      <MemoryRouter>
        <TrackPage />
      </MemoryRouter>
    </App>,
  )

const renderPlacedOrder = (status: PublicOrder['status'], paymentMethod?: PublicOrder['paymentMethod'], extra?: Partial<PublicOrder>) => {
  const order: PublicOrder = {
    id: 'AF-TEST01',
    customer: 'Khách Test',
    address: 'TP. Hồ Chí Minh',
    status,
    method: 'Giao tận nơi',
    lines: [],
    total: 100000,
    paid: 0,
    due: 100000,
    deliveryFee: 0,
    trackingToken: 'test-token',
    createdAt: '2026-11-20T10:00:00Z',
    paymentMethod,
    ...extra,
  }

  vi.mocked(useTrackedOrder).mockReturnValue({
    data: order,
    isPending: false,
    isError: false,
    isFetching: false,
    refetch: vi.fn(),
  } as unknown as ReturnType<typeof useTrackedOrder>)

  return render(
    <QueryClientProvider client={new QueryClient()}>
      <App>
        <MemoryRouter
          initialEntries={[
            {
              pathname: '/track/test-token',
              state: { placed: true },
            },
          ]}
        >
          <Routes>
            <Route path="/track/:token" element={<TrackPage />} />
          </Routes>
        </MemoryRouter>
      </App>
    </QueryClientProvider>,
  )
}

beforeEach(() => {
  Object.defineProperty(window, 'matchMedia', {
    writable: true,
    value: vi.fn().mockImplementation(() => ({
      matches: false,
      addListener: vi.fn(),
      removeListener: vi.fn(),
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
    })),
  })

  vi.stubGlobal(
    'ResizeObserver',
    class {
      observe() {}
      unobserve() {}
      disconnect() {}
    },
  )
})

afterEach(() => {
  cleanup()
  auth.user = null
  vi.mocked(useTrackedOrder).mockReset()
  lookup.byPhone.mockReset()
  lookup.byCode.mockReset()
})

test('hiện form tra cứu dùng được và lối đăng nhập', () => {
  renderPage()

  expect((screen.getByLabelText('Số điện thoại đặt hàng') as HTMLInputElement).disabled).toBe(false)

  expect(screen.queryByLabelText('Mã đơn')).toBeNull()

  expect(screen.getByRole('button', { name: /Tra cứu/ })).toBeTruthy()

  expect(screen.getByRole('button', { name: /Đăng nhập/ })).toBeTruthy()

  expect(document.body.textContent).not.toMatch(/chưa hỗ trợ|backend|API/i)
})

test('đã đăng nhập thì dẫn tới đơn của tôi thay vì nút đăng nhập', () => {
  auth.user = { name: 'Khách Test', role: 'CUSTOMER' }

  renderPage()

  expect(screen.getByRole('link', { name: /Đơn hàng của tôi/ }).getAttribute('href')).toBe('/shop/orders')

  expect(screen.queryByRole('button', { name: /Đăng nhập/ })).toBeNull()
})

test('đơn chờ xác nhận vẫn thông báo chờ cửa hàng xác nhận', () => {
  renderPlacedOrder('Chờ xác nhận')

  expect(screen.getByText(/Cửa hàng sẽ gọi xác nhận trong giờ làm việc/)).toBeTruthy()
})

test('đơn tự động xác nhận hiển thị thông báo đã xác nhận', () => {
  renderPlacedOrder('Đã xác nhận')

  expect(screen.getByText(/Đơn hàng đã được xác nhận/)).toBeTruthy()

  expect(screen.queryByText(/Cửa hàng sẽ gọi xác nhận trong giờ làm việc/)).toBeNull()
})

test('đơn đang chuẩn bị không yêu cầu khách chờ xác nhận', () => {
  renderPlacedOrder('Đang chuẩn bị')

  expect(screen.getByText('Lưu lại trang này hoặc mã đơn để theo dõi trạng thái đơn hàng.')).toBeTruthy()

  expect(screen.queryByText(/Cửa hàng sẽ gọi xác nhận trong giờ làm việc/)).toBeNull()
})

test('khách chọn trả tiền mặt thì không hiện khung chuyển khoản', () => {
  renderPlacedOrder('Đã xác nhận', 'COD')

  expect(screen.queryByText('Chuyển khoản')).toBeNull()
})

test('khách chọn chuyển khoản hoặc đơn chưa có trường này thì vẫn hiện khung chuyển khoản', () => {
  renderPlacedOrder('Đã xác nhận', 'TRANSFER')
  expect(screen.getByText('Chuyển khoản')).toBeTruthy()
  cleanup()

  renderPlacedOrder('Đã xác nhận')
  expect(screen.getByText('Chuyển khoản')).toBeTruthy()
})

const summary = (maskedId: string, status: PublicOrder['status'] = 'Đang giao', createdAt = '2026-11-20T10:00:00Z') => ({
  maskedId,
  status,
  method: 'Giao tận nơi' as const,
  total: 70000,
  paid: 0,
  due: 70000,
  createdAt,
})

function OpenedOrder() {
  return <p>Đã mở đơn {useParams().token}</p>
}

const renderLookup = () =>
  render(
    <App>
      <MemoryRouter initialEntries={['/track']}>
        <Routes>
          <Route path="/track" element={<TrackPage />} />
          <Route path="/track/:token" element={<OpenedOrder />} />
        </Routes>
      </MemoryRouter>
    </App>,
  )

const searchPhone = (phone: string) => {
  fireEvent.change(screen.getByLabelText('Số điện thoại đặt hàng'), { target: { value: phone } })
  fireEvent.click(screen.getByRole('button', { name: /Tra cứu/ }))
}

const openWithCode = (code: string) => {
  fireEvent.change(screen.getByLabelText('Xem chi tiết đơn'), { target: { value: code } })
  fireEvent.click(screen.getByRole('button', { name: /Xem đơn/ }))
}

test('tra bằng số điện thoại chỉ hiện trạng thái với mã đã che, không mở được chi tiết', async () => {
  lookup.byPhone.mockResolvedValueOnce([summary('AF-••••02'), summary('AF-••••01', 'Đã giao', '2026-11-19T10:00:00Z')])
  renderLookup()

  searchPhone('0901234567')

  expect(await screen.findByText('2 đơn gần nhất')).toBeTruthy()
  expect(lookup.byPhone).toHaveBeenCalledWith('0901234567')
  expect(screen.getByText('AF-••••02')).toBeTruthy()
  expect(screen.getByText('AF-••••01')).toBeTruthy()
  expect(screen.queryByRole('link', { name: /AF-/ })).toBeNull()
  expect(lookup.byCode).not.toHaveBeenCalled()
})

test('chỉ một đơn cũng không tự mở chi tiết; nhập đúng mã đơn mới mở', async () => {
  lookup.byPhone.mockResolvedValueOnce([summary('AF-••••QX')])
  lookup.byCode.mockResolvedValueOnce({ id: 'AF-7K2MQX', trackingToken: 'token-one' })
  renderLookup()

  searchPhone('0901 234 567')
  expect(await screen.findByText('1 đơn gần nhất')).toBeTruthy()
  expect(screen.queryByText(/Đã mở đơn/)).toBeNull()

  openWithCode('af-7k2mqx')

  expect(await screen.findByText('Đã mở đơn token-one')).toBeTruthy()
  expect(lookup.byCode).toHaveBeenCalledWith('af-7k2mqx', '0901 234 567')
})

test('nhập sai mã đơn thì báo lỗi và ở lại danh sách', async () => {
  lookup.byPhone.mockResolvedValueOnce([summary('AF-••••QX')])
  lookup.byCode.mockRejectedValueOnce(new Error('Không tìm thấy đơn. Kiểm tra lại mã đơn và số điện thoại.'))
  renderLookup()

  searchPhone('0901234567')
  await screen.findByText('1 đơn gần nhất')
  openWithCode('AF-AAAAAA')

  expect(await screen.findByText('Không tìm thấy đơn. Kiểm tra lại mã đơn và số điện thoại.')).toBeTruthy()
  expect(screen.getByText('AF-••••QX')).toBeTruthy()
})

test('báo lỗi khi số điện thoại chưa có đơn hoặc nhập sai', async () => {
  lookup.byPhone.mockRejectedValueOnce(new Error('Không tìm thấy đơn nào đặt bằng số điện thoại này.'))
  renderLookup()

  searchPhone('12')
  expect(await screen.findByText('Số điện thoại chưa đúng, ví dụ 0901 234 567.')).toBeTruthy()
  expect(lookup.byPhone).not.toHaveBeenCalled()

  searchPhone('0909 999 999')
  expect(await screen.findByText('Không tìm thấy đơn nào đặt bằng số điện thoại này.')).toBeTruthy()
  expect(screen.queryByRole('heading', { name: /đơn gần nhất/ })).toBeNull()
})

test('khách chưa có vỏ thấy tiền cọc trả riêng cho tới khi nhận hàng', async () => {
  const extra = {
    depositRequested: true,
    lines: [{ productId: '1', name: 'Bình 19L', unit: 'Bình', quantity: 2, unitPrice: 50000 }],
  }
  renderPlacedOrder('Đã xác nhận', 'COD', extra)
  expect(screen.getByText(/Cọc 2 vỏ · trả khi nhận hàng/)).toBeTruthy()
  await waitFor(() => expect(screen.getByText(/Cọc 2 vỏ/).nextElementSibling?.textContent).toMatch(/100\.000/))
  cleanup()

  renderPlacedOrder('Đã giao', 'COD', extra)
  expect(screen.queryByText(/Cọc 2 vỏ/)).toBeNull()
  cleanup()

  renderPlacedOrder('Đã xác nhận', 'COD', { ...extra, depositRequested: false })
  expect(screen.queryByText(/Cọc 2 vỏ/)).toBeNull()
})

// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { App as AntApp } from 'antd'
import { createMemoryRouter, Link, Outlet } from 'react-router'
import { RouterProvider } from 'react-router/dom'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { SettingsPage } from './SettingsPage'

const saved = {
  storeName: 'AquaFlow',
  address: '11 Tân Kỳ Tân Quý',
  phone: '0901234567',
  email: '',
  openingHours: '',
  taxCode: '',
  bankName: 'MB Bank',
  bankAccount: '0123456789',
  bankHolder: 'NGUYEN VAN A',
  invoiceNote: '',
  expiryWarningDays: 30,
  defaultLowStock: 10,
  deliveryFees: { freeFromUnits: 3, smallOrderFee: 15000, stairsPerJug: [5000, 10000, 15000, 20000] },
  version: 4,
}
const mutate = vi.fn()

vi.mock('./settingsService', () => ({
  useSettings: () => ({ data: saved, isError: false, refetch: vi.fn() }),
  useUpdateSettings: () => ({ mutate, isPending: false }),
}))
vi.mock('@/features/live/bottleDeposits', () => ({
  useBottleDepositRates: () => ({ data: [], isPending: false, isError: false }),
  depositRatesLabel: () => '',
}))
vi.mock('@/features/live/LiveBottleTypes', () => ({ LiveBottleTypes: () => <p>Cửa sổ loại vỏ</p> }))

beforeEach(() => {
  mutate.mockReset()
  vi.stubGlobal(
    'ResizeObserver',
    class {
      observe() {}
      unobserve() {}
      disconnect() {}
    },
  )
  // jsdom không có hàm cuộn; form cuộn tới ô lỗi khi lưu.
  Element.prototype.scroll = vi.fn()
  Element.prototype.scrollIntoView = vi.fn()
  window.matchMedia ??= vi.fn().mockReturnValue({
    matches: false,
    addListener: vi.fn(),
    removeListener: vi.fn(),
    addEventListener: vi.fn(),
    removeEventListener: vi.fn(),
  })
  const Shell = () => (
    <>
      <Link to="/orders">Sang đơn hàng</Link>
      <Outlet />
    </>
  )
  const router = createMemoryRouter(
    [
      {
        element: <Shell />,
        children: [
          { path: '/settings', element: <SettingsPage /> },
          { path: '/orders', element: <p>Trang đơn hàng</p> },
        ],
      },
    ],
    { initialEntries: ['/settings'] },
  )
  render(
    <AntApp>
      <RouterProvider router={router} />
    </AntApp>,
  )
})
afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

const field = (label: string | RegExp) => screen.getByLabelText(label) as HTMLInputElement
const saveButton = () => screen.getByRole('button', { name: /Lưu cài đặt/ }) as HTMLButtonElement
const saveEnabled = (enabled: boolean) => waitFor(() => expect(saveButton().disabled).toBe(!enabled))

it('enables saving only while something differs from the saved settings', async () => {
  expect(saveButton().disabled).toBe(true)
  fireEvent.change(field(/Tên cửa hàng/), { target: { value: 'AquaFlow 2' } })
  await saveEnabled(true)
  fireEvent.change(field(/Tên cửa hàng/), { target: { value: 'AquaFlow' } })
  await saveEnabled(false)
})

it('reports a missing bank account on that field and does not save', async () => {
  fireEvent.change(field('Số tài khoản'), { target: { value: '' } })
  await saveEnabled(true)
  fireEvent.click(saveButton())
  const error = await screen.findByText('Nhập số tài khoản.')
  expect(error.closest('.ant-form-item')?.contains(field('Số tài khoản'))).toBe(true)
  expect(screen.queryByText('Chọn ngân hàng.')).toBeNull()
  expect(mutate).not.toHaveBeenCalled()
})

it('shows money with thousand separators and still saves numbers', async () => {
  const fee = field(/Phí đơn ít hơn/)
  expect(fee.value).toBe('15.000')
  fireEvent.change(fee, { target: { value: '20.000' } })
  await saveEnabled(true)
  fireEvent.click(saveButton())
  const dialog = await screen.findByRole('dialog')
  expect(dialog.textContent).toContain('Thay đổi: phí giao hàng.')
  fireEvent.click([...dialog.querySelectorAll('button')].find((button) => button.textContent === 'Lưu cài đặt')!)
  await waitFor(() => expect(mutate).toHaveBeenCalled())
  expect(mutate.mock.calls[0][0]).toMatchObject({ version: 4, deliveryFees: { smallOrderFee: 20000 } })
})

it('asks for a cleared fee instead of saving zero', async () => {
  fireEvent.change(field(/Phí đơn ít hơn/), { target: { value: '' } })
  await saveEnabled(true)
  fireEvent.click(saveButton())
  expect(await screen.findByText('Nhập phí giao.')).toBeTruthy()
  expect(mutate).not.toHaveBeenCalled()
})

it('asks before leaving with unsaved changes', async () => {
  fireEvent.change(field(/Tên cửa hàng/), { target: { value: 'AquaFlow 2' } })
  await saveEnabled(true)
  fireEvent.click(screen.getByText('Sang đơn hàng'))
  fireEvent.click(await screen.findByRole('button', { name: 'Ở lại trang' }))
  expect(field(/Tên cửa hàng/).value).toBe('AquaFlow 2')
  fireEvent.click(screen.getByText('Sang đơn hàng'))
  fireEvent.click(await screen.findByRole('button', { name: 'Bỏ thay đổi' }))
  expect(await screen.findByText('Trang đơn hàng')).toBeTruthy()
})

it('leaves without asking when nothing changed, and opens the bottle types for deposits', async () => {
  fireEvent.click(screen.getByRole('button', { name: 'Sửa tiền cọc' }))
  expect(screen.getByText('Cửa sổ loại vỏ')).toBeTruthy()
  fireEvent.click(screen.getByText('Sang đơn hàng'))
  expect(await screen.findByText('Trang đơn hàng')).toBeTruthy()
})

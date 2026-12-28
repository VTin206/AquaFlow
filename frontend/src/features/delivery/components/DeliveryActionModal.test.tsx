// @vitest-environment jsdom
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { DeliveryActionModal } from './DeliveryActionModal'
import type { ExpectedHandover } from './TripSettleFields'

beforeEach(() => {
  vi.stubGlobal(
    'ResizeObserver',
    class {
      observe() {}
      unobserve() {}
      disconnect() {}
    },
  )
  Object.defineProperty(window, 'matchMedia', {
    writable: true,
    value: vi.fn(() => ({ matches: false, addListener() {}, removeListener() {}, addEventListener() {}, removeEventListener() {} })),
  })
})
afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

function show(expected?: ExpectedHandover) {
  const onSubmit = vi.fn(async () => {})
  render(
    <DeliveryActionModal
      action={{ kind: 'settle', tripId: 7 }}
      expected={expected}
      drivers={[]}
      available={[]}
      optionError={null}
      onRetry={vi.fn()}
      loading={false}
      onClose={vi.fn()}
      onSubmit={onSubmit}
    />,
  )
  return onSubmit
}
const type = (label: string, value: string) => fireEvent.change(screen.getByLabelText(label), { target: { value } })
const save = () => fireEvent.click(screen.getByRole('button', { name: 'Xác nhận đối soát' }))

test('đủ tiền và vỏ thì xác nhận được ngay, không cần gõ gì', async () => {
  const onSubmit = show({ cash: 345000, bottles: 3, deposit: 120000 })
  save()
  await waitFor(() => expect(onSubmit).toHaveBeenCalledTimes(1))
  expect(onSubmit).toHaveBeenCalledWith(
    expect.objectContaining({
      cashReported: 345000,
      cashConfirmed: 345000,
      bottlesExpected: 3,
      bottlesConfirmed: 3,
      depositReported: 120000,
      depositConfirmed: 120000,
    }),
  )
})

test('thiếu tiền thì hiện số thiếu và bắt ghi lý do', async () => {
  const onSubmit = show({ cash: 345000, bottles: 0, deposit: 0 })
  type('Tiền mặt thực nhận', '300000')
  expect((await screen.findByRole('status')).textContent).toMatch(/Thiếu 45\.000/)
  save()
  expect(await screen.findByText('Ghi lý do thiếu hoặc thừa.')).toBeTruthy()
  expect(onSubmit).not.toHaveBeenCalled()
  fireEvent.change(screen.getByLabelText('Lý do chênh lệch'), { target: { value: 'Khách nợ lại' } })
  save()
  await waitFor(() => expect(onSubmit).toHaveBeenCalledWith(expect.objectContaining({ cashConfirmed: 300000, note: 'Khách nợ lại' })))
})

test('chưa có khoản thu nào: gõ số phải nộp thì số thực nhận tự theo, tới khi sửa riêng', async () => {
  const onSubmit = show()
  type('Tiền mặt phải nộp', '200000')
  type('Vỏ bình phải nộp', '2')
  await waitFor(() => expect((screen.getByLabelText('Tiền mặt thực nhận') as HTMLInputElement).value).toBe('200.000'))
  type('Vỏ bình thực nhận', '1')
  type('Vỏ bình phải nộp', '4')
  expect((await screen.findByRole('status')).textContent).toBe('Thiếu 3 vỏ')
  expect(screen.queryByText('Cọc vỏ')).toBeNull()
  fireEvent.change(screen.getByLabelText('Lý do chênh lệch'), { target: { value: 'Khách giữ vỏ' } })
  save()
  await waitFor(() =>
    expect(onSubmit).toHaveBeenCalledWith(
      expect.objectContaining({ cashReported: 200000, cashConfirmed: 200000, bottlesExpected: 4, bottlesConfirmed: 1 }),
    ),
  )
})

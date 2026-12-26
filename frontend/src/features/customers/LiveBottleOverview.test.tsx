// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, render, screen, within } from '@testing-library/react'
import { App as AntApp } from 'antd'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { bottleLedgerApi } from '@/features/live/bottleLedgerApi'
import { LiveBottleOverview } from './LiveBottleOverview'

vi.mock('@/features/auth/useStaff', () => ({ useStaff: () => ({ name: 'Admin', role: 'ADMIN' }) }))
vi.mock('@/features/live/bottleLedgerApi', () => ({ bottleLedgerApi: { balances: vi.fn() } }))

const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
const balance = { active: true, bottlesHeld: 3, depositHeld: 50000, requiredDeposit: 150000, refundable: 0 }

beforeEach(() => {
  window.matchMedia = vi.fn().mockReturnValue({
    matches: true,
    addListener: vi.fn(),
    removeListener: vi.fn(),
    addEventListener: vi.fn(),
    removeEventListener: vi.fn(),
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
  client.clear()
  vi.unstubAllGlobals()
})

test('shows how much deposit is still missing for the bottles a customer holds', async () => {
  vi.mocked(bottleLedgerApi.balances).mockResolvedValue({
    items: [
      { ...balance, customerId: 1, name: 'Khách thiếu cọc' },
      { ...balance, customerId: 2, name: 'Khách đủ cọc', bottlesHeld: 1, requiredDeposit: 50000 },
    ],
    page: 0,
    size: 10,
    total: 2,
    totalPages: 1,
  } as Awaited<ReturnType<typeof bottleLedgerApi.balances>>)
  render(
    <QueryClientProvider client={client}>
      <AntApp>
        <LiveBottleOverview />
      </AntApp>
    </QueryClientProvider>,
  )
  const short = (await screen.findByText('Khách thiếu cọc')).closest('tr')!
  const enough = screen.getByText('Khách đủ cọc').closest('tr')!
  expect(within(short).getByText(/^100\.000/)).toBeTruthy()
  expect(within(enough).queryByText(/^100\.000/)).toBeNull()
})

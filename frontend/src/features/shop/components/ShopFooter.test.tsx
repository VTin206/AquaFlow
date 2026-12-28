// @vitest-environment jsdom
import { cleanup, render, screen, within } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { MemoryRouter } from 'react-router'
import { afterEach, expect, test, vi } from 'vitest'
import { articleApi } from '@/features/articles/articleApi'
import { ShopFooter } from './ShopFooter'

vi.mock('@/features/articles/articleApi', async (original) => ({
  ...(await original<typeof import('@/features/articles/articleApi')>()),
  articleApi: { published: vi.fn(), bySlug: vi.fn() },
}))

afterEach(cleanup)

test('lists every published policy, including the privacy policy, for guests', async () => {
  const policy = (slug: string, title: string) =>
    ({ kind: 'POLICY', slug, title, summary: title, icon: 'wallet', publishedOn: null, body: null }) as const
  vi.mocked(articleApi.published).mockImplementation(async (kind) =>
    kind === 'POLICY' ? [policy('thanh-toan', 'Hình thức thanh toán'), policy('bao-mat', 'Chính sách bảo mật')] : [],
  )
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <MemoryRouter>
        <ShopFooter />
      </MemoryRouter>
    </QueryClientProvider>,
  )

  const policies = within(await screen.findByRole('navigation', { name: 'Chính sách' }))
  expect(policies.getByRole('link', { name: 'Chính sách bảo mật' }).getAttribute('href')).toBe('/shop/policy/bao-mat')
  expect(policies.getAllByRole('link')).toHaveLength(2)
})

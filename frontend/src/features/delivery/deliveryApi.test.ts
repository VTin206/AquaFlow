import { beforeEach, describe, expect, it, vi } from 'vitest'
import { api } from '@/shared/api/client'
import { collectionApi } from './deliveryApi'

vi.mock('@/shared/api/client', () => ({ api: { get: vi.fn(), post: vi.fn(), put: vi.fn() } }))
describe('delivery collections REST resource', () => {
  beforeEach(() => vi.clearAllMocks())
  it('uses the assigned trip and a stable request id for collections', async () => {
    const input = { requestId: 'stable-id', amount: 10000, method: 'CASH' as const, bottlesReturned: 1 }
    await collectionApi.collect(2, 3, input)
    await collectionApi.collect(2, 3, input)
    expect(api.post).toHaveBeenNthCalledWith(1, '/delivery/trips/2/orders/3/collections', input)
    expect(api.post).toHaveBeenNthCalledWith(2, '/delivery/trips/2/orders/3/collections', input)
  })
})

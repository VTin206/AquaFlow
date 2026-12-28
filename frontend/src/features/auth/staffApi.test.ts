import { expect, test, vi } from 'vitest'
import { api } from '@/shared/api/client'
import { staffApi } from './staffApi'

vi.mock('@/shared/api/client', () => ({ api: { get: vi.fn(), post: vi.fn(), put: vi.fn() } }))

test('gửi đúng dữ liệu theo từng API quản lý nhân viên', async () => {
  const account = { fullName: 'An', email: 'an@example.test', password: 'test-only-password' }
  await staffApi.list()
  expect(api.get).toHaveBeenCalledWith('/admin/staff')
  await staffApi.create(account)
  expect(api.post).toHaveBeenCalledWith('/admin/staff', { ...account, role: 'SALES_STAFF', phone: undefined })
  const update = { fullName: 'An', status: 'INACTIVE' as const }
  await staffApi.update(1, update)
  expect(api.put).toHaveBeenCalledWith('/admin/staff/1', update)
  await staffApi.password(1, account.password)
  expect(api.put).toHaveBeenCalledWith('/admin/staff/1/password', { password: account.password })
})

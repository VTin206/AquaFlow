import { api } from '@/shared/api/client'
export type StaffAccount = {
  id: number
  fullName: string
  email: string | null
  phone: string | null
  role: 'SALES_STAFF' | 'DELIVERY_STAFF'
  status: 'ACTIVE' | 'INACTIVE'
}
export type StaffCreate = { fullName: string; email: string; phone?: string; password: string }
export type StaffUpdate = Pick<StaffAccount, 'fullName' | 'status'> & { phone?: string }
const base = '/admin/staff'
export const staffApi = {
  list: () => api.get<StaffAccount[]>(base),
  create: ({ fullName, email, phone, password }: StaffCreate) =>
    api.post<StaffAccount>(base, { fullName, email, phone, password, role: 'SALES_STAFF' }),
  update: (id: number, body: StaffUpdate) => api.put<StaffAccount>(`${base}/${id}`, body),
  password: (id: number, password: string) => api.put<void>(`${base}/${id}/password`, { password }),
}

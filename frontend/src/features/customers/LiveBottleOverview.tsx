import { useState } from 'react'
import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { Button, Grid, Input, Modal, Table, Tag } from 'antd'
import { Search } from 'lucide-react'
import { ViewButton } from '@/shared/components/ViewButton'
import { modalScrollBody, modalWidth } from '@/shared/utils/modal'
import { useStaff } from '@/features/auth/useStaff'
import { bottleLedgerApi, type BottleBalance } from '@/features/live/bottleLedgerApi'
import { LiveBottleTypes } from '@/features/live/LiveBottleTypes'
import { QueryError } from '@/shared/components/QueryError'
import { Money } from '@/shared/components/Money'
import { useDebouncedValue } from '@/shared/hooks/useDebouncedValue'
import { serverTablePagination, tablePagination } from '@/shared/utils/table'
import { LiveBottleLedger } from './LiveBottleLedger'

const deposit = (value: number) => (value > 0 ? <Money value={value} tone="deposit" /> : <span className="af-text-muted">0 ₫</span>)

/** Số vỏ và tiền cọc từng khách đang giữ, gồm cả khách đã lưu trữ. */
export function LiveBottleOverview() {
  const staff = useStaff()
  const narrow = Grid.useBreakpoint().md === false
  const [search, setSearch] = useState('')
  const [customer, setCustomer] = useState<BottleBalance>()
  const [types, setTypes] = useState(false)
  // Tìm ở BE: chờ ngừng gõ rồi mới gửi; đổi từ khóa thì về trang đầu.
  const q = useDebouncedValue(search)
  const [paging, setPaging] = useState({ q, page: 0, size: tablePagination.defaultPageSize ?? 10 })
  const page = paging.q === q ? paging.page : 0
  const filters = { page, size: paging.size, q }
  const query = useQuery({
    queryKey: ['live', 'bottle-balances', staff?.name, staff?.role, filters],
    queryFn: () => bottleLedgerApi.balances(filters),
    placeholderData: keepPreviousData,
  })
  return (
    <>
      <div className="af-toolbar">
        <Button onClick={() => setTypes(true)}>Danh mục loại vỏ</Button>
        <Input
          allowClear
          prefix={<Search size={16} className="af-input-icon" />}
          placeholder="Tìm tên, số điện thoại..."
          aria-label="Tìm khách trong sổ vỏ"
          value={search}
          onChange={(e) => setSearch(e.target.value)}
          className="af-search"
        />
      </div>
      {query.isError ? (
        <QueryError error={query.error} onRetry={query.refetch} />
      ) : (
        <Table
          className="af-data-table af-table-flush af-table-dense"
          size="middle"
          rowKey="customerId"
          loading={query.isPending || (query.isFetching && query.isPlaceholderData)}
          dataSource={query.data?.items}
          pagination={serverTablePagination({
            page,
            size: paging.size,
            total: query.data?.total ?? 0,
            onChange: (next, size) => setPaging({ q, page: next, size }),
          })}
          scroll={narrow ? undefined : { x: 820 }}
          locale={{ emptyText: q.trim() ? 'Không tìm thấy khách phù hợp.' : 'Chưa có khách hàng nào.' }}
          columns={[
            {
              title: 'Khách hàng',
              render: (_, c) => (
                <span className="af-name-with-tag">
                  <button type="button" className="af-link-button" onClick={() => setCustomer(c)}>
                    {c.name}
                  </button>
                  {!c.active && <Tag className="af-inactive-tag">Đã lưu trữ</Tag>}
                </span>
              ),
            },
            {
              title: 'Vỏ đang giữ',
              dataIndex: 'bottlesHeld',
              width: narrow ? undefined : 150,
              align: narrow ? 'right' : undefined,
              render: (count: number, c) => (
                <>
                  <Tag color={count > 0 ? 'orange' : undefined} style={narrow ? { marginInlineEnd: 0 } : undefined}>
                    {count} vỏ
                  </Tag>
                  {/* Điện thoại gộp tiền cọc vào cùng ô để tên khách đủ chỗ và bảng khỏi kéo ngang. */}
                  {narrow && c.depositHeld > 0 && <div>{deposit(c.depositHeld)}</div>}
                </>
              ),
            },
            { title: 'Cọc đang giữ', dataIndex: 'depositHeld', align: 'right', width: 160, responsive: ['md'], render: deposit },
            {
              title: 'Còn thiếu cọc',
              key: 'missing',
              align: 'right',
              width: 160,
              responsive: ['md'],
              render: (_, c) => {
                const missing = c.requiredDeposit - c.depositHeld
                return missing > 0 ? <Money value={missing} tone="due" /> : <span className="af-text-muted">0 ₫</span>
              },
            },
            { title: 'Có thể hoàn', dataIndex: 'refundable', align: 'right', width: 160, responsive: ['md'], render: deposit },
            {
              title: 'Thao tác',
              key: 'actions',
              width: 112,
              align: 'center',
              responsive: ['md'],
              render: (_, c) => <ViewButton title="Xem sổ vỏ" subject={c.name} onClick={() => setCustomer(c)} />,
            },
          ]}
        />
      )}
      {customer && (
        <Modal
          open
          centered
          title={`Vỏ & cọc · ${customer.name}`}
          width={modalWidth.large}
          footer={null}
          styles={modalScrollBody}
          onCancel={() => setCustomer(undefined)}
        >
          <LiveBottleLedger customerId={customer.customerId} />
        </Modal>
      )}
      {types && <LiveBottleTypes onClose={() => setTypes(false)} />}
    </>
  )
}

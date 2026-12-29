import { useState } from 'react'
import { App, Avatar, Button, Descriptions, Dropdown, Empty, Modal, Table, Tabs, Tag } from 'antd'
import dayjs from 'dayjs'
import { can } from '@/features/auth/permissions'
import { useStaff } from '@/features/auth/useStaff'
import { useConfirm } from '@/shared/components/confirm'
import { modalTabBody, modalWidth } from '@/shared/utils/modal'
import { Ellipsis, Pencil, Phone, ShoppingBag } from 'lucide-react'
import { MapLink } from '@/shared/address/MapLink'
import { Money } from '@/shared/components/Money'
import { currency, formatPhone } from '@/shared/utils/format'
import { OrderDetails } from '@/features/orders/components/OrderDetails'
import { OrderStatusTag } from '@/features/orders/components/OrderStatusTag'
import { useCustomerOrders } from '@/features/orders/orderData'
import { amountDue, paymentLabel, type Order } from '@/features/orders/types'
import { useIntakeAddresses } from '@/features/orders/useOrderIntake'
import { LiveCustomerAddresses } from '@/features/live/LiveCustomerAddresses'
import { customerCode, type Customer } from '../types'
import { useCustomer, useDeactivateCustomer, useDeleteCustomerAccount, useLockCustomerAccount } from '../useCustomers'
import { LiveBottleLedger } from '../LiveBottleLedger'

type CustomerDrawerProps = {
  customerId: string
  onClose: () => void
  onEdit: (customer: Customer) => void
  onCreateOrder: (customer: Customer) => void
}

/** Hồ sơ khách: liên hệ, đơn hàng, công nợ và sổ vỏ/cọc trong một ngăn kéo. */
export function CustomerDrawer({ customerId, onClose, onEdit, onCreateOrder }: CustomerDrawerProps) {
  const { message, modal } = App.useApp()
  const { data: customer } = useCustomer(customerId)
  const { data: customerOrders = [], isSuccess: ordersLoaded, isPending: loadingOrders } = useCustomerOrders(customerId)
  const deactivate = useDeactivateCustomer()
  const lockAccount = useLockCustomerAccount()
  const deleteAccount = useDeleteCustomerAccount()
  const confirm = useConfirm()
  const staff = useStaff()
  const [managingAddresses, setManagingAddresses] = useState(false)
  const [orderId, setOrderId] = useState<string | null>(null)
  const { addresses, isError: addressesFailed } = useIntakeAddresses(customer)
  if (!customer) return null

  const summary = [
    { label: 'Đơn đã mua', value: String(customer.orders) },
    { label: 'Còn phải thu', value: currency(customer.debt), tone: customer.debt > 0 ? 'due' : 'paid' },
    {
      label: 'Vỏ đang giữ',
      value: `${customer.bottlesHeld} vỏ`,
      tone: customer.bottlesHeld > 0 ? 'warning' : undefined,
    },
    { label: 'Cọc đang giữ', value: currency(customer.depositHeld), tone: 'deposit' },
  ]

  const archive = () =>
    modal.confirm({
      title: 'Lưu trữ hồ sơ?',
      content: (
        <div className="af-confirm-body">
          <p>
            <strong>{customer.name}</strong> sẽ không còn trong danh sách và ô chọn khách khi tạo đơn.
          </p>
          <p>Đơn, công nợ và sổ vỏ cũ vẫn giữ nguyên.</p>
          {customer.account && !customer.account.locked && (
            <p>Khách vẫn đăng nhập được trên web. Muốn chặn đăng nhập thì khóa tài khoản trước khi lưu trữ.</p>
          )}
        </div>
      ),
      centered: true,
      okText: 'Lưu trữ',
      okButtonProps: { danger: true },
      cancelText: 'Không',
      onOk: () =>
        deactivate.mutateAsync(customer.id).then(
          () => {
            message.success(`Đã lưu trữ hồ sơ ${customer.name}.`)
            onClose()
          },
          (error: Error) => {
            message.error(error.message)
          },
        ),
    })

  const { account } = customer
  const toggleLock = async () => {
    if (!account) return
    const locked = !account.locked
    const ok = await confirm({
      title: `${locked ? 'Khóa' : 'Mở khóa'} tài khoản web của ${customer.name}?`,
      content: locked ? (
        <>
          <p>Khách bị đăng xuất ngay trên mọi thiết bị và không đăng nhập được cho tới khi mở khóa.</p>
          <p>Hồ sơ, đơn hàng, công nợ và sổ vỏ vẫn giữ nguyên.</p>
        </>
      ) : (
        <p>Khách đăng nhập lại được bằng mật khẩu hoặc tài khoản Google đang dùng.</p>
      ),
      okText: locked ? 'Khóa tài khoản' : 'Mở khóa',
      danger: locked,
    })
    if (!ok) return
    try {
      await lockAccount.mutateAsync({ id: customer.id, locked })
      message.success(`Đã ${locked ? 'khóa' : 'mở khóa'} tài khoản của ${customer.name}.`)
    } catch (error) {
      message.error(error instanceof Error ? error.message : 'Không đổi được trạng thái tài khoản.')
    }
  }

  // Danh sách đơn gồm cả đơn đã hủy (số đơn thì không); BE vẫn kiểm tra lại toàn bộ trước khi xóa.
  const unused = ordersLoaded && !customerOrders.length && !customer.orders && !customer.bottlesHeld && !customer.depositHeld
  const removeAccount = async () => {
    const ok = await confirm({
      title: `Xóa vĩnh viễn tài khoản của ${customer.name}?`,
      content: (
        <>
          <p>
            Tài khoản <strong>{account?.email}</strong>, hồ sơ và địa chỉ của khách bị xóa hẳn, <strong>không khôi phục được</strong>.
          </p>
          <p>Khách đăng ký lại được bằng email này. Chỉ muốn chặn đăng nhập thì khóa tài khoản.</p>
        </>
      ),
      okText: 'Xóa vĩnh viễn',
      danger: true,
    })
    if (!ok) return
    try {
      await deleteAccount.mutateAsync(customer.id)
      message.success(`Đã xóa vĩnh viễn tài khoản của ${customer.name}.`)
      onClose()
    } catch (error) {
      message.error(error instanceof Error ? error.message : 'Không xóa được tài khoản.')
    }
  }

  // Chữ và nút "Quản lý địa chỉ" cùng một dòng, thẳng hàng với nhãn bên trái; có danh sách thì nút xuống dòng dưới.
  const addressView = (
    <div className="af-address-cell">
      {addressesFailed ? (
        'Không tải được địa chỉ.'
      ) : !addresses ? (
        'Đang tải địa chỉ...'
      ) : addresses.length ? (
        <ol className="af-address-view">
          {addresses.map((address) => (
            <li key={address.line}>
              {address.line}
              {address.area && ` · ${address.area}`}
              <MapLink address={[address.line, address.area].filter(Boolean).join(', ')} />{' '}
              {address.recipientName && (
                <small>
                  ({address.recipientName} · <span className="af-nowrap">{formatPhone(address.recipientPhone)})</span>
                </small>
              )}{' '}
              {address.isDefault && <Tag color="blue">Mặc định</Tag>}
            </li>
          ))}
        </ol>
      ) : (
        <span className="af-text-muted">Chưa có địa chỉ giao</span>
      )}
      <Button type="link" size="small" className="af-inline-link" onClick={() => setManagingAddresses(true)}>
        Quản lý địa chỉ
      </Button>
    </div>
  )

  return (
    <>
      <Modal
        open
        centered
        onCancel={onClose}
        width={modalWidth.medium}
        styles={modalTabBody}
        title={
          <div className="af-profile-head">
            <Avatar className="af-avatar" size={44}>
              {customer.initials}
            </Avatar>
            <div className="af-cell-stack">
              <span className="af-profile-name">{customer.name}</span>
              <small>
                {customerCode(customer)}
                {' · '}
                <Tag className="af-inline-tag">{customer.type}</Tag>
              </small>
            </div>
          </div>
        }
        footer={
          <div className="af-order-footer">
            <div>
              {/* Lưu trữ ít khi dùng nên nằm trong menu Thao tác khác, không tô đỏ vì lịch sử vẫn giữ. */}
              <Dropdown
                trigger={['click']}
                menu={{
                  items: [
                    ...(account && staff && can(staff.role, 'lockCustomerAccount')
                      ? [
                          {
                            key: 'lock',
                            label: account.locked ? 'Mở khóa tài khoản web' : 'Khóa tài khoản web',
                            danger: !account.locked,
                            disabled: lockAccount.isPending,
                            onClick: () => void toggleLock(),
                          },
                        ]
                      : []),
                    { key: 'archive', label: 'Lưu trữ hồ sơ', danger: true, disabled: deactivate.isPending, onClick: archive },
                    ...(account && unused && staff && can(staff.role, 'deleteCustomerAccount')
                      ? [
                          {
                            key: 'delete',
                            label: 'Xóa vĩnh viễn tài khoản',
                            danger: true,
                            disabled: deleteAccount.isPending,
                            onClick: () => void removeAccount(),
                          },
                        ]
                      : []),
                  ],
                }}
              >
                <Button icon={<Ellipsis size={16} />}>Thao tác khác</Button>
              </Dropdown>
            </div>
            <div>
              <Button icon={<Pencil size={15} />} onClick={() => onEdit(customer)}>
                Sửa hồ sơ
              </Button>
              <Button type="primary" icon={<ShoppingBag size={15} />} onClick={() => onCreateOrder(customer)}>
                Tạo đơn
              </Button>
            </div>
          </div>
        }
      >
        <div className="af-profile-summary">
          {summary.map((item) => (
            <div key={item.label} className={item.tone ? `is-${item.tone}` : undefined}>
              <small>{item.label}</small>
              <strong>{item.value}</strong>
            </div>
          ))}
        </div>
        <Tabs
          defaultActiveKey="info"
          items={[
            {
              key: 'info',
              label: 'Thông tin',
              children: (
                <Descriptions
                  size="small"
                  column={1}
                  items={[
                    {
                      key: 'phone',
                      label: 'Điện thoại',
                      children: customer.phone ? (
                        <a href={`tel:${customer.phone.replace(/\s/g, '')}`} className="af-text-link">
                          <Phone size={14} /> {formatPhone(customer.phone)}
                        </a>
                      ) : (
                        '—'
                      ),
                    },
                    { key: 'area', label: 'Khu vực', children: customer.area || '—' },
                    { key: 'addresses', label: 'Địa chỉ giao', children: addressView },
                    {
                      key: 'account',
                      label: 'Tài khoản web',
                      children: account ? (
                        <span className="af-name-with-tag">
                          {account.email}
                          <Tag color={account.locked ? 'default' : 'green'}>{account.locked ? 'Đã khóa' : 'Đang hoạt động'}</Tag>
                        </span>
                      ) : (
                        'Chưa có'
                      ),
                    },
                    {
                      key: 'createdAt',
                      label: 'Ngày tạo',
                      children: customer.createdAt ? dayjs(customer.createdAt).format('HH:mm DD/MM/YYYY') : '—',
                    },
                    { key: 'note', label: 'Ghi chú', children: customer.note || '—' },
                  ]}
                />
              ),
            },
            {
              key: 'orders',
              label: `Đơn hàng (${customerOrders.length})`,
              children: (
                <Table<Order>
                  rowKey="id"
                  size="small"
                  loading={loadingOrders}
                  dataSource={customerOrders}
                  pagination={{ pageSize: 8, hideOnSinglePage: true }}
                  scroll={{ x: 560 }}
                  locale={{ emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="Chưa có đơn trong hệ thống" /> }}
                  columns={[
                    {
                      title: 'Mã đơn',
                      dataIndex: 'id',
                      width: 130,
                      render: (id: string, order) => (
                        <Button type="link" size="small" onClick={() => setOrderId(id)}>
                          {order.code ?? id}
                        </Button>
                      ),
                    },
                    { title: 'Sản phẩm', dataIndex: 'items', ellipsis: true },
                    {
                      title: 'Tổng',
                      dataIndex: 'total',
                      align: 'right',
                      width: 110,
                      render: (total: number) => <span className="af-money">{currency(total)}</span>,
                    },
                    {
                      title: 'Trạng thái',
                      key: 'status',
                      width: 150,
                      render: (_, order) => (
                        <div className="af-cell-stack">
                          <span>
                            <OrderStatusTag status={order.status} method={order.method} />
                          </span>
                          <small>
                            {order.status === 'Đã hủy' ? (
                              ''
                            ) : amountDue(order) > 0 ? (
                              <Money value={amountDue(order)} tone="due" prefix="Còn " />
                            ) : (
                              <span className="af-money is-paid">{paymentLabel(order)}</span>
                            )}
                          </small>
                        </div>
                      ),
                    },
                  ]}
                />
              ),
            },
            {
              key: 'bottles',
              label: 'Vỏ & cọc',
              children: <LiveBottleLedger customerId={customerId} />,
            },
          ]}
        />
      </Modal>
      {managingAddresses && (
        <LiveCustomerAddresses customerId={customer.id} customerName={customer.name} onClose={() => setManagingAddresses(false)} />
      )}
      {orderId && <OrderDetails id={orderId} onClose={() => setOrderId(null)} />}
    </>
  )
}

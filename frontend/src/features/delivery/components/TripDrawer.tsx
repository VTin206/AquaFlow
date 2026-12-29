import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { App, Button, Collapse, Descriptions, Dropdown, Modal, Popconfirm, Skeleton, Tag, type MenuProps } from 'antd'
import { Clock, Ellipsis, MapPin, Phone, StickyNote, Truck } from 'lucide-react'
import { Money } from '@/shared/components/Money'
import { QueryError } from '@/shared/components/QueryError'
import { usePrinter } from '@/shared/print/usePrinter'
import { modalScrollBody, modalWidth } from '@/shared/utils/modal'
import { currency, formatPhone } from '@/shared/utils/format'
import { formatDeliveryWindow } from '@/shared/utils/deliveryWindow'
import { dueTone } from '@/shared/utils/money'
import { useStaff } from '@/features/auth/useStaff'
import { LateTag } from '@/features/orders/components/LateTag'
import { OrderDetails } from '@/features/orders/components/OrderDetails'
import { OrderFocusBanner } from '@/features/orders/components/OrderSheet'
import { useOrderList } from '@/features/orders/orderData'
import { awaitingReturnInspection } from '@/features/orders/types'
import { useSettings } from '@/features/settings/settingsService'
import type { DeliveryStop, SettlementInput } from '../deliveryApi'
import { stopOrderId, useTripBackend } from '../tripBackend'
import { stopNote, stopPlace } from '../stopDetails'
import { liveTripFocus, liveTripStatus } from '../tripFocus'
import { AttemptsTimeline } from './AttemptsTimeline'
import { DeliveryActionModal, type DeliveryAction } from './DeliveryActionModal'
import { DeliveryBottlesButton } from './DeliveryBottlesButton'
import { FinishStopModal } from './FinishStopModal'
import { TripManifest } from './TripManifest'
import { TripReturnModal } from './TripReturnModal'
import { TripStatusTag } from './TripStatusTag'
import { TripRouteButton } from './TripRouteButton'
import { MapLink } from '@/shared/address/MapLink'

const dateTime = (value: string) => new Date(value).toLocaleString('vi-VN')

function StopTag({ stop }: { stop: DeliveryStop }) {
  if (stop.latestAttempt?.outcome === 'SUCCESS') return <Tag color="green">Đã giao</Tag>
  if (stop.latestAttempt?.outcome === 'FAILED') return <Tag color="red">Giao thất bại</Tag>
  if (stop.orderStatus === 'PREPARING') return <Tag>Chờ xuất kho</Tag>
  return <Tag color="cyan">Đang giao</Tag>
}

/** Chi tiết chuyến: nói rõ đang cần gì, một nút chính ở chân ngăn kéo, các thao tác ít dùng gom vào menu. */
export function TripDrawer({ tripId, onClose }: { tripId: number; onClose: () => void }) {
  const staff = useStaff()
  const canManage = staff?.role === 'ADMIN' || staff?.role === 'SALES_STAFF'
  const { message } = App.useApp()
  const client = useQueryClient()
  const backend = useTripBackend()
  const { ops } = backend
  const detail = backend.useDetail(tripId)
  const collections = backend.useCollections(tripId)
  const available = backend.useAvailable()
  const ordersQuery = useOrderList()
  const { data: settings } = useSettings()
  const printer = usePrinter()
  const [action, setAction] = useState<DeliveryAction | null>(null)
  const [orderId, setOrderId] = useState<string | null>(null)
  const drivers = backend.useDrivers(canManage && action?.kind === 'driver')
  const [finishing, setFinishing] = useState<number | null>(null)
  const [returning, setReturning] = useState(false)
  const [history, setHistory] = useState<DeliveryStop | null>(null)
  const attempts = useQuery({
    queryKey: ['live', 'delivery-attempts', tripId, history?.id],
    queryFn: () => ops.attempts(history!),
    enabled: history !== null,
  })
  const change = useMutation({
    mutationFn: (operation: () => Promise<unknown>) => operation(),
    onSuccess: async () => {
      await ops.refresh(client)
      message.success('Đã cập nhật chuyến giao.')
    },
    onError: async (error: Error) => {
      await ops.refresh(client)
      message.error(error.message)
    },
  })
  const execute = (operation: () => Promise<unknown>) => change.mutate(operation)
  const trip = detail.data

  if (!trip) {
    return (
      <Modal open centered onCancel={onClose} width={modalWidth.medium} footer={null} title={`Chuyến #${tripId}`}>
        {detail.isError && detail.error ? <QueryError error={detail.error} onRetry={detail.refetch} /> : <Skeleton active />}
      </Modal>
    )
  }

  const { focus, next } = liveTripFocus(trip)
  const editable = canManage && trip.status === 'CREATED'
  const preparing = trip.orders.filter((stop) => stop.orderStatus === 'PREPARING').length
  const orderOf = (stop: DeliveryStop) => ordersQuery.data?.find((order) => order.id === stopOrderId(stop))
  const finishingStop = trip.orders.find((stop) => stop.id === finishing)
  const stopOrders = trip.orders.map(orderOf).filter((order) => order !== undefined)

  const menuItems: MenuProps['items'] = [
    {
      key: 'print',
      label: 'In phiếu chuyến',
      disabled: !settings || stopOrders.length < trip.orders.length,
      onClick: () =>
        printer.print(
          <TripManifest
            trip={{
              id: `#${trip.id}`,
              driver: trip.driverName ?? 'Nhân viên phụ trách',
              vehicle: trip.vehicle ?? undefined,
              orderIds: stopOrders.map((order) => order.id),
              createdAt: trip.createdAt,
              status: 'Đang giao',
            }}
            stops={stopOrders}
            settings={settings}
          />,
        ),
    },
    ...(editable && next === 'dispatch'
      ? [{ key: 'dispatch', label: 'Chỉ xuất kho', disabled: change.isPending, onClick: () => execute(() => ops.dispatchAll(trip)) }]
      : []),
    ...(editable && next !== 'addOrders'
      ? [{ key: 'add', label: 'Thêm đơn', onClick: () => setAction({ kind: 'add', tripId: trip.id }) }]
      : []),
    ...(editable ? [{ key: 'driver', label: 'Đổi người phụ trách', onClick: () => setAction({ kind: 'driver', tripId: trip.id }) }] : []),
  ]

  const primary =
    !canManage && next !== 'depart' ? null : next === 'addOrders' ? (
      <Button type="primary" disabled={change.isPending} onClick={() => setAction({ kind: 'add', tripId: trip.id })}>
        Thêm đơn
      </Button>
    ) : next === 'dispatch' ? (
      <Popconfirm
        title={`Xuất kho ${preparing} đơn và khởi hành?`}
        description="Có đơn không xuất được thì chuyến dừng lại, chưa khởi hành."
        okText="Khởi hành"
        cancelText="Chưa"
        onConfirm={() => execute(() => ops.dispatchAndDepart(trip))}
      >
        <Button type="primary" loading={change.isPending}>
          Khởi hành
        </Button>
      </Popconfirm>
    ) : next === 'depart' ? (
      <Popconfirm
        title="Tài xế đã nhận đủ hàng và khởi hành?"
        okText="Khởi hành"
        cancelText="Chưa"
        onConfirm={() => execute(() => ops.depart(trip))}
      >
        <Button type="primary" loading={change.isPending}>
          Khởi hành
        </Button>
      </Popconfirm>
    ) : next === 'return' ? (
      <Button type="primary" disabled={change.isPending || !collections.data} onClick={() => setReturning(true)}>
        Chuyến về
      </Button>
    ) : next === 'settle' ? (
      <Button
        type="primary"
        disabled={change.isPending || collections.isPending || collections.isError}
        onClick={() => setAction({ kind: 'settle', tripId: trip.id })}
      >
        Đối soát chuyến
      </Button>
    ) : null

  return (
    <>
      <Modal
        open
        centered
        onCancel={onClose}
        width={modalWidth.medium}
        styles={modalScrollBody}
        title={
          <div className="af-profile-head">
            <span className="af-trip-icon">
              <Truck size={20} />
            </span>
            <div className="af-cell-stack">
              <span className="af-profile-name">
                Chuyến #{trip.id} <TripStatusTag status={liveTripStatus(trip)} />
              </span>
              <small>
                {trip.driverName ?? 'Nhân viên phụ trách'}
                {trip.vehicle ? ` · ${trip.vehicle}` : ''}
              </small>
            </div>
          </div>
        }
        footer={
          <div className="af-order-footer">
            <div>
              {editable && (
                <Popconfirm
                  title="Hủy chuyến này?"
                  description={
                    trip.orders.some((stop) => stop.orderStatus === 'OUT_FOR_DELIVERY')
                      ? 'Hàng đã xuất về lại kho, các đơn trở lại danh sách chờ xếp chuyến.'
                      : 'Các đơn trở lại danh sách chờ xếp chuyến.'
                  }
                  okText="Hủy chuyến"
                  okButtonProps={{ danger: true }}
                  cancelText="Giữ"
                  onConfirm={() => execute(() => ops.cancel(trip))}
                >
                  <Button type="text" danger disabled={change.isPending}>
                    Hủy chuyến
                  </Button>
                </Popconfirm>
              )}
            </div>
            <div>
              <Dropdown trigger={['click']} menu={{ items: menuItems }}>
                <Button icon={<Ellipsis size={16} />}>Thao tác khác</Button>
              </Dropdown>
              {primary}
            </div>
          </div>
        }
      >
        <OrderFocusBanner focus={focus} />
        <TripRouteButton addresses={trip.orders.map((stop) => stopPlace(stop.deliveryAddress, orderOf(stop)?.area))} />
        <ol className="af-trip-stops af-trip-stops-detail">
          {trip.orders.map((stop, index) => {
            const balance = collections.data?.balances.find((item) => item.orderId === stop.orderId)
            const order = orderOf(stop)
            const place = stopPlace(stop.deliveryAddress, order?.area)
            const note = stopNote(stop.note)
            // Mỗi phân công chỉ ghi một kết quả; giao lại phải qua kiểm hàng hoàn rồi xếp chuyến mới (BE trả 409 nếu ghi lần nữa).
            const canRecord = trip.status === 'IN_PROGRESS' && stop.orderStatus === 'OUT_FOR_DELIVERY' && !stop.latestAttempt
            return (
              <li key={stop.id}>
                <span className="af-trip-stop-index">{index + 1}</span>
                <div className="af-trip-stop-body">
                  <div className="af-trip-stop-top">
                    <Button type="link" size="small" className="af-cell-truncate" onClick={() => setOrderId(stopOrderId(stop))}>
                      {stop.orderCode}
                    </Button>
                    <StopTag stop={stop} />
                    {order && awaitingReturnInspection(order) && <Tag color="orange">Chờ kiểm hàng hoàn</Tag>}
                    {order && <LateTag order={order} />}
                  </div>
                  <strong>{stop.recipientName || 'Khách hàng'}</strong>
                  {stop.latestAttempt?.failureReason && <small className="af-text-danger">Lý do: {stop.latestAttempt.failureReason}</small>}
                  {stop.requestedDeliveryAt && (
                    <div className="af-delivery-line">
                      <Clock size={14} /> <span>{formatDeliveryWindow(stop.requestedDeliveryAt, stop.requestedDeliveryUntil)}</span>
                    </div>
                  )}
                  {place && (
                    <div className="af-delivery-line">
                      <MapPin size={14} />
                      <span>
                        {place}
                        <MapLink address={place} />
                      </span>
                    </div>
                  )}
                  {stop.recipientPhone && (
                    <div className="af-delivery-line">
                      <Phone size={14} /> <a href={`tel:${stop.recipientPhone}`}>{formatPhone(stop.recipientPhone)}</a>
                    </div>
                  )}
                  {note && (
                    <div className="af-delivery-line">
                      <StickyNote size={14} /> <span>{note}</span>
                    </div>
                  )}
                  {stop.items.length > 0 && (
                    <small className="af-text-muted">
                      {stop.items
                        .map(
                          (line) =>
                            `${line.productName} × ${line.quantity} ${line.unit.toLowerCase()}${line.lotCode ? ` (lô ${line.lotCode})` : ''}`,
                        )
                        .join(' · ')}
                    </small>
                  )}
                  <div className="af-trip-stop-foot">
                    <small>
                      {balance && balance.due > 0 ? <Money value={balance.due} tone={dueTone(balance.due)} prefix="Thu " /> : null}
                    </small>
                    <div className="af-trip-stop-actions">
                      {stop.latestAttempt && (
                        <Button size="small" type="text" onClick={() => setHistory(stop)}>
                          Lịch sử giao
                        </Button>
                      )}
                      {editable && (
                        <Popconfirm
                          title={`Bỏ ${stop.orderCode} khỏi chuyến?`}
                          description={
                            stop.orderStatus === 'OUT_FOR_DELIVERY'
                              ? 'Hàng đã xuất về lại kho, đơn quay lại danh sách chờ xếp chuyến.'
                              : 'Đơn quay lại danh sách chờ xếp chuyến.'
                          }
                          okText="Bỏ khỏi chuyến"
                          okButtonProps={{ danger: true }}
                          cancelText="Giữ"
                          onConfirm={() => execute(() => ops.removeStop(trip, stop))}
                        >
                          <Button size="small" type="text" danger disabled={change.isPending}>
                            Bỏ khỏi chuyến
                          </Button>
                        </Popconfirm>
                      )}
                      {editable && stop.orderStatus === 'PREPARING' && (
                        <Popconfirm
                          title={`Xuất kho đơn ${stop.orderCode}?`}
                          okText="Xuất kho"
                          cancelText="Chưa"
                          onConfirm={() => execute(() => ops.dispatchStop(trip, stop))}
                        >
                          <Button size="small" disabled={change.isPending}>
                            Xuất kho
                          </Button>
                        </Popconfirm>
                      )}
                      {canRecord && (
                        <Button size="small" disabled={change.isPending || !collections.data} onClick={() => setFinishing(stop.id)}>
                          Ghi kết quả
                        </Button>
                      )}
                      {trip.status === 'IN_PROGRESS' && stop.latestAttempt?.outcome === 'SUCCESS' && (
                        <Button size="small" disabled={change.isPending || !collections.data} onClick={() => setFinishing(stop.id)}>
                          Thu tiền
                        </Button>
                      )}
                      <DeliveryBottlesButton size="small" assignmentId={stop.id} orderCode={stop.orderCode} />
                    </div>
                  </div>
                </div>
              </li>
            )
          })}
        </ol>

        {trip.settlement && <SettlementResult settlement={trip.settlement} />}
        {collections.isError && collections.error && <QueryError error={collections.error} onRetry={collections.refetch} />}
        {collections.data && trip.status !== 'CREATED' && (
          <Collapse
            ghost
            className="af-order-more"
            items={[
              {
                key: 'collections',
                label: 'Tiền và vỏ đã thu',
                extra: `${currency(collections.data.cashExpected)} · ${collections.data.bottlesExpected} vỏ`,
                children: collections.data.receipts.length ? (
                  <ul className="af-return-list">
                    {collections.data.receipts.map((receipt) => (
                      <li key={receipt.id}>
                        <strong>
                          {trip.orders.find((stop) => stop.orderId === receipt.orderId)?.orderCode ?? `Đơn #${receipt.orderId}`}
                        </strong>
                        <span>
                          {currency(receipt.amount)} · {receipt.method === 'CASH' ? 'Tiền mặt' : 'Chuyển khoản'} · {receipt.bottlesReturned}{' '}
                          vỏ{receipt.depositAmount > 0 ? ` · cọc ${currency(receipt.depositAmount)}` : ''}
                        </span>
                      </li>
                    ))}
                  </ul>
                ) : (
                  <p className="af-order-more-empty">Chưa ghi khoản thu nào.</p>
                ),
              },
            ]}
          />
        )}
      </Modal>

      {action && (
        <DeliveryActionModal
          key={action.kind}
          action={action}
          expected={
            action.kind === 'settle' && collections.data && collections.data.receipts.length
              ? {
                  cash: collections.data.cashExpected,
                  bottles: collections.data.bottlesExpected,
                  deposit: collections.data.depositExpected ?? 0,
                }
              : undefined
          }
          loading={change.isPending}
          drivers={drivers.data ?? []}
          available={available.data ?? []}
          optionError={action.kind === 'driver' ? drivers.error : action.kind === 'add' ? available.error : null}
          onRetry={() => {
            void (action.kind === 'driver' ? drivers : available).refetch()
          }}
          onClose={() => setAction(null)}
          onSubmit={async (values) => {
            try {
              await change.mutateAsync(async () => {
                if (action.kind === 'driver') return ops.assignDriver(trip, values.driverId!)
                if (action.kind === 'add') {
                  const selected = available.data?.find((order) => order.id === values.orderId)
                  if (!selected) throw new Error('Đơn không còn trong danh sách chờ xếp chuyến.')
                  return ops.addOrder(trip, selected)
                }
                return ops.settle(trip, values as SettlementInput)
              })
              setAction(null)
            } catch {
              /* Thông báo lỗi đã hiện; giữ nguyên dữ liệu đã nhập để sửa và lưu lại. */
            }
          }}
        />
      )}
      {returning && collections.data && (
        <TripReturnModal
          trip={trip}
          collections={collections.data}
          loading={change.isPending}
          onClose={() => setReturning(false)}
          onSubmit={async (input) => {
            await change.mutateAsync(() => ops.finishTrip(trip, input))
            setReturning(false)
          }}
        />
      )}
      {finishingStop && collections.data && (
        <FinishStopModal
          key={finishingStop.id}
          stop={finishingStop}
          collections={collections.data}
          loading={change.isPending}
          onClose={() => setFinishing(null)}
          onSubmit={async (input) => {
            try {
              await change.mutateAsync(() => ops.finishStop(trip, finishingStop, input))
              setFinishing(null)
            } catch {
              /* Thông báo lỗi đã hiện; phần đã ghi được làm mới, cửa sổ chỉ còn phần chưa ghi. */
            }
          }}
        />
      )}
      <Modal open={history !== null} title={`Lịch sử giao ${history?.orderCode ?? ''}`} onCancel={() => setHistory(null)} footer={null}>
        {attempts.isError ? (
          <QueryError error={attempts.error} onRetry={attempts.refetch} />
        ) : attempts.isPending ? (
          <Skeleton active />
        ) : (
          <AttemptsTimeline attempts={attempts.data} />
        )}
      </Modal>
      {orderId && <OrderDetails id={orderId} onClose={() => setOrderId(null)} />}
      {printer.portal}
    </>
  )
}

function SettlementResult({ settlement }: { settlement: SettlementInput & { handedOverAt: string } }) {
  return (
    <Descriptions
      className="af-trip-settle"
      size="small"
      column={1}
      title="Kết quả đối soát"
      items={[
        {
          key: 'cash',
          label: 'Tiền mặt',
          children: (
            <>
              <Money value={settlement.cashConfirmed} tone={settlement.cashConfirmed < settlement.cashReported ? 'refund' : 'paid'} /> /
              phải nộp {currency(settlement.cashReported)}{' '}
              {settlement.cashConfirmed !== settlement.cashReported && <Tag color="red">Lệch</Tag>}
            </>
          ),
        },
        {
          key: 'bottles',
          label: 'Vỏ rỗng',
          children: (
            <>
              {settlement.bottlesConfirmed} / phải nộp {settlement.bottlesExpected}{' '}
              {settlement.bottlesConfirmed !== settlement.bottlesExpected && <Tag color="red">Lệch</Tag>}
            </>
          ),
        },
        {
          key: 'deposit',
          label: 'Cọc vỏ',
          children: (
            <>
              <Money
                value={settlement.depositConfirmed ?? 0}
                tone={(settlement.depositConfirmed ?? 0) < (settlement.depositReported ?? 0) ? 'refund' : 'paid'}
              />{' '}
              / phải nộp {currency(settlement.depositReported ?? 0)}{' '}
              {(settlement.depositConfirmed ?? 0) !== (settlement.depositReported ?? 0) && <Tag color="red">Lệch</Tag>}
            </>
          ),
        },
        ...(settlement.note ? [{ key: 'note', label: 'Ghi chú', children: settlement.note }] : []),
        { key: 'at', label: 'Thời điểm', children: dateTime(settlement.handedOverAt) },
      ]}
    />
  )
}

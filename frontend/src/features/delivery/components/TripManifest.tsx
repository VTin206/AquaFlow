import { PrintHeader } from '@/shared/print/PrintHeader'
import { currency, printDate, formatPhone } from '@/shared/utils/format'
import { jugCount, knownAmountDue, type Order } from '@/features/orders/types'
import type { StoreSettings } from '@/features/settings/types'
import { formatDeliveryWindowShort } from '@/shared/utils/deliveryWindow'
import { stopNote, stopPlace } from '../stopDetails'
import type { Trip } from '../types'

/** Phiếu chuyến cho tài xế mang theo: danh sách điểm giao, tiền và vỏ cần xử lý, cột ký nhận. */
export function TripManifest({ trip, stops, settings }: { trip: Trip; stops: Order[]; settings?: StoreSettings }) {
  // Đơn đã thu một phần chưa biết số còn lại nên để trống cho tài xế ghi tay, không cộng vào tổng.
  const totalDue = stops.reduce((sum, order) => sum + (knownAmountDue(order) ?? 0), 0)
  const hasUnknownDue = stops.some((order) => knownAmountDue(order) === null)
  const totalJugs = stops.reduce((sum, order) => sum + jugCount(order), 0)
  return (
    <article className="af-doc af-doc-landscape">
      <PrintHeader settings={settings} title="PHIẾU CHUYẾN GIAO HÀNG" code={trip.id} date={printDate()} />
      <section className="af-doc-meta af-doc-meta-grid">
        <span>
          Nhân viên phụ trách: <strong>{trip.driver || 'Chưa có nhân viên phụ trách'}</strong>
        </span>
        {trip.vehicle && <span>Xe: {trip.vehicle}</span>}
        <span>
          Số điểm giao: <strong>{stops.length}</strong>
        </span>
        <span>
          Tổng cần thu:{' '}
          <strong>
            {hasUnknownDue ? 'từ ' : ''}
            {currency(totalDue)}
          </strong>{' '}
          · Bình: <strong>{totalJugs}</strong>
        </span>
      </section>
      <table className="af-doc-table">
        <thead>
          <tr>
            <th>#</th>
            <th>Đơn / khách</th>
            <th>Hẹn giao</th>
            <th>Địa chỉ</th>
            <th>Hàng</th>
            <th className="af-doc-num">Cần thu</th>
            <th className="af-doc-num">Vỏ đổi</th>
            <th>Kết quả / ký nhận</th>
          </tr>
        </thead>
        <tbody>
          {stops.map((order, index) => (
            <tr key={order.id}>
              <td>{index + 1}</td>
              <td>
                <strong>{order.code ?? order.id}</strong>
                <br />
                {order.customer}
                <br />
                {formatPhone(order.phone)}
              </td>
              <td>{order.appointment ? formatDeliveryWindowShort(order.appointment, order.appointmentUntil) : '—'}</td>
              <td>
                {stopPlace(order.address, order.area)}
                {stopNote(order.note) && (
                  <>
                    <br />
                    <strong>{stopNote(order.note)}</strong>
                  </>
                )}
              </td>
              <td>{order.items}</td>
              <td className="af-doc-num">{knownAmountDue(order) === null ? '' : currency(knownAmountDue(order) ?? 0)}</td>
              <td className="af-doc-num">{jugCount(order) || '—'}</td>
              <td className="af-doc-sign-cell" />
            </tr>
          ))}
        </tbody>
      </table>
      <section className="af-doc-signatures">
        <div>
          <strong>Thủ kho xuất hàng</strong>
          <small>(Ký, ghi rõ họ tên)</small>
        </div>
        <div>
          <strong>Nhân viên nhận hàng</strong>
          <small>(Ký, ghi rõ họ tên)</small>
        </div>
      </section>
    </article>
  )
}

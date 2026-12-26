import { currency } from '@/shared/utils/format'
import { useShellDeposit, type DepositLine } from './CheckoutDeposit'

/** Dòng cọc vỏ trong bảng tiền của đơn đã đặt: thu riêng khi giao nên không cộng vào tổng đơn. */
export function ShellDepositRow({ label, lines }: { label: string; lines: DepositLine[] }) {
  const deposit = useShellDeposit(lines)
  if (deposit.status === 'none') return null
  return (
    <div>
      <dt>
        Cọc {deposit.count} vỏ · {label}
      </dt>
      <dd className="af-money">{deposit.status === 'ready' ? currency(deposit.amount ?? 0) : '—'}</dd>
    </div>
  )
}

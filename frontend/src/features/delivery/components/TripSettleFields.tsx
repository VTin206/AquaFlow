import { Form, InputNumber } from 'antd'
import { TextArea } from '@/shared/components/TextArea'
import { currency } from '@/shared/utils/format'
import type { SettlementInput } from '../deliveryApi'

export type ExpectedHandover = { cash: number; bottles: number; deposit: number }

type Field = keyof Pick<
  SettlementInput,
  'cashReported' | 'cashConfirmed' | 'bottlesExpected' | 'bottlesConfirmed' | 'depositReported' | 'depositConfirmed'
>
type Row = { label: string; reported: Field; confirmed: Field; money: boolean }

const ROWS: Row[] = [
  { label: 'Tiền mặt', reported: 'cashReported', confirmed: 'cashConfirmed', money: true },
  { label: 'Vỏ bình', reported: 'bottlesExpected', confirmed: 'bottlesConfirmed', money: false },
  { label: 'Cọc vỏ', reported: 'depositReported', confirmed: 'depositConfirmed', money: true },
]
const amount = (value: number, money: boolean) => (money ? currency(value) : `${value} vỏ`)

/** Bảng đối soát: mỗi dòng một khoản, số phải nộp bên trái, số thực nhận bên phải; lệch thì hiện ngay và bắt ghi lý do. */
export function TripSettleFields({ expected }: { expected?: ExpectedHandover }) {
  const form = Form.useFormInstance<SettlementInput>()
  const values = Form.useWatch([], form) as Partial<SettlementInput> | undefined
  const rows = ROWS.filter((row) => row.reported !== 'depositReported' || (expected?.deposit ?? 0) > 0)
  const difference = (row: Row) => (values?.[row.confirmed] ?? 0) - (values?.[row.reported] ?? 0)
  const mismatched = rows.some((row) => difference(row) !== 0)

  const input = (row: Row, field: Field, label: string) => (
    <Form.Item name={field} noStyle rules={[{ required: true, message: `Nhập ${label.toLowerCase()}.` }]}>
      <InputNumber<number>
        aria-label={label}
        min={0}
        max={row.money ? 999999999999 : 2147483647}
        precision={0}
        controls={false}
        inputMode="numeric"
        formatter={(value) => `${value ?? ''}`.replace(/\B(?=(\d{3})+(?!\d))/g, '.')}
        parser={(value) => Number((value ?? '').replace(/\D/g, ''))}
        suffix={row.money ? '₫' : 'vỏ'}
        onFocus={(event) => event.target.select()}
        // Số nhận thường bằng số báo: gõ một ô là đủ, chỉ sửa ô bên phải khi thiếu hoặc thừa.
        onChange={(value) => {
          if (field === row.reported && !form.isFieldTouched(row.confirmed)) form.setFieldValue(row.confirmed, value)
        }}
      />
    </Form.Item>
  )

  return (
    <>
      <div className="af-settle">
        <span />
        <span className="af-settle-head">Phải nộp</span>
        <span className="af-settle-head">Thực nhận</span>
        {rows.map((row) => {
          const gap = difference(row)
          return (
            <div key={row.label} className="af-settle-row">
              <span>{row.label}</span>
              {expected ? (
                <>
                  <strong>{amount(values?.[row.reported] ?? 0, row.money)}</strong>
                  <Form.Item name={row.reported} hidden noStyle>
                    <InputNumber />
                  </Form.Item>
                </>
              ) : (
                input(row, row.reported, `${row.label} phải nộp`)
              )}
              {input(row, row.confirmed, `${row.label} thực nhận`)}
              {gap !== 0 && (
                <small role="status" className="af-text-danger">
                  {gap < 0 ? 'Thiếu' : 'Thừa'} {amount(Math.abs(gap), row.money)}
                </small>
              )}
            </div>
          )
        })}
      </div>
      <Form.Item
        name="note"
        label={mismatched ? 'Lý do chênh lệch' : 'Ghi chú'}
        rules={[{ required: mismatched, whitespace: mismatched, message: 'Ghi lý do thiếu hoặc thừa.' }]}
      >
        <TextArea maxLength={2000} autoSize={{ minRows: 1, maxRows: 4 }} />
      </Form.Item>
    </>
  )
}

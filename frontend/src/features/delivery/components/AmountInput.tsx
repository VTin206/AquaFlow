import { InputNumber, type InputNumberProps } from 'antd'

/** Ô nhập tiền hoặc số vỏ trong các bảng thu và đối soát: số nguyên, có dấu chấm hàng nghìn, bấm vào là chọn hết. */
export function AmountInput({ money, ...props }: InputNumberProps<number> & { money: boolean }) {
  return (
    <InputNumber<number>
      min={0}
      max={money ? 999999999999 : 2147483647}
      precision={0}
      controls={false}
      inputMode="numeric"
      formatter={(value) => `${value ?? ''}`.replace(/\B(?=(\d{3})+(?!\d))/g, '.')}
      parser={(value) => Number((value ?? '').replace(/\D/g, ''))}
      suffix={money ? '₫' : 'vỏ'}
      onFocus={(event) => event.target.select()}
      {...props}
    />
  )
}

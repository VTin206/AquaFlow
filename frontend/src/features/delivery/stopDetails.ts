/** Địa chỉ kèm phường: tài xế và bản đồ cần phường để tìm đúng đường trùng tên. */
export function stopPlace(address?: string | null, area?: string | null) {
  const street = address?.trim() ?? ''
  const ward = area?.trim() ?? ''
  return ward && !street.toLowerCase().includes(ward.toLowerCase()) ? [street, ward].filter(Boolean).join(', ') : street
}

/** Ghi chú của đơn trên một dòng (BE nối số tầng đi thang bộ thành dòng riêng; tầng trệt thì không cần nhắc). */
export const stopNote = (note?: string | null) =>
  (note ?? '')
    .split('\n')
    .map((line) => line.trim())
    .filter((line) => line && line !== 'Số tầng đi thang bộ: 0')
    .join(' · ')

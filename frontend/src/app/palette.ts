/**
 * Bảng màu duy nhất của app: theme Ant Design (theme.ts) và biến CSS `--af-*` (dùng trong các file .css) đều lấy từ đây.
 * Tên khóa camelCase thành biến CSS kebab-case: `textStrong` → `--af-text-strong`.
 */
const light = {
  primary: '#087fad',
  // Nền đặc dưới chữ trắng (nút chính, ô đếm đang chọn); chế độ tối giữ xanh đậm này, `primary` sáng hơn chỉ dùng cho chữ và viền.
  primarySolid: '#087fad',
  primarySoft: '#eaf5fb',
  text: '#334155',
  textStrong: '#1e293b',
  textSecondary: '#64748b',
  textTertiary: '#94a3b8',
  border: '#e2e8f0',
  bg: '#f8fafc',
  warning: '#b45309',
  danger: '#dc2626',
  success: '#15803d',
  // Màu tiền: xem shared/components/Money.tsx.
  moneyDue: '#b45309',
  moneyPaid: '#15803d',
  moneyRefund: '#dc2626',
  moneyDeposit: '#087fad',
  // Màu nhấn cho những thứ cần chú ý: đơn mới, số đếm khẩn.
  accent: '#f97316',
  accentSoft: '#fff7ed',
  // Bề mặt: nền thẻ/ô, nền nhạt, nền chìm (ô đếm, cột bảng giao).
  surface: '#fff',
  surfaceMuted: '#f8fafc',
  surfaceHover: '#f2f4f7',
  surfaceSunken: '#f1f5f9',
  borderStrong: '#cbd5e1',
  // Thanh trên cùng và chân trang cửa hàng.
  chrome: '#ffffff',
  // Chữ/nút trắng đặt trên nền màu thương hiệu; giữ trắng ở mọi chế độ.
  onPrimary: '#fff',
  // Số đếm trên viên thuốc màu trạng thái (tab đang chọn); chế độ tối các màu trạng thái sáng nên số phải tối.
  onTone: '#fff',
  // Khung ảnh sản phẩm, logo, QR: ảnh có nền trắng nên khung luôn trắng.
  imageBg: '#fff',
  brandDeep: '#0a5f8f',
  brandLight: '#36b3dc',
  chartBar: '#b9deee',
  chartBarHover: '#81c2df',
  // Màu phân loại cho biểu đồ tròn, dùng theo thứ tự cố định; đã kiểm tra phân biệt được với người mù màu.
  chartCat1: '#2a78d6',
  chartCat2: '#eb6834',
  chartCat3: '#1baf7a',
  chartCat4: '#eda100',
  chartCat5: '#e87ba4',
  chartOther: '#94a3b8',
  shadowChrome: '#1e293b12',
  shadowPrimary: '#087fad26',
  shadowCard: '#1e293b12',
  // Chỉ dùng cho component Ant Design.
  successSolid: '#16a34a',
  controlBorder: '#cbd5e1',
  sider: '#ffffff',
  menuHover: '#f4f7fb',
  rowHover: '#f2f9fc',
  segmentTrack: '#f0f4f8',
  segmentSelected: '#ffffff',
  selectedText: '#087fad',
}

export type Palette = typeof light

// Chế độ tối (khu quản lý, màn hình tài xế): ảnh, QR và màu thương hiệu giữ nguyên.
const dark: Palette = {
  ...light,
  primary: '#52b4e0',
  primarySoft: '#10293a',
  text: '#d4d7dc',
  textStrong: '#f4f5f7',
  textSecondary: '#aab0ba',
  textTertiary: '#9299a5',
  border: '#272b32',
  bg: '#08090c',
  warning: '#fbbf24',
  // Cùng màu đỏ với nhãn 'Trễ hẹn' (Tag red của Ant Design ở chế độ tối).
  danger: '#e84749',
  success: '#4ade80',
  moneyDue: '#fbbf24',
  moneyPaid: '#4ade80',
  moneyRefund: '#e84749',
  moneyDeposit: '#5bb8e3',
  accent: '#fb923c',
  accentSoft: '#431407',
  surface: '#121418',
  surfaceMuted: '#1a1d22',
  surfaceHover: '#22262d',
  surfaceSunken: '#0b0d10',
  borderStrong: '#4a505b',
  chrome: '#0b0d10',
  chartBar: '#24597a',
  chartBarHover: '#3a7fa8',
  chartCat1: '#3987e5',
  chartCat2: '#d95926',
  chartCat3: '#199e70',
  chartCat4: '#c98500',
  chartCat5: '#d55181',
  chartOther: '#64748b',
  shadowChrome: '#0008',
  shadowPrimary: '#0008',
  shadowCard: '#0006',
  successSolid: '#22c55e',
  controlBorder: '#4a505b',
  sider: '#0b0d10',
  menuHover: '#1a1d22',
  rowHover: '#1b1e24',
  segmentTrack: '#0b0d10',
  segmentSelected: '#2f353f',
  selectedText: '#5bb8e3',
  onTone: '#0b0d10',
}

export const palettes = { light, dark }

const toCssVars = (palette: Palette, base?: Palette) =>
  Object.entries(palette)
    .filter(([key, value]) => !base || base[key as keyof Palette] !== value)
    .map(([key, value]) => `--af-${key.replace(/[A-Z]/g, (char) => `-${char.toLowerCase()}`)}: ${value};`)
    .join(' ')

/** Gắn biến CSS màu vào <head> trước khi render; chế độ tối chỉ ghi lại những màu khác bản sáng. */
export function installPaletteVars() {
  const style = document.createElement('style')
  style.id = 'af-palette'
  style.textContent = `:root { ${toCssVars(light)} }\n:root[data-theme="dark"] { color-scheme: dark; ${toCssVars(dark, light)} }`
  document.head.prepend(style)
}

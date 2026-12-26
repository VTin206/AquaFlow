const MAX_SIDE = 256

/** Thu nhỏ để cạnh dài vừa 256px, giữ tỉ lệ; ảnh nhỏ hơn giữ nguyên. */
export function fitLogo(width: number, height: number) {
  const scale = Math.min(1, MAX_SIDE / Math.max(width, height))
  return { width: Math.max(1, Math.round(width * scale)), height: Math.max(1, Math.round(height * scale)) }
}

/**
 * Đọc ảnh chọn từ thiết bị thành data URL đã thu nhỏ. Logo đi kèm danh sách thương hiệu ở nhiều trang
 * nên không gửi ảnh gốc; giữ nền trong suốt.
 */
export async function readLogo(file: File): Promise<string> {
  const url = URL.createObjectURL(file)
  try {
    const image = new Image()
    await new Promise<void>((resolve, reject) => {
      image.onload = () => resolve()
      image.onerror = () => reject(new Error('Không đọc được ảnh này. Chọn ảnh PNG, JPG hoặc WEBP.'))
      image.src = url
    })
    const size = fitLogo(image.naturalWidth || MAX_SIDE, image.naturalHeight || MAX_SIDE)
    const canvas = document.createElement('canvas')
    canvas.width = size.width
    canvas.height = size.height
    const context = canvas.getContext('2d')
    if (!context) throw new Error('Trình duyệt không xử lý được ảnh.')
    context.imageSmoothingQuality = 'high'
    context.drawImage(image, 0, 0, size.width, size.height)
    return canvas.toDataURL('image/webp', 0.9)
  } finally {
    URL.revokeObjectURL(url)
  }
}

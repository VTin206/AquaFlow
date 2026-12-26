import { useState } from 'react'
import { App, Button, Upload } from 'antd'
import { ImagePlus } from 'lucide-react'
import { readLogo } from '../logoImage'

/** Ô logo trong form: chọn ảnh từ thiết bị (điện thoại mở thư viện ảnh), xem trước và gỡ. */
export function LogoInput({ value, onChange }: { value?: string | null; onChange?: (value: string) => void }) {
  const [reading, setReading] = useState(false)
  const { message } = App.useApp()
  // Trả về false để Upload không tự gửi lên server.
  const pick = (file: File) => {
    setReading(true)
    readLogo(file)
      .then((logo) => onChange?.(logo))
      .catch((error: Error) => message.error(error.message))
      .finally(() => setReading(false))
    return false
  }
  return (
    <div className="af-logo-input">
      {value && <img src={value} alt="Logo đang chọn" />}
      <Upload accept="image/*" maxCount={1} showUploadList={false} beforeUpload={pick}>
        <Button icon={<ImagePlus size={16} />} loading={reading}>
          {value ? 'Đổi ảnh' : 'Chọn ảnh'}
        </Button>
      </Upload>
      {value && (
        <Button type="text" onClick={() => onChange?.('')}>
          Gỡ logo
        </Button>
      )}
    </div>
  )
}

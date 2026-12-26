import { useRef, useState } from 'react'
import { Button, Segmented } from 'antd'
import type { TextAreaRef } from 'antd/es/input/TextArea'
import { Heading } from 'lucide-react'
import { TextArea } from '@/shared/components/TextArea'
import { articleBlocks } from './articleApi'
import { toggleHeading } from './articleBody'

/** Ô soạn nội dung bài: nút đặt tiêu đề nhỏ và xem trước đúng như trang khách, để người viết không phải nhớ ký hiệu "## ". */
export function ArticleBodyInput({ id, value = '', onChange }: { id?: string; value?: string; onChange?: (value: string) => void }) {
  const [preview, setPreview] = useState(false)
  const input = useRef<TextAreaRef>(null)

  const markHeading = () => {
    const area = input.current?.resizableTextArea?.textArea
    const next = toggleHeading(value, area?.selectionStart ?? value.length)
    onChange?.(next.text)
    // Chờ ô nhập nhận chữ mới rồi mới đặt lại con trỏ.
    requestAnimationFrame(() => {
      area?.focus()
      area?.setSelectionRange(next.caret, next.caret)
    })
  }

  return (
    <div className="af-article-body">
      <div className="af-article-body-bar">
        <Button size="small" icon={<Heading size={15} />} disabled={preview} onClick={markHeading}>
          Tiêu đề nhỏ
        </Button>
        <Segmented
          size="small"
          value={preview}
          onChange={setPreview}
          options={[
            { value: false, label: 'Soạn' },
            { value: true, label: 'Xem trước' },
          ]}
        />
      </div>
      {preview ? (
        <div className="af-article-preview" tabIndex={0} aria-label="Xem trước nội dung">
          {articleBlocks(value).map((block, index) =>
            block.kind === 'heading' ? <h3 key={index}>{block.text}</h3> : <p key={index}>{block.text}</p>,
          )}
        </div>
      ) : (
        <TextArea ref={input} id={id} rows={12} maxLength={20000} value={value} onChange={(event) => onChange?.(event.target.value)} />
      )}
    </div>
  )
}

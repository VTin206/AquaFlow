import { describe, expect, test } from 'vitest'
import { replyBlocks } from './shopReply'

describe('replyBlocks', () => {
  test('câu thường giữ nguyên', () => {
    const text = 'Bạn vui lòng bổ sung: địa chỉ, phường/xã.'
    expect(replyBlocks(text)).toEqual([{ kind: 'text', text }])
  })

  test('tách danh sách sản phẩm, tên có dấu chấm và số loại còn lại', () => {
    expect(
      replyBlocks(
        'Cửa hàng có: Aquafina 1.5 lít – 112.000 ₫/Thùng; LaVie bình úp 19 lít – 72.000 ₫/Bình và 3 loại khác. Bạn muốn đặt loại nào và cần bao nhiêu?',
      ),
    ).toEqual([
      { kind: 'text', text: 'Cửa hàng có:' },
      {
        kind: 'products',
        items: [
          { name: 'Aquafina 1.5 lít', price: '112.000 ₫/Thùng' },
          { name: 'LaVie bình úp 19 lít', price: '72.000 ₫/Bình' },
        ],
        more: '3 loại khác',
      },
      { kind: 'text', text: 'Bạn muốn đặt loại nào và cần bao nhiêu?' },
    ])
  })

  test('câu giới thiệu danh mục tách loại và thương hiệu thành từng dòng', () => {
    const [intro, list, ask] = replyBlocks(
      'Cửa hàng đang bán 63 sản phẩm (Nước khoáng, Nước tinh khiết) của Aquafina, LaVie. Ví dụ: Aquafina 500ml – 105.000 ₫/Thùng. Bạn muốn xem thương hiệu hay dung tích nào?',
    )
    expect(intro).toEqual({
      kind: 'text',
      text: 'Cửa hàng đang bán 63 sản phẩm.\nLoại: Nước khoáng, Nước tinh khiết\nThương hiệu: Aquafina, LaVie\nVí dụ:',
    })
    expect(list).toMatchObject({ kind: 'products', items: [{ name: 'Aquafina 500ml' }] })
    expect(ask).toEqual({ kind: 'text', text: 'Bạn muốn xem thương hiệu hay dung tích nào?' })
  })

  test('nhiều câu hỏi lại, mỗi câu một danh sách', () => {
    const blocks = replyBlocks(
      'Có nhiều sản phẩm phù hợp với “lavie” (2 bình): LaVie bình úp – 72.000 ₫/Bình; LaVie bình vòi – 75.000 ₫/Bình. Vui lòng chọn loại và dung tích.\nCó phải bạn muốn 1 sản phẩm sau? Dasani 510ml – 98.000 ₫/Thùng. Vui lòng chọn loại và dung tích.',
    )
    expect(blocks.map((block) => block.kind)).toEqual(['text', 'products', 'text', 'products', 'text'])
    expect(blocks[1]).toMatchObject({ items: [{ name: 'LaVie bình úp' }, { name: 'LaVie bình vòi' }] })
    expect(blocks[3]).toMatchObject({ items: [{ name: 'Dasani 510ml', price: '98.000 ₫/Thùng' }] })
  })
})

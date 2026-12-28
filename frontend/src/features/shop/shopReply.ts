export type ReplyBlock = { kind: 'text'; text: string } | { kind: 'products'; items: { name: string; price: string }[]; more?: string }

/** Một sản phẩm backend ghi trong câu trả lời: "Tên – 72.000 ₫/Bình". */
const PRODUCT = String.raw`[^;:?\n]+? – [\d.,]+ ₫\/[^;.?\n]+?`
const PRODUCT_LIST = new RegExp(String.raw`(?<=[:?] )(${PRODUCT}(?:; ${PRODUCT})*)(?: và (\d+ loại khác))?(?=\.|\?|\n|$)`, 'g')
/** Câu giới thiệu cả danh mục: tách loại và thương hiệu thành từng dòng cho dễ đọc. */
const CATALOG_INTRO = /^(Cửa hàng đang bán \d+ sản phẩm)(?: \(([^)]+)\))?(?: của (.+?))?\. Ví dụ:$/

const introLines = (text: string) => {
  const [, count, categories, brands] = CATALOG_INTRO.exec(text) ?? []
  if (!count) return text
  return [`${count}.`, categories && `Loại: ${categories}`, brands && `Thương hiệu: ${brands}`, 'Ví dụ:'].filter(Boolean).join('\n')
}

/**
 * Tách câu trả lời của cửa hàng thành đoạn chữ và danh sách sản phẩm. Chỉ đổi cách hiển thị nên không tốn thêm token;
 * câu không có danh sách thì giữ nguyên.
 */
export function replyBlocks(content: string): ReplyBlock[] {
  const blocks: ReplyBlock[] = []
  const addText = (text: string) => {
    const clean = text.replace(/^\s*[.;]?\s*/, '').trim()
    if (clean) blocks.push({ kind: 'text', text: introLines(clean) })
  }
  let end = 0
  for (const match of content.matchAll(PRODUCT_LIST)) {
    addText(content.slice(end, match.index))
    const items = match[1].split('; ').map((item) => {
      const cut = item.lastIndexOf(' – ')
      return { name: item.slice(0, cut), price: item.slice(cut + 3) }
    })
    blocks.push({ kind: 'products', items, more: match[2] })
    end = match.index + match[0].length
  }
  if (!end) return [{ kind: 'text', text: content }]
  addText(content.slice(end))
  return blocks
}

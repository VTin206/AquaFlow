import { replyBlocks } from '../shopReply'

/** Câu trả lời của cửa hàng trong khung chat; sản phẩm hiện thành từng dòng tên và giá. */
export function ShopReply({ content }: { content: string }) {
  return replyBlocks(content).map((block, index) =>
    block.kind === 'text' ? (
      <p key={index}>{block.text}</p>
    ) : (
      <ul key={index} className="chat-products">
        {block.items.map((item) => (
          <li key={item.name}>
            <span>{item.name}</span>
            <strong>{item.price}</strong>
          </li>
        ))}
        {block.more && <li className="is-more">và {block.more}</li>}
      </ul>
    ),
  )
}

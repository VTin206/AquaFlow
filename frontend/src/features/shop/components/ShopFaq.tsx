import { Collapse } from 'antd'
import { ArrowRight } from 'lucide-react'
import { Link } from 'react-router'
import { usePublishedArticles } from '@/features/articles/useArticles'

/**
 * Thông tin cần biết trước khi đặt: lấy từ các bài chính sách cửa hàng đã đăng (giao hàng, cọc vỏ, đổi trả, thanh toán),
 * mở từng mục để đọc tóm tắt, bấm "Đọc đầy đủ" để sang bài. Chưa có bài chính sách thì ẩn cả khối.
 */
export function ShopFaq() {
  const policies = (usePublishedArticles('POLICY').data ?? []).filter((policy) => policy.summary?.trim())
  if (!policies.length) return null
  return (
    <section className="af-shop-faq" aria-labelledby="af-shop-faq-title">
      <h2 id="af-shop-faq-title">Thông tin cần biết</h2>
      <Collapse
        accordion
        ghost
        expandIconPosition="end"
        defaultActiveKey={policies[0].slug}
        items={policies.map((policy) => ({
          key: policy.slug,
          label: policy.title,
          children: (
            <>
              <p>{policy.summary}</p>
              <Link to={`/shop/policy/${policy.slug}`} className="af-shop-faq-more">
                Đọc đầy đủ <ArrowRight size={15} aria-hidden />
              </Link>
            </>
          ),
        }))}
      />
    </section>
  )
}

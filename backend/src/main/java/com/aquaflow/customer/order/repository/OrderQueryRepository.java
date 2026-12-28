package com.aquaflow.customer.order.repository;

import com.aquaflow.customer.order.application.OrderSearch;
import com.aquaflow.customer.order.domain.OrderStatus;
import com.aquaflow.shared.api.PageRequestParams;
import com.aquaflow.shared.api.SearchKeyword;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Truy vấn danh sách đơn có lọc/tìm/phân trang bằng SQL. Chỉ trả id theo đúng thứ tự;
 * OrderService nạp entity và dòng hàng theo lô để không lặp truy vấn từng đơn.
 */
@Repository
public class OrderQueryRepository {

    public record IdPage(List<Long> ids, long total) {
    }

    public record Balance(BigDecimal paid, BigDecimal due, BigDecimal refundDue, BigDecimal returned) {
        public static final Balance ZERO = new Balance(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);

        public Balance(BigDecimal paid, BigDecimal due, BigDecimal refundDue) {
            this(paid, due, refundDue, BigDecimal.ZERO);
        }
    }

    /**
     * Đơn còn việc phải làm: chưa giao xong và chưa hủy, hoặc đã giao nhưng còn tiền phải thu/phải hoàn. Đơn đã giao
     * và đã thu đủ là xong việc (không có bước nào chuyển sang COMPLETED), nên không kéo theo mãi trong tập làm việc.
     * Cần {@code b} là {@code order_payment_balances} nối theo đơn.
     */
    private static final String ACTIVE = """
            (o.status NOT IN ('DELIVERED', 'COMPLETED', 'CANCELLED')
             OR (o.status IN ('DELIVERED', 'COMPLETED') AND (COALESCE(b.due, 0) > 0 OR COALESCE(b.refund_due, 0) > 0)))""";

    /** Lần giao gần nhất của phân công đang hiệu lực (phân công cũ đã thay thì không tính). */
    private static final String LAST_ATTEMPT_JOIN = """
             LEFT JOIN LATERAL (
                SELECT a.outcome FROM delivery_attempts a
                JOIN delivery_assignments da ON da.id = a.assignment_id
                WHERE da.order_id = o.id AND da.active
                ORDER BY a.attempted_at DESC, a.id DESC LIMIT 1
             ) last_attempt ON true""";

    /** Đơn chưa xong có lần giao gần nhất thất bại: mức 0, và cờ {@code lastAttemptFailed} trong danh sách đơn. */
    private static final String LAST_ATTEMPT_FAILED =
            "o.status IN ('PENDING', 'CONFIRMED', 'PREPARING', 'OUT_FOR_DELIVERY') AND last_attempt.outcome = 'FAILED'";

    /**
     * Mức ưu tiên xử lý, giống bảng Đơn hàng ở frontend (compareOrderPriority):
     * 0 giao thất bại, 1 quá giờ hẹn, 2 chờ xác nhận, 3 đang xử lý, 4 đã giao còn nợ, 5 xong/hủy.
     * Đơn quá giờ dùng cùng điều kiện với cảnh báo ORDER_OVERDUE.
     */
    private static final String PRIORITY_JOINS = LAST_ATTEMPT_JOIN + "\n" + """
             CROSS JOIN LATERAL (
                SELECT CASE
                    WHEN %s THEN 0
                    WHEN o.status IN ('PENDING', 'CONFIRMED', 'PREPARING', 'OUT_FOR_DELIVERY') AND o.fulfillment_type = 'DELIVERY'
                        AND COALESCE(o.requested_delivery_until, o.requested_delivery_at) < CURRENT_TIMESTAMP THEN 1
                    WHEN o.status = 'PENDING' THEN 2
                    WHEN o.status IN ('CONFIRMED', 'PREPARING', 'OUT_FOR_DELIVERY') THEN 3
                    WHEN o.status = 'DELIVERED' AND b.due > 0 THEN 4
                    ELSE 5 END AS rank
             ) priority""".formatted(LAST_ATTEMPT_FAILED);

    /**
     * Trong từng mức: việc cần làm sớm nhất trước, tính theo giờ hẹn hoặc lúc đặt nếu không hẹn (đơn "giao sớm nhất"
     * cần làm ngay từ lúc đặt, nên không xếp sau đơn hẹn giờ muộn hơn); đơn đã xong/hủy mới nhất trước.
     */
    private static final String PRIORITY_ORDER = """
             ORDER BY priority.rank,
                CASE WHEN priority.rank < 5 THEN COALESCE(o.requested_delivery_at, o.created_at) END ASC NULLS LAST,
                CASE WHEN priority.rank < 5 THEN o.created_at END ASC,
                o.created_at DESC, o.id DESC""";

    private final NamedParameterJdbcTemplate jdbc;

    public OrderQueryRepository(JdbcTemplate jdbc) {
        this.jdbc = new NamedParameterJdbcTemplate(jdbc);
    }

    public record EmailDetails(String recipient, Map<Long, String> productNames) {}

    /** Chỉ lấy email của chính tài khoản khách đã tạo đơn, kể cả khi người nhận hàng là người khác. */
    public Optional<EmailDetails> emailDetails(long orderId, long userId) {
        return jdbc.query("""
                SELECT u.email, i.product_id, p.name
                FROM orders o
                JOIN customers c ON c.id = o.customer_id AND c.active
                JOIN users u ON u.id = c.user_id AND u.id = o.created_by
                JOIN roles r ON r.id = u.role_id AND r.code = 'CUSTOMER'
                JOIN order_items i ON i.order_id = o.id
                JOIN products p ON p.id = i.product_id
                WHERE o.id = :orderId AND u.id = :userId AND u.status = 'ACTIVE'
                  AND trim(u.email) <> ''
                """, Map.of("orderId", orderId, "userId", userId), rows -> {
            if (!rows.next()) return Optional.empty();
            String recipient = rows.getString("email");
            Map<Long, String> names = new HashMap<>();
            do {
                names.put(rows.getLong("product_id"), rows.getString("name"));
            } while (rows.next());
            return Optional.of(new EmailDetails(recipient, names));
        });
    }

    public IdPage search(OrderSearch search, PageRequestParams page) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        String where = where(search, params);
        long total = jdbc.queryForObject(
                "SELECT COUNT(*) FROM orders o JOIN order_payment_balances b ON b.order_id = o.id" + where,
                params, Long.class);
        if (total == 0 || page.offset() >= total) return new IdPage(List.of(), total);
        params.addValue("limit", page.size()).addValue("offset", page.offset());
        List<Long> ids = jdbc.queryForList(
                "SELECT o.id FROM orders o JOIN order_payment_balances b ON b.order_id = o.id " + PRIORITY_JOINS + where
                        + " " + PRIORITY_ORDER + " LIMIT :limit OFFSET :offset",
                params, Long.class);
        return new IdPage(ids, total);
    }

    /** Số đơn theo trạng thái trên toàn bộ đơn; trạng thái chưa có đơn vẫn có mặt với giá trị 0. */
    public Map<OrderStatus, Long> statusCounts() {
        Map<OrderStatus, Long> counts = new EnumMap<>(OrderStatus.class);
        for (OrderStatus status : OrderStatus.values()) counts.put(status, 0L);
        jdbc.query("SELECT status, COUNT(*) AS n FROM orders GROUP BY status", rs -> {
            counts.put(OrderStatus.valueOf(rs.getString("status")), rs.getLong("n"));
        });
        return counts;
    }

    /**
     * Tập đơn các màn hình vận hành cần (đếm chờ xác nhận, Tổng quan, giao hàng, gợi ý khi nhận đơn):
     * mọi đơn còn việc phải làm cộng với đơn tạo từ {@code since}. Không phụ thuộc tổng số đơn lịch sử.
     */
    public List<Long> workingSetIds(OffsetDateTime since) {
        return jdbc.queryForList(
                "SELECT o.id FROM orders o LEFT JOIN order_payment_balances b ON b.order_id = o.id WHERE " + ACTIVE
                        + " OR o.created_at >= :since ORDER BY o.created_at DESC, o.id DESC",
                new MapSqlParameterSource("since", since), Long.class);
    }

    public List<Long> customerOrderIds(long customerId) {
        return jdbc.queryForList(
                "SELECT o.id FROM orders o WHERE o.customer_id = :customerId ORDER BY o.created_at DESC, o.id DESC",
                new MapSqlParameterSource("customerId", customerId), Long.class);
    }

    /** Trong các đơn cho trước, những đơn chưa xong có lần giao gần nhất thất bại (cùng điều kiện với mức ưu tiên 0). */
    public Set<Long> lastAttemptFailed(Collection<Long> orderIds) {
        if (orderIds.isEmpty()) return Set.of();
        return new HashSet<>(jdbc.queryForList(
                "SELECT o.id FROM orders o " + LAST_ATTEMPT_JOIN + " WHERE o.id IN (:ids) AND " + LAST_ATTEMPT_FAILED,
                new MapSqlParameterSource("ids", orderIds), Long.class));
    }

    public Map<Long, Balance> balances(Collection<Long> orderIds) {
        Map<Long, Balance> balances = new HashMap<>();
        if (orderIds.isEmpty()) return balances;
        jdbc.query("SELECT order_id, paid, due, refund_due, returned FROM order_payment_balances WHERE order_id IN (:ids)",
                new MapSqlParameterSource("ids", orderIds),
                rs -> {
                    balances.put(rs.getLong("order_id"),
                            new Balance(rs.getBigDecimal("paid"), rs.getBigDecimal("due"), rs.getBigDecimal("refund_due"),
                                    rs.getBigDecimal("returned")));
                });
        return balances;
    }

    private static String where(OrderSearch search, MapSqlParameterSource params) {
        List<String> conditions = new ArrayList<>();
        if (!search.statuses().isEmpty()) {
            conditions.add("o.status IN (:statuses)");
            params.addValue("statuses", search.statuses().stream().map(Enum::name).toList());
        }
        if (search.fulfillmentType() != null) {
            conditions.add("o.fulfillment_type = :fulfillment");
            params.addValue("fulfillment", search.fulfillmentType().name());
        }
        if (search.payment() != null) {
            // Giống bộ lọc cũ ở frontend: đơn hủy không tính là còn phải thu hay đã thanh toán.
            conditions.add(search.payment() == OrderSearch.PaymentFilter.DUE
                    ? "o.status <> 'CANCELLED' AND b.due > 0"
                    : "o.status <> 'CANCELLED' AND b.due = 0");
        }
        SearchKeyword keyword = search.keyword();
        if (keyword != null) {
            params.addValue("keyword", keyword.text());
            String text = """
                    (af_search_text(concat_ws(' ', o.order_code, o.recipient_name, o.recipient_phone))
                         LIKE '%' || af_search_text(:keyword) || '%'
                     OR EXISTS (SELECT 1 FROM order_items i JOIN products p ON p.id = i.product_id
                                WHERE i.order_id = o.id AND af_search_text(p.name) LIKE '%' || af_search_text(:keyword) || '%')""";
            if (keyword.phone() != null && !keyword.phone().isEmpty()) {
                params.addValue("phone", keyword.phone());
                text += "\n     OR af_phone_digits(o.recipient_phone) LIKE '%' || :phone || '%'";
            }
            conditions.add(text + ")");
        }
        return conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions);
    }
}

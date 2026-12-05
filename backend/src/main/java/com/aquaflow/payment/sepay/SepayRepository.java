package com.aquaflow.payment.sepay;

import com.aquaflow.payment.sepay.SepayDtos.Transaction;
import com.aquaflow.payment.sepay.SepayDtos.Webhook;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class SepayRepository {
    private final JdbcTemplate jdbc;

    public SepayRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record QrRequest(long id, long orderId, String code, BigDecimal amount, String status) {
    }

    private static QrRequest qr(java.sql.ResultSet r, int n) throws java.sql.SQLException {
        return new QrRequest(r.getLong("id"), r.getLong("order_id"), r.getString("transfer_content"),
                r.getBigDecimal("requested_amount"), r.getString("status"));
    }

    /** Đơn theo mã theo dõi (liên kết khách nhận khi đặt hàng, không cần đăng nhập). */
    public Optional<Long> orderIdByTrackingToken(String token) {
        return jdbc.queryForList("SELECT id FROM orders WHERE tracking_token=?", Long.class, token).stream().findFirst();
    }

    public Optional<QrRequest> pendingFor(long orderId) {
        return jdbc.query("SELECT * FROM qr_payment_requests WHERE order_id=? AND status='PENDING'", SepayRepository::qr, orderId)
                .stream().findFirst();
    }

    public Optional<QrRequest> byCode(String code) {
        return jdbc.query("SELECT * FROM qr_payment_requests WHERE transfer_content=?", SepayRepository::qr, code)
                .stream().findFirst();
    }

    public QrRequest insertRequest(long orderId, String code, BigDecimal amount, String bankName, String bankAccount) {
        return jdbc.queryForObject("""
                INSERT INTO qr_payment_requests(order_id,requested_amount,transfer_content,payee_bank_name,payee_account_snapshot)
                VALUES (?,?,?,?,?) RETURNING *
                """, SepayRepository::qr, orderId, amount, code, bankName, bankAccount);
    }

    public void updateAmount(long requestId, BigDecimal amount) {
        jdbc.update("UPDATE qr_payment_requests SET requested_amount=? WHERE id=?", amount, requestId);
    }

    public void markConfirmed(long requestId) {
        jdbc.update("UPDATE qr_payment_requests SET status='CONFIRMED' WHERE id=?", requestId);
    }

    public boolean codeExists(String code) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM qr_payment_requests WHERE transfer_content=?)", Boolean.class, code));
    }

    /** Lưu webhook; trả rỗng khi SePay gửi lại giao dịch đã nhận (trùng sepay_id). */
    public Optional<Long> insertTransaction(Webhook w, String code, QrRequest request, String result) {
        return jdbc.queryForList("""
                INSERT INTO sepay_transactions(sepay_id,gateway,transaction_date,account_number,transfer_type,amount,content,
                  reference_code,payment_code,qr_request_id,order_id,result)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?) ON CONFLICT (sepay_id) DO NOTHING RETURNING id
                """, Long.class, w.id(), w.gateway(), w.transactionDate(), w.accountNumber(), w.transferType(),
                w.transferAmount(), w.content(), w.referenceCode(), code,
                request == null ? null : request.id(), request == null ? null : request.orderId(), result)
                .stream().findFirst();
    }

    /** Ghi phiếu thu chuyển khoản do SePay xác nhận (không có nhân viên ghi) và gắn vào giao dịch. */
    public long recordMatched(long transactionId, long sepayId, QrRequest request, BigDecimal amount, String referenceCode) {
        UUID requestId = UUID.nameUUIDFromBytes(("sepay:" + sepayId).getBytes(StandardCharsets.UTF_8));
        Long paymentId = jdbc.queryForObject("""
                INSERT INTO payments(order_id,qr_request_id,direction,method,amount,status,external_reference,note,confirmed_at,request_id)
                VALUES (?,?,'IN','BANK_TRANSFER',?,'CONFIRMED',?,?,NOW(),?) RETURNING id
                """, Long.class, request.orderId(), request.id(), amount, "SEPAY-" + sepayId,
                referenceCode == null ? "SePay" : "SePay · " + referenceCode, requestId);
        jdbc.update("INSERT INTO payment_allocations(payment_id,allocation_type,amount) VALUES (?,'SALE',?)", paymentId, amount);
        jdbc.queryForObject("SELECT refresh_order_payment_status(?)", Object.class, request.orderId());
        jdbc.update("UPDATE sepay_transactions SET result='MATCHED',payment_id=? WHERE id=?", paymentId, transactionId);
        return paymentId;
    }

    public List<Transaction> transactions(String result) {
        String filter = result == null ? "" : " WHERE t.result=?";
        Object[] args = result == null ? new Object[0] : new Object[]{result};
        return jdbc.query("""
                SELECT t.*, o.order_code FROM sepay_transactions t LEFT JOIN orders o ON o.id=t.order_id
                """ + filter + " ORDER BY t.received_at DESC, t.id DESC LIMIT 200",
                (r, n) -> new Transaction(r.getLong("id"), r.getLong("sepay_id"), r.getString("gateway"),
                        r.getString("transaction_date"), r.getString("account_number"), r.getBigDecimal("amount"),
                        r.getString("content"), r.getString("reference_code"), r.getString("payment_code"),
                        r.getObject("order_id", Long.class), r.getString("order_code"), r.getObject("payment_id", Long.class),
                        r.getString("result"), r.getObject("received_at", OffsetDateTime.class)), args);
    }
}

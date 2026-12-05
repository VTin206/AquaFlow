package com.aquaflow.payment.sepay;

import com.aquaflow.payment.PaymentRepository;
import com.aquaflow.payment.sepay.SepayDtos.PaymentRequest;
import com.aquaflow.payment.sepay.SepayDtos.Transaction;
import com.aquaflow.payment.sepay.SepayDtos.Webhook;
import com.aquaflow.payment.sepay.SepayRepository.QrRequest;
import com.aquaflow.shared.api.BadRequestException;
import com.aquaflow.workspace.repository.StoreSettingsRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Chuyển khoản qua SePay. Mỗi đơn có một mã thanh toán (DH + 8 ký tự) để khách ghi vào nội dung chuyển khoản.
 * Webhook chỉ tự ghi phiếu thu khi đúng tài khoản cửa hàng, tiền vào, đúng mã và đúng số còn phải thu; các trường hợp
 * khác được lưu lại để nhân viên đối soát thủ công. Mỗi giao dịch SePay chỉ được ghi một lần.
 */
@Service
public class SepayService {
    static final String PREFIX = "DH";
    static final String ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";
    static final int LENGTH = 8;
    private static final Pattern CODE = Pattern.compile(PREFIX + "[" + ALPHABET + "]{" + LENGTH + "}");
    private static final Set<String> CLOSED = Set.of("PENDING", "CANCELLED");
    private static final Set<String> RESULTS = Set.of("MATCHED", "UNMATCHED", "UNDERPAID", "OVERPAID",
            "WRONG_ACCOUNT", "OUTGOING", "ORDER_CLOSED");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SepayRepository repository;
    private final PaymentRepository payments;
    private final StoreSettingsRepository storeSettings;

    public SepayService(SepayRepository repository, PaymentRepository payments, StoreSettingsRepository storeSettings) {
        this.repository = repository;
        this.payments = payments;
        this.storeSettings = storeSettings;
    }

    /** Lấy hoặc tạo mã thanh toán cho số còn phải thu hiện tại của đơn. */
    @Transactional
    public PaymentRequest paymentRequest(long orderId) {
        payments.lockOrder(orderId);
        var balance = payments.balance(orderId);
        var bank = storeSettings.get().settings();
        if (CLOSED.contains(balance.status()) || bank.bankAccount() == null)
            return new PaymentRequest(orderId, "UNAVAILABLE", null, null, bank.bankName(), bank.bankAccount(), bank.bankHolder());
        if (balance.due().signum() <= 0)
            return new PaymentRequest(orderId, "PAID", null, null, bank.bankName(), bank.bankAccount(), bank.bankHolder());
        QrRequest request = repository.pendingFor(orderId).orElse(null);
        if (request == null) {
            request = repository.insertRequest(orderId, newCode(), balance.due(), bank.bankName(), bank.bankAccount());
        } else if (request.amount().compareTo(balance.due()) != 0) {
            repository.updateAmount(request.id(), balance.due());
        }
        return new PaymentRequest(orderId, "PENDING", request.code(), balance.due(),
                bank.bankName(), bank.bankAccount(), bank.bankHolder());
    }

    /** Như {@link #paymentRequest(long)} cho khách vãng lai, tìm đơn bằng mã theo dõi. */
    @Transactional
    public PaymentRequest paymentRequestByTrackingToken(String token) {
        long orderId = repository.orderIdByTrackingToken(token)
                .orElseThrow(() -> new com.aquaflow.shared.api.NotFoundException("Không tìm thấy đơn hàng"));
        return paymentRequest(orderId);
    }

    /** Xử lý webhook SePay; trả kết quả đối soát (DUPLICATE khi SePay gửi lại giao dịch đã nhận). */
    @Transactional
    public String receive(Webhook webhook) {
        if (webhook == null || webhook.id() == null || webhook.transferAmount() == null || webhook.transferAmount().signum() <= 0)
            throw new BadRequestException("Webhook SePay thiếu mã giao dịch hoặc số tiền.");
        String code = paymentCode(webhook.code(), webhook.content());
        QrRequest request = code == null ? null : repository.byCode(code).orElse(null);
        if (request != null) payments.lockOrder(request.orderId());

        String result = classify(webhook, request);
        var transactionId = repository.insertTransaction(webhook, code, request, "MATCHED".equals(result) ? "UNMATCHED" : result);
        if (transactionId.isEmpty()) return "DUPLICATE";
        if ("MATCHED".equals(result)) {
            repository.recordMatched(transactionId.get(), webhook.id(), request, webhook.transferAmount(), webhook.referenceCode());
            repository.markConfirmed(request.id());
        }
        return result;
    }

    private String classify(Webhook webhook, QrRequest request) {
        if (!"in".equalsIgnoreCase(webhook.transferType())) return "OUTGOING";
        String account = storeSettings.get().settings().bankAccount();
        if (account == null || !account.equals(webhook.accountNumber())) return "WRONG_ACCOUNT";
        if (request == null) return "UNMATCHED";
        var balance = payments.balance(request.orderId());
        if (CLOSED.contains(balance.status())) return "ORDER_CLOSED";
        int compared = webhook.transferAmount().compareTo(balance.due());
        if (compared < 0) return "UNDERPAID";
        if (compared > 0) return "OVERPAID";
        return "MATCHED";
    }

    @Transactional(readOnly = true)
    public List<Transaction> transactions(String result) {
        if (result != null && !RESULTS.contains(result)) throw new BadRequestException("Kết quả đối soát không hợp lệ.");
        return repository.transactions(result);
    }

    /** Mã thanh toán từ trường code (SePay tự nhận theo cấu hình) hoặc tìm trong nội dung chuyển khoản. */
    static String paymentCode(String code, String content) {
        for (String text : new String[]{code, content}) {
            if (text == null) continue;
            var matcher = CODE.matcher(text.toUpperCase(Locale.ROOT));
            if (matcher.find()) return matcher.group();
        }
        return null;
    }

    private String newCode() {
        for (int attempt = 0; attempt < 5; attempt++) {
            StringBuilder code = new StringBuilder(PREFIX);
            for (int i = 0; i < LENGTH; i++) code.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
            if (!repository.codeExists(code.toString())) return code.toString();
        }
        throw new IllegalStateException("Không tạo được mã thanh toán, vui lòng thử lại.");
    }
}

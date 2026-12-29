package com.aquaflow.inventory.application;

import com.aquaflow.inventory.domain.*;
import com.aquaflow.inventory.repository.*;
import com.aquaflow.shared.api.ConflictException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Clock;
import java.time.LocalDate;
import java.util.*;

@Service
public class StockDispatchService {
    private final StockReservationRepository reservations;
    private final InventoryBalanceRepository balances;
    private final InventoryMovementRepository movements;
    private final Clock clock;

    public StockDispatchService(StockReservationRepository reservations, InventoryBalanceRepository balances,
                                InventoryMovementRepository movements, Clock clock) {
        this.reservations = reservations;
        this.balances = balances;
        this.movements = movements;
        this.clock = clock;
    }

    /** Caller holds the order lock. Export the entire reservation, never an arbitrary client quantity. */
    @Transactional
    public List<DispatchedLine> dispatch(Long orderId, List<ReservationLine> lines, Long actorId, boolean counter) {
        if (lines.isEmpty()) throw new ConflictException("Đơn không có hàng để xuất");
        var held = reservations.findByOrderItemIdIn(lines.stream().map(ReservationLine::orderItemId).toList());
        List<StockReservation> active = new ArrayList<>();
        for (var line : lines) {
            var matching = held.stream().filter(r -> r.getOrderItemId().equals(line.orderItemId())).toList();
            if (matching.stream().anyMatch(r -> r.getOutstanding() > 0
                    && (r.getQuantityDispatched() != 0 || r.getQuantityReleased() != 0))) {
                throw new ConflictException("Reservation đang có lịch sử một phần dispatch/release không hợp lệ");
            }
            var current = matching.stream().filter(r -> r.getOutstanding() > 0).toList();
            if (current.isEmpty() || current.stream().anyMatch(r ->
                    !r.getBatch().getProduct().getId().equals(line.productId()))
                    || current.stream().mapToLong(StockReservation::getOutstanding).sum() != line.quantity()) {
                throw new ConflictException("Hàng giữ cho đơn không đầy đủ hoặc đã được xuất/giải phóng");
            }
            active.addAll(current);
        }
        // Same product/FEFO order as reserve() to avoid lock inversions across orders.
        var sorted = active.stream().sorted(Comparator
                .comparing((StockReservation r) -> r.getBatch().getProduct().getId())
                .thenComparing(r -> r.getBatch().getExpiresOn())
                .thenComparing(r -> r.getBatch().getId())).toList();
        List<DispatchedLine> result = new ArrayList<>();
        for (var reservation : sorted) {
            var batch = reservation.getBatch();
            if (!batch.isSellableOn(LocalDate.now(clock))) {
                throw new ConflictException("Lô " + batch.getLotCode() + " đã hết hạn, không thể xuất kho");
            }
            var balance = balances.findForUpdateByBatchId(batch.getId())
                    .orElseThrow(() -> new ConflictException("Không tìm thấy tồn kho của lô " + batch.getLotCode()));
            int quantity = reservation.getOutstanding();
            balance.dispatch(quantity);
            reservation.dispatchOutstanding();
            movements.save(new InventoryMovement(batch, counter ? MovementType.COUNTER_SALE : MovementType.DISPATCH,
                    quantity, MovementReferenceType.ORDER, orderId, "Xuất kho theo đơn", actorId));
            result.add(new DispatchedLine(reservation.getOrderItemId(), batch.getProduct().getId(),
                    batch.getId(), batch.getLotCode(), batch.getExpiresOn(), quantity));
        }
        return result;
    }

    /** Ngược của {@link #dispatch}: từng dòng về đúng lô đã xuất và được giữ lại cho đơn. Bên gọi đang khóa đơn. */
    @Transactional
    public void undo(Long orderId, List<DispatchedLine> lines, Long actorId) {
        var held = reservations.findByOrderItemIdIn(lines.stream().map(DispatchedLine::orderItemId).distinct().toList());
        // Cùng thứ tự khóa sản phẩm/hạn dùng/lô với dispatch().
        for (var line : lines.stream().sorted(Comparator.comparing(DispatchedLine::productId)
                .thenComparing(DispatchedLine::expiresOn).thenComparing(DispatchedLine::batchId)).toList()) {
            // Đơn giao lại có thể xuất lại đúng lô cũ: reservation mới nhất là của lần xuất này.
            var reservation = held.stream()
                    .filter(r -> r.getOrderItemId().equals(line.orderItemId()) && r.getBatch().getId().equals(line.batchId())
                            && r.getQuantityDispatched() == line.quantity())
                    .max(Comparator.comparing(StockReservation::getId))
                    .orElseThrow(() -> new ConflictException("Không khớp hàng giữ của lô " + line.lotCode()));
            var balance = balances.findForUpdateByBatchId(line.batchId())
                    .orElseThrow(() -> new ConflictException("Không tìm thấy tồn kho của lô " + line.lotCode()));
            balance.undoDispatch(line.quantity());
            reservation.undoDispatch(line.quantity());
            movements.save(new InventoryMovement(reservation.getBatch(), MovementType.RETURN, line.quantity(),
                    MovementReferenceType.ORDER, orderId, "Hủy xuất kho, hàng chưa rời cửa hàng", actorId));
        }
    }
}

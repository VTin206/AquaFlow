package com.aquaflow.inventory.repository;

import com.aquaflow.inventory.domain.ProductBatch;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface ProductBatchRepository extends JpaRepository<ProductBatch, Long> {
    Optional<ProductBatch> findByProductIdAndLotCode(Long productId, String lotCode);

    /** Lô có dòng tồn kho (tạo khi xác nhận phiếu nhập hoặc điều chỉnh kho). */
    @Query("select count(ib) > 0 from InventoryBalance ib where ib.batch.id = :batchId")
    boolean hasBalance(@Param("batchId") Long batchId);

    /** Lô thuộc một phiếu nhập đã xác nhận. */
    @Query("""
            select count(i) > 0 from PurchaseItem i where i.batch.id = :batchId
            and i.receipt.status = com.aquaflow.inventory.domain.PurchaseReceiptStatus.CONFIRMED
            """)
    boolean inConfirmedReceipt(@Param("batchId") Long batchId);

    /**
     * Lô đã từng có hàng trong kho. Lô chỉ nằm trong phiếu nháp/đã hủy thì chưa có hàng nào: sửa ngày của lô không ảnh
     * hưởng tồn kho, đơn hay báo cáo.
     */
    default boolean hasStockHistory(Long batchId) {
        return hasBalance(batchId) || inConfirmedReceipt(batchId);
    }
}

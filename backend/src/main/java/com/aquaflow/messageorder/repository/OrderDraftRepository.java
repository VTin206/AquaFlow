package com.aquaflow.messageorder.repository;

import com.aquaflow.messageorder.domain.*;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.util.*;

public interface OrderDraftRepository extends JpaRepository<OrderDraft, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from OrderDraft d where d.id=:id")
    Optional<OrderDraft> lockById(@Param("id") Long id);

    @Query("select d from OrderDraft d left join fetch d.items where d.id=:id")
    Optional<OrderDraft> findDetails(@Param("id") Long id);

    List<OrderDraft> findTop20ByChannelAndCustomerIdOrderByCreatedAtDesc(
            MessageChannel channel, Long customerId);

    List<OrderDraft> findTop20ByChannelAndExternalUserIdOrderByCreatedAtDesc(
            MessageChannel channel, String externalUserId);
}

package com.aquaflow.messageorder.repository;

import com.aquaflow.messageorder.domain.CustomerChannel;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface CustomerChannelRepository extends JpaRepository<CustomerChannel, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<CustomerChannel> findByExternalUserId(String externalUserId);

    @Modifying
    @Query(
            value =
                    """
                    INSERT INTO customer_channels (channel, external_user_id) VALUES ('ZALO', :externalId)
                    ON CONFLICT (channel, external_user_id) DO NOTHING
                    """,
            nativeQuery = true)
    void insertIfAbsent(@Param("externalId") String externalId);
}

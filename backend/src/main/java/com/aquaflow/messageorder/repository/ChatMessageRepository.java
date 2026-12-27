package com.aquaflow.messageorder.repository;

import com.aquaflow.messageorder.domain.*;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.*;

public interface ChatMessageRepository extends JpaRepository<ChatMessage, Long> {
    List<ChatMessage> findTop100ByChannelAndCustomerIdOrderByIdDesc(
            MessageChannel channel, Long customerId);

    Optional<ChatMessage> findFirstByChannelAndCustomerIdAndDirectionOrderByIdDesc(
            MessageChannel channel, Long customerId, ChatMessage.Direction direction);

    Optional<ChatMessage> findFirstByChannelAndExternalUserIdAndDirectionOrderByIdDesc(
            MessageChannel channel, String externalUserId, ChatMessage.Direction direction);

    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query(
            value =
                    "insert into"
                        + " chat_messages(channel,external_user_id,direction,content,provider_message_id,created_at)"
                        + " values ('ZALO',:external,'INBOUND',:content,:providerId,now()) on"
                        + " conflict(channel,provider_message_id) do nothing",
            nativeQuery = true)
    int insertZaloIfNew(
            @org.springframework.data.repository.query.Param("external") String external,
            @org.springframework.data.repository.query.Param("content") String content,
            @org.springframework.data.repository.query.Param("providerId") String providerId);
}

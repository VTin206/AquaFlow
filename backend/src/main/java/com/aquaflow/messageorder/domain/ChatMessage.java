package com.aquaflow.messageorder.domain;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "chat_messages")
public class ChatMessage {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private MessageChannel channel;

    @Column(name = "customer_id")
    private Long customerId;

    @Column(name = "external_user_id", length = 200)
    private String externalUserId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private Direction direction;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String content;

    @Column(name = "provider_message_id", length = 200)
    private String providerMessageId;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt = OffsetDateTime.now();

    protected ChatMessage() {}

    public ChatMessage(
            MessageChannel channel,
            Long customerId,
            String externalUserId,
            Direction direction,
            String content,
            String providerMessageId) {
        this.channel = channel;
        this.customerId = customerId;
        this.externalUserId = externalUserId;
        this.direction = direction;
        this.content = content;
        this.providerMessageId = providerMessageId;
    }

    public Long getId() {
        return id;
    }

    public MessageChannel getChannel() {
        return channel;
    }

    public Long getCustomerId() {
        return customerId;
    }

    public String getExternalUserId() {
        return externalUserId;
    }

    public Direction getDirection() {
        return direction;
    }

    public String getContent() {
        return content;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public enum Direction {
        INBOUND,
        OUTBOUND
    }
}

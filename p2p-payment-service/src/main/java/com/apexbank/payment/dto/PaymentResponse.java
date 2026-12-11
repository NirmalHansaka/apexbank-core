package com.apexbank.payment.dto;

import com.apexbank.payment.domain.PaymentStatus;
import com.apexbank.payment.domain.PaymentTransaction;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentResponse(
        UUID transactionId,
        String idempotencyKey,
        String senderAccountId,
        String receiverAccountId,
        BigDecimal amount,
        String currency,
        String reference,
        PaymentStatus status,
        Instant createdAt,
        boolean idempotentReplay
) {
    public static PaymentResponse from(PaymentTransaction tx, boolean idempotentReplay) {
        return new PaymentResponse(
                tx.getId(),
                tx.getIdempotencyKey(),
                tx.getSenderAccountId(),
                tx.getReceiverAccountId(),
                tx.getAmount(),
                tx.getCurrency(),
                tx.getReference(),
                tx.getStatus(),
                tx.getCreatedAt(),
                idempotentReplay
        );
    }
}

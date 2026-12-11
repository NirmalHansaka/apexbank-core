package com.apexbank.payment.service;

import com.apexbank.payment.domain.PaymentOutboxEvent;
import com.apexbank.payment.domain.PaymentStatus;
import com.apexbank.payment.domain.PaymentTransaction;
import com.apexbank.payment.dto.PaymentRequest;
import com.apexbank.payment.dto.PaymentResponse;
import com.apexbank.payment.exception.PaymentNotFoundException;
import com.apexbank.payment.repository.PaymentOutboxEventRepository;
import com.apexbank.payment.repository.PaymentTransactionRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentService {

    private final PaymentTransactionRepository paymentTransactionRepository;
    private final PaymentOutboxEventRepository paymentOutboxEventRepository;
    private final ObjectMapper objectMapper;

    /**
     * Initiates an instant P2P transfer with idempotency protection and transactional outbox
     * persistence in the same database transaction (RPO = 0).
     */
    @Transactional
    public PaymentResponse initiatePayment(String idempotencyKey, PaymentRequest request) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("X-Idempotency-Key header must not be blank");
        }

        Optional<PaymentTransaction> existing = paymentTransactionRepository.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            log.info("Idempotent replay detected for key={}", idempotencyKey);
            return PaymentResponse.from(existing.get(), true);
        }

        if (request.senderAccountId().equals(request.receiverAccountId())) {
            throw new IllegalArgumentException("Sender and receiver accounts must be different");
        }

        PaymentTransaction transaction = PaymentTransaction.builder()
                .idempotencyKey(idempotencyKey)
                .senderAccountId(request.senderAccountId())
                .receiverAccountId(request.receiverAccountId())
                .amount(request.amount())
                .currency(request.currency().toUpperCase())
                .reference(request.reference())
                .status(PaymentStatus.COMPLETED)
                .build();

        PaymentTransaction savedTx = paymentTransactionRepository.save(transaction);

        PaymentOutboxEvent outboxEvent = PaymentOutboxEvent.builder()
                .aggregateType("PAYMENT_TRANSACTION")
                .aggregateId(savedTx.getId())
                .eventType("PAYMENT_COMPLETED")
                .payload(serializePayload(savedTx))
                .published(false)
                .build();

        paymentOutboxEventRepository.save(outboxEvent);

        return PaymentResponse.from(savedTx, false);
    }

    @Transactional(readOnly = true)
    public PaymentResponse getPayment(UUID transactionId) {
        PaymentTransaction tx = paymentTransactionRepository.findById(transactionId)
                .orElseThrow(() -> new PaymentNotFoundException(transactionId));
        return PaymentResponse.from(tx, false);
    }

    private String serializePayload(PaymentTransaction tx) {
        try {
            return objectMapper.writeValueAsString(Map.of(
                    "transactionId", tx.getId(),
                    "idempotencyKey", tx.getIdempotencyKey(),
                    "senderAccountId", tx.getSenderAccountId(),
                    "receiverAccountId", tx.getReceiverAccountId(),
                    "amount", tx.getAmount(),
                    "currency", tx.getCurrency(),
                    "status", tx.getStatus().name()
            ));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize payment outbox event payload", ex);
        }
    }
}

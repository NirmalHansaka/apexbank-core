package com.apexbank.payment.service;

import com.apexbank.payment.domain.PaymentOutboxEvent;
import com.apexbank.payment.domain.PaymentStatus;
import com.apexbank.payment.domain.PaymentTransaction;
import com.apexbank.payment.dto.PaymentRequest;
import com.apexbank.payment.dto.PaymentResponse;
import com.apexbank.payment.exception.PaymentNotFoundException;
import com.apexbank.payment.repository.PaymentOutboxEventRepository;
import com.apexbank.payment.repository.PaymentTransactionRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    @Mock
    private PaymentTransactionRepository paymentTransactionRepository;

    @Mock
    private PaymentOutboxEventRepository paymentOutboxEventRepository;

    private PaymentService paymentService;

    @BeforeEach
    void setUp() {
        paymentService = new PaymentService(
                paymentTransactionRepository,
                paymentOutboxEventRepository,
                new ObjectMapper()
        );
    }

    @Test
    void initiatePayment_createsTransactionAndOutboxEvent() {
        String idempotencyKey = "idem-key-001";
        PaymentRequest request = new PaymentRequest(
                "ACC-1001",
                "ACC-2002",
                new BigDecimal("1500.00"),
                "lkr",
                "Salary transfer"
        );
        UUID txId = UUID.randomUUID();

        when(paymentTransactionRepository.findByIdempotencyKey(idempotencyKey)).thenReturn(Optional.empty());
        when(paymentTransactionRepository.save(any(PaymentTransaction.class))).thenAnswer(invocation -> {
            PaymentTransaction tx = invocation.getArgument(0);
            tx.setId(txId);
            tx.setCreatedAt(Instant.now());
            return tx;
        });

        PaymentResponse response = paymentService.initiatePayment(idempotencyKey, request);

        assertThat(response.transactionId()).isEqualTo(txId);
        assertThat(response.idempotencyKey()).isEqualTo(idempotencyKey);
        assertThat(response.currency()).isEqualTo("LKR");
        assertThat(response.status()).isEqualTo(PaymentStatus.COMPLETED);
        assertThat(response.idempotentReplay()).isFalse();

        ArgumentCaptor<PaymentOutboxEvent> outboxCaptor = ArgumentCaptor.forClass(PaymentOutboxEvent.class);
        verify(paymentOutboxEventRepository).save(outboxCaptor.capture());
        PaymentOutboxEvent savedOutbox = outboxCaptor.getValue();
        assertThat(savedOutbox.getAggregateId()).isEqualTo(txId);
        assertThat(savedOutbox.getAggregateType()).isEqualTo("PAYMENT_TRANSACTION");
        assertThat(savedOutbox.getEventType()).isEqualTo("PAYMENT_COMPLETED");
        assertThat(savedOutbox.isPublished()).isFalse();
        assertThat(savedOutbox.getPayload()).contains("ACC-1001", "ACC-2002", "1500.00");
    }

    @Test
    void initiatePayment_duplicateIdempotencyKey_returnsReplayWithoutDuplicateWrite() {
        String idempotencyKey = "idem-key-dup";
        UUID existingId = UUID.randomUUID();
        PaymentTransaction existingTx = PaymentTransaction.builder()
                .id(existingId)
                .idempotencyKey(idempotencyKey)
                .senderAccountId("ACC-1001")
                .receiverAccountId("ACC-2002")
                .amount(new BigDecimal("250.00"))
                .currency("USD")
                .status(PaymentStatus.COMPLETED)
                .createdAt(Instant.now())
                .build();

        when(paymentTransactionRepository.findByIdempotencyKey(idempotencyKey))
                .thenReturn(Optional.of(existingTx));

        PaymentRequest request = new PaymentRequest(
                "ACC-1001",
                "ACC-2002",
                new BigDecimal("250.00"),
                "USD",
                "Retry"
        );

        PaymentResponse response = paymentService.initiatePayment(idempotencyKey, request);

        assertThat(response.transactionId()).isEqualTo(existingId);
        assertThat(response.idempotentReplay()).isTrue();
        verify(paymentTransactionRepository, never()).save(any());
        verify(paymentOutboxEventRepository, never()).save(any());
    }

    @Test
    void initiatePayment_sameSenderAndReceiver_throwsIllegalArgumentException() {
        String idempotencyKey = "idem-key-same";
        when(paymentTransactionRepository.findByIdempotencyKey(idempotencyKey)).thenReturn(Optional.empty());

        PaymentRequest request = new PaymentRequest(
                "ACC-1001",
                "ACC-1001",
                new BigDecimal("100.00"),
                "LKR",
                "Self transfer"
        );

        assertThatThrownBy(() -> paymentService.initiatePayment(idempotencyKey, request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("different");

        verify(paymentTransactionRepository, never()).save(any());
        verify(paymentOutboxEventRepository, never()).save(any());
    }

    @Test
    void getPayment_existingTransaction_returnsReceipt() {
        UUID txId = UUID.randomUUID();
        PaymentTransaction tx = PaymentTransaction.builder()
                .id(txId)
                .idempotencyKey("idem-get")
                .senderAccountId("ACC-1001")
                .receiverAccountId("ACC-2002")
                .amount(new BigDecimal("500.00"))
                .currency("LKR")
                .status(PaymentStatus.COMPLETED)
                .createdAt(Instant.now())
                .build();

        when(paymentTransactionRepository.findById(txId)).thenReturn(Optional.of(tx));

        PaymentResponse response = paymentService.getPayment(txId);

        assertThat(response.transactionId()).isEqualTo(txId);
        assertThat(response.status()).isEqualTo(PaymentStatus.COMPLETED);
        assertThat(response.idempotentReplay()).isFalse();
    }

    @Test
    void getPayment_nonExistentTransaction_throwsNotFoundException() {
        UUID txId = UUID.randomUUID();
        when(paymentTransactionRepository.findById(txId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> paymentService.getPayment(txId))
                .isInstanceOf(PaymentNotFoundException.class)
                .hasMessageContaining(txId.toString());
    }
}

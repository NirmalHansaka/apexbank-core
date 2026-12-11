package com.apexbank.payment.exception;

import java.util.UUID;

public class PaymentNotFoundException extends RuntimeException {

    public PaymentNotFoundException(UUID transactionId) {
        super("Payment transaction not found: " + transactionId);
    }
}

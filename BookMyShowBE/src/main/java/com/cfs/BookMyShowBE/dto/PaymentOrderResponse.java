package com.cfs.BookMyShowBE.dto;

import java.math.BigDecimal;

public record PaymentOrderResponse(
        Long bookingId,
        String razorpayOrderId,
        BigDecimal amount,
        long amountPaise,
        String currency,
        String razorpayKeyId,
        String expiresAt
) {
    public PaymentOrderResponse(Long bookingId, String razorpayOrderId, BigDecimal amount,
                                long amountPaise, String currency, String razorpayKeyId) {
        this(bookingId, razorpayOrderId, amount, amountPaise, currency, razorpayKeyId, null);
    }
}

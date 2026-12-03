package com.cfs.BookMyShowBE.service;

import com.razorpay.Order;
import com.razorpay.RazorpayClient;
import com.razorpay.RazorpayException;
import com.razorpay.Refund;
import com.razorpay.Utils;
import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;

@Service
public class RazorpayService {

    private static final Logger log = LoggerFactory.getLogger(RazorpayService.class);
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private final RazorpayClient razorpayClient;
    private final Environment env;

    @Value("${razorpay.key.id}")
    private String keyId;

    @Value("${razorpay.key.secret}")
    private String keySecret;

    @Value("${razorpay.webhook.secret}")
    private String webhookSecret;

    @Value("${razorpay.currency:INR}")
    private String currency;

    public RazorpayService(RazorpayClient razorpayClient, Environment env) {
        this.razorpayClient = razorpayClient;
        this.env = env;
    }

    private boolean isDevProfile() {
        return env != null && env.acceptsProfiles(Profiles.of("dev"));
    }

    public String getKeyId() {
        return keyId;
    }

    public String getCurrency() {
        return currency;
    }

    /**
     * Creates a Razorpay order with server-calculated amount converted to paise.
     * Uses BigDecimal throughout and longValueExact() to prevent any precision loss.
     */
    public String createOrder(BigDecimal amountInRupees, String receipt) throws RazorpayException {
        long amountInPaise = amountInRupees.multiply(HUNDRED)
                .setScale(0, RoundingMode.UNNECESSARY)
                .longValueExact();

        JSONObject orderRequest = new JSONObject();
        orderRequest.put("amount", amountInPaise);
        orderRequest.put("currency", currency);
        orderRequest.put("receipt", receipt);
        orderRequest.put("payment_capture", 1);

        try {
            Order order = razorpayClient.orders.create(orderRequest);
            return order.get("id");
        } catch (RazorpayException e) {
            if (isDevProfile() && isMockMode(e)) {
                String mockOrderId = "order_mock_" + System.currentTimeMillis();
                log.warn("Generated mock Razorpay order ID '{}' because dev profile with dummy credentials is active: {}",
                        mockOrderId, e.getMessage());
                return mockOrderId;
            }
            throw e;
        }
    }

    private boolean isMockMode(RazorpayException e) {
        if (keyId != null && (keyId.contains("dummy") || keyId.contains("placeholder") || keyId.contains("MockKeyId"))) {
            return true;
        }
        if (keySecret != null && (keySecret.contains("dummy") || keySecret.contains("placeholder"))) {
            return true;
        }
        String msg = (e != null && e.getMessage() != null) ? e.getMessage().toLowerCase() : "";
        return msg.contains("authentication failed") && (keyId != null && keyId.startsWith("rzp_test_dev"));
    }

    /**
     * Verifies Razorpay checkout payment signature using HMAC-SHA256.
     */
    public boolean verifyPaymentSignature(String razorpayOrderId, String razorpayPaymentId, String razorpaySignature) {
        if (isDevProfile() && "sig_mock_dev".equals(razorpaySignature)) {
            log.info("Development simulated payment signature accepted for order {}", razorpayOrderId);
            return true;
        }
        try {
            JSONObject attributes = new JSONObject();
            attributes.put("razorpay_order_id", razorpayOrderId);
            attributes.put("razorpay_payment_id", razorpayPaymentId);
            attributes.put("razorpay_signature", razorpaySignature);
            return Utils.verifyPaymentSignature(attributes, keySecret);
        } catch (RazorpayException e) {
            log.error("Payment signature verification failed: {}", e.getMessage());
            return false;
        }
    }

    /**
     * Verifies webhook X-Razorpay-Signature against raw request payload.
     */
    public boolean verifyWebhookSignature(String rawPayload, String signature) {
        if (signature == null || signature.isBlank()) {
            return false;
        }
        try {
            return Utils.verifyWebhookSignature(rawPayload, signature, webhookSecret);
        } catch (RazorpayException e) {
            log.error("Webhook signature verification failed: {}", e.getMessage());
            return false;
        }
    }

    /**
     * Issues a refund for a paid transaction via Razorpay.
     * Uses BigDecimal and longValueExact() for exact paise conversion without floating point math.
     */
    public Refund refundPayment(String paymentId, BigDecimal amountInRupees) throws RazorpayException {
        if (isDevProfile() && paymentId != null && (paymentId.startsWith("pay_mock_") || paymentId.startsWith("pay_test_"))) {
            log.info("Mock payment {} refund simulated successfully in dev profile.", paymentId);
            return null;
        }
        long amountInPaise = amountInRupees.multiply(HUNDRED)
                .setScale(0, RoundingMode.UNNECESSARY)
                .longValueExact();

        JSONObject refundRequest = new JSONObject();
        refundRequest.put("amount", amountInPaise);

        return razorpayClient.payments.refund(paymentId, refundRequest);
    }

    /**
     * Fetches payment details from Razorpay to verify amount and currency.
     */
    public com.razorpay.Payment fetchPayment(String paymentId) throws RazorpayException {
        if (isDevProfile() && paymentId != null && paymentId.startsWith("pay_mock_")) {
            return null;
        }
        return razorpayClient.payments.fetch(paymentId);
    }
}

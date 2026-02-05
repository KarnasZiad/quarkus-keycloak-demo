package org.acme.payment.profile;

public record UserProfile(
        String userId,
        PaymentPreferences paymentPreferences,
        OrderRules orderRules,
        History history
) {
    public record PaymentPreferences(String method, String currency) {
    }

    public record OrderRules(int maxAmount, boolean blocked) {
    }

    public record History(int ordersCount, int failedPayments) {
    }
}

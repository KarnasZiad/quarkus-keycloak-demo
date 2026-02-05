package org.acme.payment.profile;

public record ProfileEvent(
        String userId,
        String event,
        Integer amount
) {
}

package org.acme.order.profile;

public record ProfileEvent(
        String userId,
        String event,
        Integer amount
) {
}

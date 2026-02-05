package org.acme.profile;

public record ProfileEvent(
        String userId,
        String event,
        Integer amount
) {
}

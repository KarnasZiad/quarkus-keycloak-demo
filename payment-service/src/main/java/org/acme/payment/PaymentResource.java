package org.acme.payment;

import io.quarkus.oidc.client.OidcClient;
import io.quarkus.oidc.client.Tokens;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.acme.payment.profile.ProfileClient;
import org.acme.payment.profile.ProfileEvent;
import org.acme.payment.profile.UserProfile;
import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.jboss.logging.Logger;

@Path("/pay")
public class PaymentResource {

    private static final Logger LOG = Logger.getLogger(PaymentResource.class);

    @Inject
    SecurityIdentity identity;

    @Inject
    @RestClient
    ProfileClient profileClient;

    @Inject
    OidcClient oidcClient;

    @GET
    @RolesAllowed("PAYMENT_CALL")
    @Produces(MediaType.TEXT_PLAIN)
    public Response pay(@HeaderParam("Authorization") String authorization,
                        @HeaderParam("X-User-Id") String userId,
                        @QueryParam("fail") boolean fail) {
        if (identity == null) {
            LOG.warn("/pay called but SecurityIdentity was null");
        } else {
            LOG.infof(
                    "/pay called by principal=%s, anonymous=%s, roles=%s",
                    identity.getPrincipal() != null ? identity.getPrincipal().getName() : "<null>",
                    identity.isAnonymous(),
                    identity.getRoles());
        }

        UserProfile profile;
        if (userId != null && !userId.isBlank()) {
            // called by another service; use service-to-service token to access the profile by userId
            Tokens serviceTokens = oidcClient.getTokens().await().indefinitely();
            profile = profileClient.byUserId("Bearer " + serviceTokens.getAccessToken(), userId);
        } else {
            // direct user call; propagate user token
            profile = profileClient.me(authorization);
        }
        if (profile.history() != null && profile.history().failedPayments() >= 3) {
            return Response.status(403).entity("Payment blocked by profile history (failedPayments >= 3)").build();
        }

        if (fail) {
            Tokens serviceTokens = oidcClient.getTokens().await().indefinitely();
            profileClient.applyEvent(
                    "Bearer " + serviceTokens.getAccessToken(),
                    new ProfileEvent(profile.userId(), "PAYMENT_FAILED", null));
            return Response.status(402).entity("Payment failed (demo); event PAYMENT_FAILED recorded").build();
        }

        return Response.ok("Payment OK").build();
    }
}

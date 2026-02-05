package org.acme.order;

import jakarta.annotation.security.RolesAllowed;
import io.quarkus.oidc.client.OidcClient;
import io.quarkus.oidc.client.Tokens;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.acme.order.profile.ProfileClient;
import org.acme.order.profile.ProfileEvent;
import org.acme.order.profile.UserProfile;
import org.jboss.logging.Logger;

@Path("/orders")
public class OrderResource {

    private static final Logger LOG = Logger.getLogger(OrderResource.class);

    @Inject
    @RestClient
    PaymentClient paymentClient;

    @Inject
    OidcClient oidcClient;

    @Inject
    SecurityIdentity identity;

    @Inject
    @RestClient
    ProfileClient profileClient;

    @GET
    @Path("/pay")
    @Produces(MediaType.TEXT_PLAIN)
    @RolesAllowed("ORDER_CALL")
    public Response pay() {
        LOG.infof(
                "/orders/pay called by principal=%s, anonymous=%s, roles=%s",
                identity != null && identity.getPrincipal() != null ? identity.getPrincipal().getName() : "<null>",
                identity == null || identity.isAnonymous(),
                identity != null ? identity.getRoles() : "<null>");
        Tokens tokens = oidcClient.getTokens().await().indefinitely();
        String userId = identity != null && identity.getPrincipal() != null ? identity.getPrincipal().getName() : null;

        try (Response downstream = paymentClient.pay("Bearer " + tokens.getAccessToken(), userId, false)) {
            return forwardTextResponse(downstream);
        } catch (WebApplicationException ex) {
            return forwardTextException(ex);
        } catch (Exception ex) {
            LOG.warnf(ex, "payment-service call failed (transport/client error)");
            return Response.status(502).type(MediaType.TEXT_PLAIN).entity("payment-service unavailable").build();
        }
    }

    @GET
    @Path("/pay-fail")
    @Produces(MediaType.TEXT_PLAIN)
    @RolesAllowed("ORDER_CALL")
    public Response payFail() {
        Tokens tokens = oidcClient.getTokens().await().indefinitely();
        String userId = identity != null && identity.getPrincipal() != null ? identity.getPrincipal().getName() : null;

        try (Response downstream = paymentClient.pay("Bearer " + tokens.getAccessToken(), userId, true)) {
            return forwardTextResponse(downstream);
        } catch (WebApplicationException ex) {
            return forwardTextException(ex);
        } catch (Exception ex) {
            LOG.warnf(ex, "payment-service call failed (transport/client error)");
            return Response.status(502).type(MediaType.TEXT_PLAIN).entity("payment-service unavailable").build();
        }
    }

    private static Response forwardTextResponse(Response downstream) {
        if (downstream == null) {
            return Response.status(502).type(MediaType.TEXT_PLAIN).entity("payment-service unavailable").build();
        }
        String body = downstream.hasEntity() ? downstream.readEntity(String.class) : "";
        return Response.status(downstream.getStatus()).type(MediaType.TEXT_PLAIN).entity(body).build();
    }

    private Response forwardTextException(WebApplicationException ex) {
        Response downstream = ex != null ? ex.getResponse() : null;
        int status = downstream != null ? downstream.getStatus() : 502;
        String body = "";
        try {
            body = downstream != null && downstream.hasEntity() ? downstream.readEntity(String.class) : "";
        } catch (Exception readEx) {
            LOG.debugf(readEx, "Could not read payment-service error body");
        } finally {
            try {
                if (downstream != null) {
                    downstream.close();
                }
            } catch (Exception closeEx) {
                LOG.debugf(closeEx, "Could not close payment-service error response");
            }
        }

        LOG.warnf("payment-service call failed with status=%s", status);
        return Response.status(status).type(MediaType.TEXT_PLAIN).entity(body).build();
    }

    @GET
    @Path("/profile")
    @Produces(MediaType.APPLICATION_JSON)
    @RolesAllowed({"ORDER_VIEW", "ORDER_CALL"})
    public UserProfile myProfile(@HeaderParam("Authorization") String authorization) {
        return profileClient.me(authorization);
    }

    @GET
    @Path("/create-check")
    @Produces(MediaType.TEXT_PLAIN)
    @RolesAllowed({"ORDER_VIEW", "ORDER_CALL"})
    public Response canCreateOrder(@HeaderParam("Authorization") String authorization,
                                   @QueryParam("amount") int amount) {
        UserProfile profile = profileClient.me(authorization);
        if (profile.orderRules() != null && profile.orderRules().blocked()) {
            return Response.status(403).entity("Order blocked by profile rules").build();
        }
        if (profile.orderRules() != null && amount > profile.orderRules().maxAmount()) {
            return Response.status(403).entity("Order amount exceeds maxAmount=" + profile.orderRules().maxAmount()).build();
        }

        // emit an event to profile-service using a service token (client_credentials)
        Tokens serviceTokens = oidcClient.getTokens().await().indefinitely();
        profileClient.applyEvent(
                "Bearer " + serviceTokens.getAccessToken(),
                new ProfileEvent(profile.userId(), "ORDER_CREATED", amount));

        return Response.ok("Order allowed; event ORDER_CREATED recorded").build();
    }
}

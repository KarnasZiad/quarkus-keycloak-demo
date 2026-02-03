package org.acme.order;

import jakarta.annotation.security.RolesAllowed;
import io.quarkus.oidc.client.OidcClient;
import io.quarkus.oidc.client.Tokens;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.rest.client.inject.RestClient;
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

    @GET
    @Path("/pay")
    @Produces(MediaType.TEXT_PLAIN)
    @RolesAllowed("ORDER_CALL")
    public String pay() {
        LOG.infof(
                "/orders/pay called by principal=%s, anonymous=%s, roles=%s",
                identity != null && identity.getPrincipal() != null ? identity.getPrincipal().getName() : "<null>",
                identity == null || identity.isAnonymous(),
                identity != null ? identity.getRoles() : "<null>");
        Tokens tokens = oidcClient.getTokens().await().indefinitely();
        try {
            return paymentClient.pay("Bearer " + tokens.getAccessToken());
        } catch (WebApplicationException ex) {
            LOG.warnf("payment-service call failed with status=%s", ex.getResponse() != null ? ex.getResponse().getStatus() : "<null>");
            throw ex;
        }
    }
}

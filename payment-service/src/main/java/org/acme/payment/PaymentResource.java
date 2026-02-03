package org.acme.payment;

import io.quarkus.security.identity.SecurityIdentity;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import org.jboss.logging.Logger;

@Path("/pay")
public class PaymentResource {

    private static final Logger LOG = Logger.getLogger(PaymentResource.class);

    @Inject
    SecurityIdentity identity;

    @GET
    @RolesAllowed("PAYMENT_CALL")
    public String pay() {
        if (identity == null) {
            LOG.warn("/pay called but SecurityIdentity was null");
        } else {
            LOG.infof(
                    "/pay called by principal=%s, anonymous=%s, roles=%s",
                    identity.getPrincipal() != null ? identity.getPrincipal().getName() : "<null>",
                    identity.isAnonymous(),
                    identity.getRoles());
        }
        return "Payment OK";
    }
}

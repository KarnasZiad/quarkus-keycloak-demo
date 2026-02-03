package org.acme.order;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

@Path("/pay")
@RegisterRestClient(configKey = "payment")
public interface PaymentClient {

    @GET
    @Produces(MediaType.TEXT_PLAIN)
    String pay(@HeaderParam("Authorization") String authorization);
}

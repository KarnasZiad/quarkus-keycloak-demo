package org.acme.payment.profile;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

@Path("/profiles")
@RegisterRestClient(configKey = "profile")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public interface ProfileClient {

    @GET
    @Path("/me")
    UserProfile me(@HeaderParam("Authorization") String authorization);

    @GET
    @Path("/{userId}")
    UserProfile byUserId(@HeaderParam("Authorization") String authorization,
                         @PathParam("userId") String userId);

    @POST
    @Path("/events")
    UserProfile applyEvent(@HeaderParam("Authorization") String authorization, ProfileEvent event);
}

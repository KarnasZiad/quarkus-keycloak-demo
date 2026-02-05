package org.acme.profile;

import io.quarkus.security.identity.SecurityIdentity;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

@Path("/profiles")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class ProfileResource {

    @Inject
    SecurityIdentity identity;

    @Inject
    ProfileRepository repository;

    @GET
    @Path("/me")
    public UserProfile me() {
        // principal is sub (configured via quarkus.oidc.token.principal-claim=sub)
        String userId = identity.getPrincipal().getName();
        return repository.getOrCreateByUserId(userId);
    }

    @GET
    @Path("/{userId}")
    @RolesAllowed("PROFILE_WRITE")
    public UserProfile byUserId(@PathParam("userId") String userId) {
        return repository.getOrCreateByUserId(userId);
    }

    @POST
    @Path("/events")
    @RolesAllowed("PROFILE_WRITE")
    public UserProfile applyEvent(ProfileEvent event) {
        if (event == null || event.userId() == null || event.userId().isBlank()) {
            throw new IllegalArgumentException("Missing userId in event payload");
        }

        repository.applyEvent(event.userId(), event);
        return repository.getOrCreateByUserId(event.userId());
    }
}

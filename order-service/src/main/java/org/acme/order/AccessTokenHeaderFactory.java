package org.acme.order;

import io.quarkus.oidc.AccessTokenCredential;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.core.MultivaluedMap;
import org.eclipse.microprofile.rest.client.ext.ClientHeadersFactory;

@ApplicationScoped
public class AccessTokenHeaderFactory implements ClientHeadersFactory {

    @Inject
    SecurityIdentity identity;

    @Override
    public MultivaluedMap<String, String> update(MultivaluedMap<String, String> incomingHeaders,
                                                 MultivaluedMap<String, String> outgoingHeaders) {
        String auth = null;
        if (incomingHeaders != null) {
            auth = incomingHeaders.getFirst("Authorization");
        }

        if (auth == null && identity != null) {
            AccessTokenCredential credential = identity.getCredential(AccessTokenCredential.class);
            if (credential != null) {
                auth = "Bearer " + credential.getToken();
            }
        }

        if (auth != null) {
            outgoingHeaders.putSingle("Authorization", auth);
        }

        return outgoingHeaders;
    }
}

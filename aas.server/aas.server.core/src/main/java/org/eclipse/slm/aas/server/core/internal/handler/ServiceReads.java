package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.Environment;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEnvironment;
import org.eclipse.slm.aas.core.description.ServiceDescription;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.internal.description.ServedProfiles;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.error.NotFoundException;
import org.eclipse.slm.aas.server.core.error.NotImplementedException;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.internal.json.AasServerJson;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.SubmodelFilter;
import org.eclipse.slm.aas.server.core.internal.routing.SubmodelLister;
import org.eclipse.slm.aas.server.core.internal.routing.SubmodelResolver;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** {@code GET /description} and {@code GET /serialization}. */
public final class ServiceReads {

    private final AasEndpoint endpoint;
    private final SubmodelResolver resolver;
    private final SubmodelLister lister;
    private final AasServerJson json = AasServerJson.shared();

    public ServiceReads(AasEndpoint endpoint, SubmodelResolver resolver, SubmodelLister lister) {
        this.endpoint = endpoint;
        this.resolver = resolver;
        this.lister = lister;
    }

    public AasResponse description() {
        var description = new ServiceDescription(ServedProfiles.uris(endpoint));
        return AasResponse.json(200, json.write(description, ServiceDescription.class));
    }

    /**
     * The JSON environment of the requested submodels. Phase 2 serves {@code application/json} only (XML and AASX
     * answer 501) and has no shells and concept descriptions: any {@code aasIds} is not found, and
     * {@code includeConceptDescriptions} adds nothing. Without ids, all listable submodels are included (all pages of all providers).
     */
    public AasResponse serialization(Map<String, List<String>> query, List<String> accept, RequestContext ctx) {
        if (!acceptsJson(accept)) {
            throw new NotImplementedException("Serialization formats other than application/json are not"
                    + " implemented by this server; requested: " + String.join(", ", accept));
        }
        var include = query.getOrDefault("includeConceptDescriptions", List.of("true"));
        if (include.size() != 1 || !(include.getFirst().equals("true") || include.getFirst().equals("false"))) {
            throw new BadRequestException("includeConceptDescriptions must be true or false");
        }
        var aasIds = decodeAll(query.getOrDefault("aasIds", List.of()), "aasIds");
        if (!aasIds.isEmpty()) {
            throw new NotFoundException("Asset Administration Shell '" + aasIds.getFirst() + "' not found");
        }
        var submodelIds = decodeAll(query.getOrDefault("submodelIds", List.of()), "submodelIds");
        var submodels = new ArrayList<Submodel>();
        if (submodelIds.isEmpty()) {
            submodels.addAll(allSubmodels(ctx));
        } else {
            for (var id : submodelIds) {
                submodels.add(resolver.submodel(id, ctx)
                        .orElseThrow(() -> new NotFoundException("Submodel '" + id + "' not found")));
            }
        }
        Environment environment = new DefaultEnvironment.Builder().submodels(submodels).build();
        return AasResponse.json(200, json.write(environment, Environment.class));
    }

    /**
     * Every listable submodel of every provider. A provider may page even if no limit is given, so this follows the
     * cursors until there is none; a cursor that comes back means a provider that never ends.
     */
    private List<Submodel> allSubmodels(RequestContext ctx) {
        var all = new ArrayList<Submodel>();
        var seen = new HashSet<String>();
        var request = PageRequest.unpaged();
        while (true) {
            var page = lister.list(SubmodelFilter.none(), request, ctx);
            all.addAll(page.items());
            if (page.nextCursor().isEmpty()) {
                return all;
            }
            var cursor = page.nextCursor().get();
            if (!seen.add(cursor)) {
                throw new IllegalStateException("A submodel provider returned the cursor '" + cursor
                        + "' twice while listing all submodels");
            }
            request = new PageRequest(null, cursor);
        }
    }

    private static boolean acceptsJson(List<String> accept) {
        if (accept.isEmpty()) {
            return true;
        }
        for (var header : accept) {
            for (var range : header.split(",")) {
                var type = range.split(";")[0].trim().toLowerCase(Locale.ROOT);
                if (type.equals("application/json") || type.equals("*/*") || type.equals("application/*")
                        || type.isEmpty()) {
                    return true;
                }
            }
        }
        return false;
    }

    private static List<String> decodeAll(List<String> encoded, String name) {
        var decoded = new ArrayList<String>();
        for (var value : encoded) {
            try {
                decoded.add(IdEncoder.decodeStrict(value));
            } catch (IllegalArgumentException e) {
                throw new BadRequestException("Invalid " + name + " value '" + value + "': not Base64URL-encoded UTF-8 text", e);
            }
        }
        return decoded;
    }
}

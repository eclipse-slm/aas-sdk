package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.Environment;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEnvironment;
import org.eclipse.slm.aas.core.description.ServiceDescription;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.internal.description.ServedProfiles;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.error.NotFoundException;
import org.eclipse.slm.aas.server.core.error.NotImplementedException;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.internal.json.AasServerJson;
import org.eclipse.slm.aas.server.core.internal.routing.ConceptDescriptionLister;
import org.eclipse.slm.aas.server.core.internal.routing.ShellLister;
import org.eclipse.slm.aas.server.core.provider.ConceptDescriptionFilter;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.ShellFilter;
import org.eclipse.slm.aas.server.core.provider.SubmodelFilter;
import org.eclipse.slm.aas.server.core.internal.routing.SubmodelLister;
import org.eclipse.slm.aas.server.core.internal.routing.SubmodelResolver;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/** {@code GET /description} and {@code GET /serialization}. */
public final class ServiceReads {

    private final AasEndpoint endpoint;
    private final ShellReads shells;
    private final ShellLister shellLister;
    private final SubmodelResolver resolver;
    private final SubmodelLister lister;
    private final ConceptDescriptionLister conceptDescriptionLister;
    private final AasServerJson json = AasServerJson.shared();

    public ServiceReads(AasEndpoint endpoint, ShellReads shells, ShellLister shellLister, SubmodelResolver resolver,
                        SubmodelLister lister, ConceptDescriptionLister conceptDescriptionLister) {
        this.endpoint = endpoint;
        this.shells = shells;
        this.shellLister = shellLister;
        this.resolver = resolver;
        this.lister = lister;
        this.conceptDescriptionLister = conceptDescriptionLister;
    }

    public AasResponse description() {
        var description = new ServiceDescription(ServedProfiles.uris(endpoint));
        return AasResponse.json(200, json.write(description, ServiceDescription.class));
    }

    /**
     * The JSON environment of the requested shells and submodels ({@code application/json} only; XML and AASX answer
     * 501).
     *
     * <ul>
     *   <li>Without {@code aasIds} and {@code submodelIds}: every listable shell and submodel (all pages of all
     *   providers).</li>
     *   <li>Otherwise exactly the requested shells and submodels, each once however often its id is repeated; an
     *   unknown id is a 404 (a deliberate deviation: the specification lists 200, 400, 401, 403 and 500 only). A shell does not bring its
     *   submodels along: they are included if their ids are requested too.</li>
     *   <li>{@code includeConceptDescriptions} (default {@code true}): every listable concept description.</li>
     * </ul>
     *
     * Without the AAS Repository ({@code shellRepository(false)}) the only shell of the environment is the AAS
     * Service shell of the request: it is the only one listed, and any other {@code aasIds} value is a 404. Submodels
     * and concept descriptions are unaffected.
     *
     * Shells carry their merged submodel references, as in {@code GET /shells/{id}}: a failing
     * {@code submodelIdsOf} fails requests for given ids and follows the list error policy for everything.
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
        var submodelIds = decodeAll(query.getOrDefault("submodelIds", List.of()), "submodelIds");
        var everything = aasIds.isEmpty() && submodelIds.isEmpty();
        // Without the AAS Repository only the AAS Service shell of this request is visible: no other shell is listed
        // or answered, so /resources/A/serialization does not expose the shell of resource B.
        var serviceShellOnly = !endpoint.servesShellRepository();
        var serviceShellId = serviceShellOnly ? endpoint.aasServiceShellId(ctx).orElse(null) : null;
        var environmentShells = new ArrayList<AssetAdministrationShell>();
        var submodels = new ArrayList<Submodel>();
        if (everything) {
            if (!serviceShellOnly) {
                all(request -> shellLister.list(ShellFilter.none(), request, ctx), "shell").forEach(shell ->
                        environmentShells.add(shells.listedView(shell, ctx)));
            } else if (serviceShellId != null) {
                try {
                    environmentShells.add(shells.listedView(shells.shell(serviceShellId, ctx), ctx));
                } catch (NotFoundException e) {
                    // the shell of this request does not exist: the environment has no shell
                }
            }
            submodels.addAll(all(request -> lister.list(SubmodelFilter.none(), request, ctx), "submodel"));
        } else {
            for (var id : new LinkedHashSet<>(aasIds)) {
                if (serviceShellOnly && !id.equals(serviceShellId)) {
                    throw new NotFoundException("Asset Administration Shell '" + id + "' not found");
                }
                environmentShells.add(shells.view(shells.shell(id, ctx), ctx));
            }
            for (var id : new LinkedHashSet<>(submodelIds)) {
                submodels.add(resolver.submodel(id, ctx)
                        .orElseThrow(() -> new NotFoundException("Submodel '" + id + "' not found")));
            }
        }
        var conceptDescriptions = include.getFirst().equals("true")
                ? all(request -> conceptDescriptionLister.list(ConceptDescriptionFilter.none(), request, ctx),
                        "concept description")
                : List.<ConceptDescription>of();
        Environment environment = new DefaultEnvironment.Builder().assetAdministrationShells(environmentShells)
                .submodels(submodels).conceptDescriptions(conceptDescriptions).build();
        return AasResponse.json(200, json.write(environment, Environment.class));
    }

    /**
     * Every listable item of every provider of one kind. A provider may page even if no limit is given, so this
     * follows the cursors until there is none; a cursor that comes back means a provider that never ends.
     */
    private static <T> List<T> all(Function<PageRequest, Page<T>> list, String kind) {
        var all = new ArrayList<T>();
        var seen = new HashSet<String>();
        var request = PageRequest.unpaged();
        while (true) {
            var page = list.apply(request);
            all.addAll(page.items());
            if (page.nextCursor().isEmpty()) {
                return all;
            }
            var cursor = page.nextCursor().get();
            if (!seen.add(cursor)) {
                throw new IllegalStateException("A " + kind + " provider returned the cursor '" + cursor
                        + "' twice while listing everything");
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

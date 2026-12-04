package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.Blob;
import org.eclipse.digitaltwin.aas4j.v3.model.Capability;
import org.eclipse.digitaltwin.aas4j.v3.model.File;
import org.eclipse.digitaltwin.aas4j.v3.model.Operation;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.modifier.Modifiers;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.core.valueonly.ValueNode;
import org.eclipse.slm.aas.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.core.valueonly.ValueOnlyMapper;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.error.MethodNotAllowedException;
import org.eclipse.slm.aas.server.core.error.NotFoundException;
import org.eclipse.slm.aas.server.core.error.NotImplementedException;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.internal.json.AasServerJson;
import org.eclipse.slm.aas.server.core.internal.model.IdShortPaths;
import org.eclipse.slm.aas.server.core.internal.model.References;
import org.eclipse.slm.aas.server.core.internal.model.Views;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.SubmodelFilter;
import org.eclipse.slm.aas.server.core.internal.routing.ModifierRules;
import org.eclipse.slm.aas.server.core.internal.routing.OffsetCursor;
import org.eclipse.slm.aas.server.core.internal.routing.Representation;
import org.eclipse.slm.aas.server.core.internal.routing.Route;
import org.eclipse.slm.aas.server.core.internal.routing.RouteKind;
import org.eclipse.slm.aas.server.core.internal.routing.SubmodelLister;
import org.eclipse.slm.aas.server.core.internal.routing.SubmodelResolver;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The GETs of the Submodel Repository read profile.
 *
 * <p>Parameters. {@code level}, {@code extent}, {@code limit}, {@code cursor}, {@code semanticId} and
 * {@code idShort} are read and validated. V3.2 parameters that name features this server does not have answer 501
 * instead of being silently ignored, so that a client does not mistake an unfiltered answer for a filtered one:
 * {@code date} (submodel history) on {@code GET /submodels/{id}} and {@code $value}, {@code createdFrom} and
 * {@code updatedFrom} on {@code GET /submodels} and its {@code $metadata}, {@code $value}, {@code $reference} and
 * {@code $path} variants. On V3.0 and V3.1 these are not defined and, like every other unknown parameter, ignored.
 */
public final class SubmodelReads {

    private final ApiVersion apiVersion;
    private final SubmodelResolver resolver;
    private final SubmodelLister lister;
    private final ValueOnlyMapper valueOnly;
    private final AasServerJson json = AasServerJson.shared();

    public SubmodelReads(ApiVersion apiVersion, SubmodelResolver resolver, SubmodelLister lister) {
        this.apiVersion = apiVersion;
        this.resolver = resolver;
        this.lister = lister;
        this.valueOnly = ValueOnlyMapper.forVersion(apiVersion);
    }

    public AasResponse read(Route route, Map<String, List<String>> query, RequestContext ctx) {
        var modifiers = ModifierRules.parse(route, query, "GET");
        if (apiVersion.isAtLeast(ApiVersion.V3_2) && route.kind() == RouteKind.SUBMODEL
                && (route.representation() == Representation.NORMAL || route.representation() == Representation.VALUE)
                && query.containsKey("date")) {
            throw new NotImplementedException("The 'date' parameter (submodel history) is not implemented by this"
                    + " server");
        }
        if (apiVersion.isAtLeast(ApiVersion.V3_2) && route.kind() == RouteKind.SUBMODELS) {
            for (var parameter : List.of("createdFrom", "updatedFrom")) {
                if (query.containsKey(parameter)) {
                    throw new NotImplementedException("The '" + parameter + "' parameter (change tracking) is not"
                            + " implemented by this server");
                }
            }
        }
        return switch (route.kind()) {
            case SUBMODELS -> submodels(route.representation(), modifiers, query, ctx);
            case SUBMODEL -> submodel(route.submodelId(), route.representation(), modifiers, ctx);
            case ELEMENTS -> elements(route.submodelId(), route.representation(), modifiers, query, ctx);
            case ELEMENT -> element(route.submodelId(), route.idShortPath(), route.representation(), modifiers, ctx);
            case ATTACHMENT -> attachment(route.submodelId(), route.idShortPath(), ctx);
            default -> throw new IllegalStateException("Not a submodel read route: " + route);
        };
    }

    private AasResponse submodels(Representation representation, Modifiers modifiers,
                                  Map<String, List<String>> query, RequestContext ctx) {
        var page = lister.list(filter(query), pageRequest(query), ctx);
        var items = page.items();
        var level = modifiers.level();
        var extent = modifiers.extent();
        byte[] body = switch (representation) {
            case NORMAL -> json.writePage(items.stream().map(s -> Views.withModifiers(s, level, extent)).toList(),
                    page.nextCursor(), Submodel.class);
            case METADATA -> json.writePage(items.stream().map(Views::metadata).toList(), page.nextCursor(),
                    Submodel.class);
            case VALUE -> json.writeValuePage(ValueOnly.of(new ValueNode.ListValue(items.stream()
                            .map(s -> valueOnly.toValueOnly(Views.withModifiers(s, level, extent)).root())
                            .toList())), page.nextCursor());
            case REFERENCE -> json.writePage(items.stream().map(s -> References.ofSubmodel(s.getId())).toList(),
                    page.nextCursor(), Reference.class);
            case PATH -> json.writePage(items.stream().flatMap(s -> IdShortPaths.of(s, level).stream()).toList(),
                    page.nextCursor(), String.class);
        };
        return AasResponse.json(200, body);
    }

    private AasResponse submodel(String id, Representation representation, Modifiers modifiers,
                                 RequestContext ctx) {
        var submodel = resolver.submodel(id, ctx).orElseThrow(() -> submodelNotFound(id));
        var level = modifiers.level();
        byte[] body = switch (representation) {
            case NORMAL -> json.write(Views.withModifiers(submodel, level, modifiers.extent()), Submodel.class);
            case METADATA -> json.write(Views.metadata(submodel), Submodel.class);
            case VALUE -> json.writeValue(valueOnly.toValueOnly(Views.withModifiers(submodel, level,
                    modifiers.extent())));
            case REFERENCE -> json.write(References.ofSubmodel(id), Reference.class);
            case PATH -> json.writeList(IdShortPaths.of(submodel, level), String.class);
        };
        return AasResponse.json(200, body);
    }

    private AasResponse elements(String id, Representation representation, Modifiers modifiers,
                                 Map<String, List<String>> query, RequestContext ctx) {
        var submodel = resolver.submodel(id, ctx).orElseThrow(() -> submodelNotFound(id));
        var all = submodel.getSubmodelElements() == null ? List.<SubmodelElement>of()
                : submodel.getSubmodelElements().stream().filter(java.util.Objects::nonNull).toList();
        var request = pageRequest(query);
        var start = request.cursor() == null ? 0 : OffsetCursor.decode(request.cursor());
        if (start > all.size()) {
            throw new BadRequestException("Invalid cursor '" + request.cursor() + "'");
        }
        var end = request.limit() == null ? all.size() : (int) Math.min(all.size(), (long) start + request.limit());
        var slice = all.subList(start, end);
        Optional<String> next = end < all.size() ? Optional.of(OffsetCursor.encode(end)) : Optional.empty();
        var level = modifiers.level();
        var extent = modifiers.extent();
        byte[] body = switch (representation) {
            case NORMAL -> json.writePage(slice.stream().map(e -> Views.topLevel(e, level, extent)).toList(),
                    next, SubmodelElement.class);
            case METADATA -> json.writePage(slice.stream().map(Views::metadata).toList(), next,
                    SubmodelElement.class);
            case VALUE -> json.writeValuePage(valueOnly.toValueOnly(slice.stream()
                    .map(e -> Views.topLevel(e, level, extent)).toList()), next);
            case REFERENCE -> json.writePage(slice.stream().filter(e -> e.getIdShort() != null)
                    .map(e -> References.ofElement(id, topLevel(e), List.of(e))).toList(), next, Reference.class);
            case PATH -> json.writePage(slice.stream().filter(e -> IdShortPath.isPathSafeIdShort(e.getIdShort()))
                    .flatMap(e -> IdShortPaths.ofTopLevel(e, level).stream()).toList(), next, String.class);
        };
        return AasResponse.json(200, body);
    }

    private AasResponse element(String id, IdShortPath path, Representation representation, Modifiers modifiers,
                                RequestContext ctx) {
        if (representation == Representation.REFERENCE) {
            var submodel = resolver.submodel(id, ctx).orElseThrow(() -> submodelNotFound(id));
            var chain = path.resolve(submodel).orElseThrow(() -> elementNotFound(id, path));
            return AasResponse.json(200, json.write(References.ofElement(id, path, chain), Reference.class));
        }
        var element = resolver.element(id, path, ctx).orElseThrow(() -> elementNotFound(id, path));
        var level = modifiers.level();
        byte[] body = switch (representation) {
            case NORMAL -> json.write(Views.withModifiers(element, level, modifiers.extent()), SubmodelElement.class);
            case METADATA -> json.write(Views.metadata(element), SubmodelElement.class);
            case VALUE -> {
                if (element instanceof Operation || element instanceof Capability) {
                    throw new BadRequestException("Submodel element '" + path + "' is an "
                            + (element instanceof Operation ? "Operation" : "Capability")
                            + " and has no ValueOnly representation");
                }
                yield json.writeValue(valueOnly.toValueOnly(Views.withModifiers(element, level, modifiers.extent())));
            }
            case PATH -> json.writeList(IdShortPaths.of(element, path, level), String.class);
            case REFERENCE -> throw new IllegalStateException("handled above");
        };
        return AasResponse.json(200, body);
    }

    /**
     * {@code GET …/attachment}: the content of a Blob with its content type ({@code application/octet-stream} if it
     * has none) and a {@code Content-Disposition} with the idShort as file name. A Blob without value is 404, a File
     * needs the attachment provider of phase 4 (501), any other element is 405 as the specification says
     * ("Download only valid for File submodel element"; Blob is served in addition).
     */
    private AasResponse attachment(String id, IdShortPath path, RequestContext ctx) {
        var element = resolver.element(id, path, ctx).orElseThrow(() -> elementNotFound(id, path));
        switch (element) {
            case Blob blob -> {
                if (blob.getValue() == null || blob.getValue().length == 0) {
                    throw new NotFoundException("Blob '" + path + "' of submodel '" + id + "' has no content");
                }
                var fileName = fileNameOf(blob.getIdShort());
                return AasResponse.builder(200)
                        .header(AasResponse.CONTENT_TYPE, blob.getContentType() == null || blob.getContentType().isBlank()
                                ? "application/octet-stream" : blob.getContentType())
                        .header("Content-Disposition", "attachment; filename=\"" + asciiFallback(fileName)
                                + "\"; filename*=UTF-8''" + percentEncode(fileName))
                        .body(blob.getValue()).build();
            }
            case File file -> throw new NotImplementedException("Downloading the attachment of the File element '"
                    + path + "' needs an attachment provider, which this server does not offer yet");
            default -> throw MethodNotAllowedException.withMessage("Submodel element '" + path
                    + "' is neither a File nor a Blob: an attachment can only be downloaded from those",
                    List.of());
        }
    }

    private static String fileNameOf(String idShort) {
        return idShort == null || idShort.isBlank() ? "attachment" : idShort;
    }

    private static String asciiFallback(String name) {
        return name.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    private static String percentEncode(String name) {
        var builder = new StringBuilder();
        for (var b : name.getBytes(java.nio.charset.StandardCharsets.UTF_8)) {
            var c = (char) (b & 0xFF);
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-' || c == '.'
                    || c == '_' || c == '~') {
                builder.append(c);
            } else {
                builder.append('%').append(String.format("%02X", b & 0xFF));
            }
        }
        return builder.toString();
    }

    private static IdShortPath topLevel(SubmodelElement element) {
        return new IdShortPath(List.of(new IdShortPath.Key(element.getIdShort())));
    }

    static SubmodelFilter filter(Map<String, List<String>> query) {
        var semanticId = single(query, "semanticId");
        String decodedSemanticId = null;
        if (semanticId != null) {
            try {
                decodedSemanticId = IdEncoder.decodeStrict(semanticId);
            } catch (IllegalArgumentException e) {
                throw new BadRequestException("Invalid semanticId '" + semanticId + "': not Base64URL-encoded UTF-8 text", e);
            }
        }
        return SubmodelFilter.builder().semanticId(decodedSemanticId).idShort(single(query, "idShort")).build();
    }

    static PageRequest pageRequest(Map<String, List<String>> query) {
        var limit = single(query, "limit");
        Integer parsed = null;
        if (limit != null) {
            try {
                parsed = Integer.valueOf(limit);
            } catch (NumberFormatException e) {
                throw new BadRequestException("Invalid limit '" + limit + "': not a number", e);
            }
            if (parsed < 1) {
                throw new BadRequestException("Invalid limit '" + limit + "': must be at least 1");
            }
        }
        return new PageRequest(parsed, single(query, "cursor"));
    }

    private static String single(Map<String, List<String>> query, String name) {
        var values = query.getOrDefault(name, List.of());
        if (values.size() > 1) {
            throw new BadRequestException("Query parameter '" + name + "' must not be repeated");
        }
        return values.isEmpty() ? null : values.getFirst();
    }

    private static NotFoundException submodelNotFound(String id) {
        return new NotFoundException("Submodel '" + id + "' not found");
    }

    private static NotFoundException elementNotFound(String id, IdShortPath path) {
        return new NotFoundException("Submodel element '" + path + "' not found in submodel '" + id + "'");
    }
}

package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.Environment;
import org.eclipse.digitaltwin.aas4j.v3.model.File;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEnvironment;
import org.eclipse.slm.aas.core.description.ServiceDescription;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.core.serialization.SerializationFormat;
import org.eclipse.slm.aas.server.core.internal.description.ServedProfiles;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.error.NotFoundException;
import org.eclipse.slm.aas.server.core.error.NotImplementedException;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.internal.json.AasServerJson;
import org.eclipse.slm.aas.server.core.internal.model.ElementTree;
import org.eclipse.slm.aas.server.core.internal.serialization.EnvironmentWriter;
import org.eclipse.slm.aas.server.core.internal.serialization.EnvironmentWriters;
import org.eclipse.slm.aas.server.core.provider.AttachmentProvider;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.ThumbnailProvider;
import org.eclipse.slm.aas.server.core.internal.routing.ConceptDescriptionLister;
import org.eclipse.slm.aas.server.core.internal.routing.ShellLister;
import org.eclipse.slm.aas.server.core.provider.ConceptDescriptionFilter;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.ShellFilter;
import org.eclipse.slm.aas.server.core.provider.SubmodelFilter;
import org.eclipse.slm.aas.server.core.internal.routing.SubmodelLister;
import org.eclipse.slm.aas.server.core.internal.routing.SubmodelResolver;

import org.eclipse.slm.aas.core.attachment.Attachment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/** {@code GET /description} and {@code GET /serialization}. */
public final class ServiceReads {

    private static final Logger LOG = LoggerFactory.getLogger(ServiceReads.class);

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

    /** The formats of {@code GET /serialization}. */
    enum Format { JSON, XML, AASX }

    /**
     * The environment of the requested shells and submodels as JSON, XML ({@code application/xml}, with
     * {@code aas4j-dataformat-xml}) or AASX package ({@code application/asset-administration-shell-package+xml} or
     * {@code application/aas+zip}, with {@code aas4j-dataformat-aasx}; answered with the media type of the
     * endpoint's version). {@code Accept} is weighed by quality values (see {@link #format}; {@code *}{@code /*} and
     * none mean JSON, {@code q=0} refuses a type). Formats whose AAS4J module is missing are dropped before the
     * ranking, so another acceptable format (e.g. JSON) is answered instead; 501 only if no acceptable format is
     * available.
     *
     * <p>An AASX package contains, besides the environment, the content of every {@code File} element with an
     * absolute path value (e.g. {@code /aasx/files/manual.pdf}) whose provider is an {@code AttachmentProvider},
     * and the default thumbnail (with such a path) of every shell whose provider is a {@code ThumbnailProvider},
     * each under its path. AAS4J packs a file only with a content type: a {@code File} or thumbnail without one in the
     * model gets the content type of its attachment in the package's copy of the environment. If a provider fails to
     * deliver one attachment or thumbnail (an exception), the file is left out of the package with a warning, so that
     * one unavailable file does not fail the whole export.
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
        // formats whose AAS4J module is missing are dropped before the ranking, so that e.g. "application/xml,
        // application/json;q=0.5" falls back to JSON without aas4j-dataformat-xml
        var format = format(accept, ServiceReads::writerAvailable).orElseThrow(() -> format(accept, f -> true)
                .<NotImplementedException>map(preferred -> new NotImplementedException("Serialization as "
                        + (preferred == Format.XML ? "application/xml needs aas4j-dataformat-xml"
                        : "AASX package needs aas4j-dataformat-aasx") + " on the class path of the server"))
                .orElseGet(() -> new NotImplementedException("This server serializes as application/json,"
                        + " application/xml and AASX only; requested: " + String.join(", ", accept))));
        var writer = switch (format) {
            case JSON -> null;
            case XML -> EnvironmentWriters.xml().orElseThrow();
            case AASX -> EnvironmentWriters.aasx().orElseThrow();
        };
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
        return switch (format) {
            case JSON -> AasResponse.json(200, json.write(environment, Environment.class));
            case XML -> AasResponse.builder(200).header(AasResponse.CONTENT_TYPE, "application/xml")
                    .body(writer.write(environment, List.of())).build();
            case AASX -> {
                // a copy: packagedFiles fills missing content types, and the provider's objects stay untouched
                var packaged = json.copy(environment, Environment.class);
                var files = packagedFiles(packaged, ctx);
                yield AttachmentResponses.of(writer.write(packaged, files),
                        SerializationFormat.AASX.mediaType(endpoint.apiVersion()), "environment.aasx");
            }
        };
    }

    /**
     * The files of an AASX package: File contents of attachment providers and thumbnails of thumbnail providers. Sets
     * the content type of a File or thumbnail of {@code environment} (a copy) that has none from its attachment; a
     * failing provider call is logged and the file skipped.
     */
    private List<EnvironmentWriter.PackagedFile> packagedFiles(Environment environment, RequestContext ctx) {
        var files = new LinkedHashMap<String, EnvironmentWriter.PackagedFile>();
        for (var shell : environment.getAssetAdministrationShells()) {
            var thumbnail = shell.getAssetInformation() == null ? null
                    : shell.getAssetInformation().getDefaultThumbnail();
            if (thumbnail != null && isPackagePath(thumbnail.getPath())
                    && shells.providerFor(shell.getId()).orElse(null) instanceof ThumbnailProvider thumbnails) {
                fetch(() -> thumbnails.getThumbnail(shell.getId(), ctx), "thumbnail of shell '" + shell.getId() + "'")
                        .ifPresent(content -> {
                            if (thumbnail.getContentType() == null || thumbnail.getContentType().isBlank()) {
                                thumbnail.setContentType(content.contentType());
                            }
                            files.putIfAbsent(thumbnail.getPath(), new EnvironmentWriter.PackagedFile(
                                    thumbnail.getPath(), content.content()));
                        });
            }
        }
        for (var submodel : environment.getSubmodels()) {
            if (resolver.providerFor(submodel.getId()).orElse(null) instanceof AttachmentProvider attachments
                    && submodel.getSubmodelElements() != null) {
                for (var element : submodel.getSubmodelElements()) {
                    if (element != null && element.getIdShort() != null) {
                        collectFiles(submodel.getId(), topLevel(element), element, attachments, files, ctx);
                    }
                }
            }
        }
        return List.copyOf(files.values());
    }

    /** The attachment, or empty with a warning if the provider fails. */
    private static Optional<Attachment> fetch(Supplier<Optional<Attachment>> attachment, String what) {
        try {
            return attachment.get();
        } catch (RuntimeException e) {
            LOG.warn("The {} could not be read and is left out of the AASX package", what, e);
            return Optional.empty();
        }
    }

    private static IdShortPath topLevel(SubmodelElement element) {
        return new IdShortPath(List.of(new IdShortPath.Key(element.getIdShort())));
    }

    private static void collectFiles(String submodelId, IdShortPath path, SubmodelElement element,
                                     AttachmentProvider attachments,
                                     Map<String, EnvironmentWriter.PackagedFile> files, RequestContext ctx) {
        if (element instanceof File file && isPackagePath(file.getValue())) {
            fetch(() -> attachments.getAttachment(submodelId, path, file, ctx), "attachment of File '" + path
                    + "' of submodel '" + submodelId + "'").ifPresent(content -> {
                        if (file.getContentType() == null || file.getContentType().isBlank()) {
                            file.setContentType(content.contentType());
                        }
                        files.putIfAbsent(file.getValue(), new EnvironmentWriter.PackagedFile(file.getValue(),
                                content.content()));
                    });
        }
        var children = ElementTree.children(element);
        var list = ElementTree.isList(element);
        for (var i = 0; i < children.size(); i++) {
            var child = children.get(i);
            if (child == null) {
                continue;
            }
            if (list) {
                collectFiles(submodelId, path.item(i), child, attachments, files, ctx);
            } else if (child.getIdShort() != null) {
                collectFiles(submodelId, path.child(child.getIdShort()), child, attachments, files, ctx);
            }
        }
    }

    /**
     * A path inside a package: absolute, as AASX part names are ({@code /aasx/files/manual.pdf}); AAS4J cannot pack
     * relative paths, and URIs ({@code https://…}) point outside the package.
     */
    private static boolean isPackagePath(String path) {
        return path != null && path.startsWith("/") && !path.startsWith("//");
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

    /** Whether the writer of the format is on the class path; JSON always is. */
    static boolean writerAvailable(Format format) {
        return switch (format) {
            case JSON -> true;
            case XML -> EnvironmentWriters.xml().isPresent();
            case AASX -> EnvironmentWriters.aasx().isPresent();
        };
    }

    /** The media types of a format, as they appear in {@code Accept}. */
    private static final Map<Format, java.util.Set<String>> MEDIA_TYPES = Map.of(
            Format.JSON, java.util.Set.of("application/json"),
            Format.XML, java.util.Set.of("application/xml", "text/xml"),
            Format.AASX, java.util.Set.of("application/asset-administration-shell-package+xml",
                    "application/aas+zip"));

    /** One media range of {@code Accept}. */
    private record MediaRange(String type, double q, int position) {
    }

    /**
     * The format {@code Accept} prefers; JSON without {@code Accept}. Each format gets the quality of the most
     * specific range that matches it (its own type, then {@code application/*}, then {@code *}{@code /*}); the
     * highest quality above 0 wins, on equal quality the format named first, then JSON, XML, AASX. A range with
     * {@code q=0} refuses its formats; a range with an invalid {@code q} is ignored. Only the formats
     * {@code available} accepts take part (those whose writer module is present). Empty if no available format is
     * acceptable.
     */
    static java.util.Optional<Format> format(List<String> accept, java.util.function.Predicate<Format> available) {
        if (accept.isEmpty()) {
            return java.util.Optional.of(Format.JSON);
        }
        var ranges = new ArrayList<MediaRange>();
        for (var header : accept) {
            for (var range : header.split(",")) {
                var parameters = range.split(";");
                var type = parameters[0].trim().toLowerCase(Locale.ROOT);
                var q = 1.0;
                for (var i = 1; i < parameters.length; i++) {
                    var parameter = parameters[i].trim();
                    if (parameter.length() > 1 && Character.toLowerCase(parameter.charAt(0)) == 'q'
                            && parameter.substring(1).trim().startsWith("=")) {
                        try {
                            q = Double.parseDouble(parameter.substring(parameter.indexOf('=') + 1).trim());
                        } catch (NumberFormatException e) {
                            q = Double.NaN;
                        }
                    }
                }
                if (!Double.isNaN(q) && q >= 0 && q <= 1) {
                    ranges.add(new MediaRange(type.isEmpty() ? "*/*" : type, q, ranges.size()));
                }
            }
        }
        Format best = null;
        MediaRange bestRange = null;
        for (var format : Format.values()) {
            if (!available.test(format)) {
                continue;
            }
            var range = rangeFor(format, ranges);
            if (range == null || range.q() <= 0) {
                continue;
            }
            if (best == null || range.q() > bestRange.q()
                    || (range.q() == bestRange.q() && range.position() < bestRange.position())) {
                best = format;
                bestRange = range;
            }
        }
        return java.util.Optional.ofNullable(best);
    }

    /** The most specific range that matches the format (the first of equally specific ones), or {@code null}. */
    private static MediaRange rangeFor(Format format, List<MediaRange> ranges) {
        MediaRange match = null;
        var specificity = -1;
        for (var range : ranges) {
            int rank;
            if (MEDIA_TYPES.get(format).contains(range.type())) {
                rank = 2;
            } else if (range.type().equals("application/*")) {
                rank = 1;
            } else if (range.type().equals("*/*")) {
                rank = 0;
            } else {
                continue;
            }
            if (rank > specificity) {
                match = range;
                specificity = rank;
            }
        }
        return match;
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

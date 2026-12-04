package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.File;
import org.eclipse.digitaltwin.aas4j.v3.model.Operation;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationRequest;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationResult;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationVariable;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationResult;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationVariable;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel;
import org.eclipse.slm.aas.core.attachment.Attachment;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.error.ConflictException;
import org.eclipse.slm.aas.server.core.provider.AttachmentProvider;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.OperationProvider;
import org.eclipse.slm.aas.server.core.provider.PutResult;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.SubmodelFilter;
import org.eclipse.slm.aas.server.core.provider.WritableSubmodelProvider;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentSkipListMap;

/**
 * A submodel repository in memory with every capability, for the HTTP tests of the writes: it handles every id,
 * stores File contents by submodel id and path, and runs the operations of {@link #operations()}. Seeded with a copy
 * of the fixture ({@link #WRITABLE_ID}) and the operations submodel ({@link #OPERATIONS_ID}).
 */
public class MemorySubmodelProvider implements WritableSubmodelProvider, OperationProvider, AttachmentProvider {

    public static final String WRITABLE_ID = "urn:aas-sdk:test:sm:writable";
    public static final String OPERATIONS_ID = "urn:aas-sdk:test:sm:operations";

    private final Map<String, Submodel> submodels = new ConcurrentSkipListMap<>();
    private final Map<String, Attachment> files = new ConcurrentSkipListMap<>();

    public MemorySubmodelProvider() {
        var writable = FixtureProvider.fixture();
        writable.setId(WRITABLE_ID);
        writable.setIdShort("Writable");
        submodels.put(WRITABLE_ID, writable);
        submodels.put(OPERATIONS_ID, operations());
    }

    /**
     * {@code Add} (int inputs {@code a}, {@code b}, output {@code sum}), {@code Sleep} (int input {@code millis},
     * sleeps interruptibly) and {@code Fail} (always throws a {@link ConflictException}).
     */
    public static Submodel operations() {
        return new DefaultSubmodel.Builder().id(OPERATIONS_ID).idShort("Operations")
                .submodelElements(operation("Add", List.of(variable("a"), variable("b")), List.of(variable("sum"))))
                .submodelElements(operation("Sleep", List.of(variable("millis")), List.of()))
                .submodelElements(operation("Fail", List.of(), List.of()))
                .build();
    }

    private static Operation operation(String idShort, List<OperationVariable> in, List<OperationVariable> out) {
        return new DefaultOperation.Builder().idShort(idShort).inputVariables(in).outputVariables(out).build();
    }

    private static OperationVariable variable(String idShort) {
        return new DefaultOperationVariable.Builder()
                .value(new DefaultProperty.Builder().idShort(idShort).valueType(DataTypeDefXsd.INT).build()).build();
    }

    @Override
    public boolean handles(String submodelId) {
        return true;
    }

    @Override
    public Optional<Submodel> getSubmodel(String submodelId, RequestContext ctx) {
        return Optional.ofNullable(submodels.get(submodelId));
    }

    @Override
    public Page<Submodel> listSubmodels(SubmodelFilter filter, PageRequest page, RequestContext ctx) {
        return new Page<>(List.copyOf(submodels.values()), Optional.empty());
    }

    @Override
    public PutResult putSubmodel(String submodelId, Submodel submodel, RequestContext ctx) {
        return submodels.put(submodelId, submodel) == null ? PutResult.CREATED : PutResult.REPLACED;
    }

    @Override
    public boolean deleteSubmodel(String submodelId, RequestContext ctx) {
        return submodels.remove(submodelId) != null;
    }

    @Override
    public Optional<Attachment> getAttachment(String submodelId, IdShortPath path, File file, RequestContext ctx) {
        return Optional.ofNullable(files.get(submodelId + "/" + path));
    }

    @Override
    public void putAttachment(String submodelId, IdShortPath path, File file, Attachment attachment,
                              RequestContext ctx) {
        files.put(submodelId + "/" + path, attachment);
    }

    @Override
    public boolean deleteAttachment(String submodelId, IdShortPath path, File file, RequestContext ctx) {
        return files.remove(submodelId + "/" + path) != null;
    }

    @Override
    public OperationResult invokeOperation(String submodelId, IdShortPath path, Operation operation,
                                           OperationRequest request, RequestContext ctx) {
        return switch (operation.getIdShort()) {
            case "Add" -> {
                var sum = input(request, "a") + input(request, "b");
                yield new DefaultOperationResult.Builder().success(true)
                        .outputArguments(new DefaultOperationVariable.Builder().value(new DefaultProperty.Builder()
                                .idShort("sum").valueType(DataTypeDefXsd.INT).value(String.valueOf(sum)).build())
                                .build())
                        .build();
            }
            case "Sleep" -> {
                try {
                    Thread.sleep(input(request, "millis"));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("interrupted", e);
                }
                yield new DefaultOperationResult.Builder().success(true).build();
            }
            default -> throw new ConflictException("Operation " + operation.getIdShort() + " always fails");
        };
    }

    private static int input(OperationRequest request, String idShort) {
        return request.getInputArguments().stream().map(OperationVariable::getValue)
                .filter(v -> v instanceof Property p && idShort.equals(p.getIdShort()))
                .map(v -> Integer.parseInt(((Property) v).getValue())).findFirst().orElse(0);
    }
}

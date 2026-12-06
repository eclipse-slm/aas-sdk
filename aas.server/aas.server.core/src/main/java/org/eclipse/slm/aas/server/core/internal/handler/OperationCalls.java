package org.eclipse.slm.aas.server.core.internal.handler;

import com.fasterxml.jackson.annotation.JsonInclude;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import org.eclipse.digitaltwin.aas4j.v3.model.MessageType;
import org.eclipse.digitaltwin.aas4j.v3.model.Operation;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationRequest;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationResult;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationVariable;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationRequest;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationResult;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationVariable;
import org.eclipse.slm.aas.core.async.BaseOperationResult;
import org.eclipse.slm.aas.core.async.ExecutionState;
import org.eclipse.slm.aas.core.error.Message;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.core.operation.OperationResultValueOnly;
import org.eclipse.slm.aas.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.core.valueonly.ValueOnlyMapper;
import org.eclipse.slm.aas.core.valueonly.ValueOnlyMappingException;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.error.MethodNotAllowedException;
import org.eclipse.slm.aas.server.core.error.NotImplementedException;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.internal.json.AasServerJson;
import org.eclipse.slm.aas.server.core.internal.routing.Representation;
import org.eclipse.slm.aas.server.core.internal.routing.Route;
import org.eclipse.slm.aas.server.core.internal.routing.SubmodelResolver;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.OperationProvider;
import org.eclipse.slm.aas.server.core.provider.RequestContext;

import javax.xml.datatype.DatatypeConfigurationException;
import javax.xml.datatype.DatatypeFactory;
import java.time.Duration;
import java.util.ArrayList;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The parts of an operation call that the synchronous and the asynchronous invocation share: finding the
 * operation (404 for a missing submodel or element, 405 for an element that is no {@code Operation}, 501 for a
 * provider without {@link OperationProvider}), reading the request (the full {@code OperationRequest}, or for
 * {@code $value} the {@code OperationRequestValueOnly}, whose arguments are applied to the operation's own variables),
 * normalizing the result (a missing or non-final {@code executionState} becomes {@code Completed}) and writing it in
 * either form.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class OperationCalls {

    /** The operation a request addresses. */
    public record Target(OperationProvider provider, String submodelId, IdShortPath path, Operation operation) {
    }

    private static final JsonMapper VALUE_ONLY_JSON = AasJson.create().rebuild()
            .changeDefaultPropertyInclusion(inclusion -> inclusion.withValueInclusion(JsonInclude.Include.NON_NULL))
            .build();

    private final SubmodelResolver resolver;
    private final ValueOnlyMapper valueOnly;
    private final AasServerJson json = AasServerJson.shared();

    public OperationCalls(SubmodelResolver resolver, ValueOnlyMapper valueOnly) {
        this.resolver = resolver;
        this.valueOnly = valueOnly;
    }

    /** The provider and the operation of an {@code invoke}, {@code operation-status} or {@code operation-results}. */
    public Target target(Route route, RequestContext ctx) {
        var id = route.submodelId();
        var path = route.idShortPath();
        var provider = resolver.providerFor(id).orElseThrow(() -> SubmodelWrites.submodelNotFound(id));
        var element = provider.getSubmodelElement(id, path, ctx)
                .orElseThrow(() -> SubmodelWrites.elementNotFound(id, path));
        if (!(element instanceof Operation operation)) {
            throw MethodNotAllowedException.withMessage("Submodel element '" + path + "' is not an Operation",
                    List.of());
        }
        if (!(provider instanceof OperationProvider operations)) {
            throw new NotImplementedException("The provider of submodel '" + id + "' does not implement"
                    + " OperationProvider: its operations cannot be invoked");
        }
        return new Target(operations, id, path, operation);
    }

    /** The request body as a full {@code OperationRequest}; for {@code $value} built from the operation's variables. */
    public OperationRequest read(Route route, AasRequest request, Operation operation) {
        if (route.representation() != Representation.VALUE) {
            return RequestBodies.json(request, OperationRequest.class, "OperationRequest");
        }
        var bytes = RequestBodies.bytes(request);
        JsonNode body;
        try {
            // the server's own mapper, never the shared AasJson.mapper(), which applications may reconfigure
            body = json.readTree(bytes);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("The request body is not valid JSON: " + e.getMessage(), e);
        }
        if (body == null || !body.isObject()) {
            throw new BadRequestException("The request body must contain an OperationRequestValueOnly object");
        }
        return new DefaultOperationRequest.Builder()
                .inputArguments(variables(operation.getInputVariables(), body.get("inputArguments"),
                        "inputArguments"))
                .inoutputArguments(variables(operation.getInoutputVariables(), body.get("inoutputArguments"),
                        "inoutputArguments"))
                .clientTimeoutDuration(xmlDuration(body.get("clientTimeoutDuration")))
                .build();
    }

    /** The result with a final execution state: a missing or non-final state becomes {@code Completed}. */
    public static OperationResult normalize(OperationResult result) {
        var normalized = result == null ? new DefaultOperationResult.Builder().success(true).build() : result;
        if (normalized.getExecutionState() == null || !isFinal(normalized.getExecutionState())) {
            normalized.setExecutionState(org.eclipse.digitaltwin.aas4j.v3.model.ExecutionState.COMPLETED);
        }
        return normalized;
    }

    /** The JSON of the result, as {@code OperationResult} or, for {@code $value}, {@code OperationResultValueOnly}. */
    public byte[] write(OperationResult result, boolean value) {
        if (!value) {
            return json.write(result, OperationResult.class);
        }
        var valueOnlyResult = new OperationResultValueOnly(messages(result.getMessages()),
                state(result.getExecutionState()), result.getSuccess(),
                values(result.getOutputArguments()), values(result.getInoutputArguments()));
        try {
            return VALUE_ONLY_JSON.writeValueAsBytes(valueOnlyResult);
        } catch (JacksonException e) {
            throw new IllegalStateException("Cannot write the OperationResultValueOnly", e);
        }
    }

    /** The JSON of a {@code BaseOperationResult} with the state of a running execution. */
    public static byte[] writeStatus(org.eclipse.digitaltwin.aas4j.v3.model.ExecutionState state) {
        try {
            return VALUE_ONLY_JSON.writeValueAsBytes(new BaseOperationResult(List.of(), state(state), null));
        } catch (JacksonException e) {
            throw new IllegalStateException("Cannot write the BaseOperationResult", e);
        }
    }

    /** {@code clientTimeoutDuration} of the request as a {@link Duration}, or {@code null}. */
    public static Duration timeoutOf(OperationRequest request) {
        var timeout = request.getClientTimeoutDuration();
        if (timeout == null) {
            return null;
        }
        var start = new GregorianCalendar(TimeZone.getTimeZone("UTC"), Locale.ROOT);
        start.setTimeInMillis(0);
        var millis = timeout.getTimeInMillis(start);
        if (millis <= 0) {
            throw new BadRequestException("clientTimeoutDuration must be positive, was " + timeout);
        }
        return Duration.ofMillis(millis);
    }

    static boolean isFinal(org.eclipse.digitaltwin.aas4j.v3.model.ExecutionState state) {
        return switch (state) {
            case COMPLETED, FAILED, CANCELED, TIMEOUT -> true;
            default -> false;
        };
    }

    /** The aas4j state as the state of {@code aas.core}; never {@code UNKNOWN}, since every aas4j state has a twin. */
    static ExecutionState state(org.eclipse.digitaltwin.aas4j.v3.model.ExecutionState state) {
        return state == null ? ExecutionState.COMPLETED : ExecutionState.valueOf(state.name());
    }

    private List<OperationVariable> variables(List<OperationVariable> template, JsonNode node, String what) {
        if (node == null || node.isNull()) {
            return List.of();
        }
        ValueOnly values;
        try {
            values = ValueOnly.parse(node.toString());
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("The " + what + " are no valid ValueOnly JSON: " + e.getMessage(), e);
        }
        var elements = new ArrayList<SubmodelElement>();
        if (template != null) {
            template.stream().map(OperationVariable::getValue).filter(java.util.Objects::nonNull)
                    .map(v -> json.copy(v, SubmodelElement.class)).forEach(elements::add);
        }
        List<SubmodelElement> applied;
        try {
            applied = valueOnly.applyValues(elements, values);
        } catch (ValueOnlyMappingException | IllegalArgumentException e) {
            throw new BadRequestException("The " + what + " do not fit the variables of the operation: "
                    + e.getMessage(), e);
        }
        return applied.stream().<OperationVariable>map(e -> new DefaultOperationVariable.Builder().value(e).build())
                .toList();
    }

    private ValueOnly values(List<OperationVariable> variables) {
        if (variables == null || variables.isEmpty()) {
            return null;
        }
        return valueOnly.toValueOnly(variables.stream().map(OperationVariable::getValue)
                .filter(java.util.Objects::nonNull).toList());
    }

    private static List<Message> messages(List<org.eclipse.digitaltwin.aas4j.v3.model.Message> messages) {
        if (messages == null) {
            return List.of();
        }
        return messages.stream().map(m -> new Message(m.getCode(), m.getCorrelationId(), messageType(m
                .getMessageType()), m.getText(), m.getTimestamp())).toList();
    }

    private static String messageType(MessageType type) {
        if (type == null) {
            return null;
        }
        var name = type.name().toLowerCase(Locale.ROOT);
        return Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    /** {@code clientTimeoutDuration} as xs:duration (e.g. {@code PT10S}); 400 if it is no duration. */
    private static javax.xml.datatype.Duration xmlDuration(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        try {
            return DatatypeFactory.newInstance().newDuration(node.asString());
        } catch (IllegalArgumentException | UnsupportedOperationException e) {
            throw new BadRequestException("clientTimeoutDuration is no xs:duration: '" + node.asString() + "'", e);
        } catch (DatatypeConfigurationException e) {
            throw new IllegalStateException("No XML datatype factory", e);
        }
    }
}

package org.eclipse.slm.aas.clients.core.query;

import com.fasterxml.jackson.annotation.JsonValue;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import org.eclipse.slm.aas.clients.core.http.AasJson;

import java.util.Objects;

/**
 * An AAS Query Language query (body of the {@code /query/...} endpoints), kept as raw JSON.
 * A typed query builder is out of scope.
 */
public final class AasQuery {

    private final JsonNode json;

    private AasQuery(JsonNode json) {
        this.json = json;
    }

    public static AasQuery of(JsonNode json) {
        Objects.requireNonNull(json, "json");
        if (!json.isObject() || !json.has("$condition")) {
            throw new IllegalArgumentException("A query must be a JSON object with a '$condition' member: " + json);
        }
        return new AasQuery(json.deepCopy());
    }

    public static AasQuery parse(String json) {
        try {
            return of(AasJson.mapper().readTree(json));
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Query is not valid JSON: " + e.getOriginalMessage(), e);
        }
    }

    @JsonValue
    public JsonNode json() {
        return json.deepCopy();
    }

    @Override
    public String toString() {
        return json.toString();
    }
}

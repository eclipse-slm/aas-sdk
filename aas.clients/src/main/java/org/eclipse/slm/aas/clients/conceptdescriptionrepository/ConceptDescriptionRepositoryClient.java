package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

import org.eclipse.digitaltwin.aas4j.v3.dataformat.core.DeserializationException;
import org.eclipse.digitaltwin.aas4j.v3.dataformat.core.SerializationException;
import org.eclipse.digitaltwin.aas4j.v3.dataformat.json.JsonDeserializer;
import org.eclipse.digitaltwin.aas4j.v3.dataformat.json.JsonSerializer;
import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.digitaltwin.basyx.http.Base64UrlEncodedIdentifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.reactive.JdkClientHttpConnector;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Optional;

@Component
public class ConceptDescriptionRepositoryClient {

    private static final Logger LOG = LoggerFactory.getLogger(ConceptDescriptionRepositoryClient.class);

    private final String conceptDescriptionRepositoryUrl;

    private final WebClient readClient;

    private final Duration readTimeout;

    @Autowired
    public ConceptDescriptionRepositoryClient(@Value("${aas.concept-descriptions-repository.url}") String conceptDescriptionRepositoryUrl) {
        this(conceptDescriptionRepositoryUrl, null, null);
    }

    /**
     * Client whose reads use a connect timeout and a read deadline ({@code null} keeps the WebClient default).
     */
    public ConceptDescriptionRepositoryClient(String conceptDescriptionRepositoryUrl,
                                              Duration connectTimeout,
                                              Duration readTimeout) {
        this.conceptDescriptionRepositoryUrl = conceptDescriptionRepositoryUrl;
        this.readTimeout = readTimeout;
        if (connectTimeout == null) {
            this.readClient = WebClient.create();
        } else {
            var httpClient = HttpClient.newBuilder().connectTimeout(connectTimeout).build();
            this.readClient = WebClient.builder().clientConnector(new JdkClientHttpConnector(httpClient)).build();
        }
    }

    public void createOrUpdateConceptDescription(ConceptDescription conceptDescription) {
        var webClient = WebClient.create();

        var jsonSerializer = new JsonSerializer();
        try {
            var serializedConceptDescription = jsonSerializer.write(conceptDescription);
            try {
                var responseBody = webClient.post()
                        .uri(conceptDescriptionRepositoryUrl + "/concept-descriptions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(BodyInserters.fromValue(serializedConceptDescription))
                        .retrieve()
                        .bodyToMono(String.class)
                        .block();
            }
            catch (WebClientResponseException.Conflict e) {
                var conceptDescriptionIdEncoded = Base64UrlEncodedIdentifier.encodeIdentifier(conceptDescription.getId());
                var responseBody = webClient.put()
                        .uri(conceptDescriptionRepositoryUrl + "/concept-descriptions/" + conceptDescriptionIdEncoded)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(BodyInserters.fromValue(serializedConceptDescription))
                        .retrieve()
                        .bodyToMono(String.class)
                        .block();
            }
            catch (WebClientResponseException.NotFound e) {
                LOG.error("Concept description repository not found");
            }
        }
        catch (SerializationException e) {
            throw new RuntimeException(e);
        }

    }

    /**
     * Reads a concept description by its id.
     *
     * @return the concept description, or empty if it does not exist or the repository could not be read
     */
    public Optional<ConceptDescription> getConceptDescription(String conceptDescriptionId) {
        try {
            var conceptDescriptionIdEncoded = Base64UrlEncodedIdentifier.encodeIdentifier(conceptDescriptionId);
            var response = readClient.get()
                    .uri(conceptDescriptionRepositoryUrl + "/concept-descriptions/" + conceptDescriptionIdEncoded)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .bodyToMono(String.class);
            var responseBody = (readTimeout == null ? response : response.timeout(readTimeout)).block();
            if (responseBody == null || responseBody.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(new JsonDeserializer().read(responseBody, ConceptDescription.class));
        } catch (WebClientResponseException.NotFound e) {
            LOG.debug("Concept description '{}' not found", conceptDescriptionId);
            return Optional.empty();
        } catch (DeserializationException | RuntimeException e) {
            LOG.warn("Failed to read concept description '{}': {}", conceptDescriptionId, e.getMessage());
            return Optional.empty();
        }
    }

}

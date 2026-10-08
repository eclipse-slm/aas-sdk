package org.eclipse.slm.aas.clients.submodelrepository;

import com.fasterxml.jackson.databind.JsonNode;
import org.eclipse.digitaltwin.aas4j.v3.dataformat.core.DeserializationException;
import org.eclipse.digitaltwin.aas4j.v3.dataformat.json.JsonDeserializer;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationVariable;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.basyx.core.exceptions.CollidingIdentifierException;
import org.eclipse.digitaltwin.basyx.core.exceptions.ElementDoesNotExistException;
import org.eclipse.digitaltwin.basyx.submodelrepository.client.ConnectedSubmodelRepository;
import org.eclipse.digitaltwin.basyx.submodelrepository.client.internal.SubmodelRepositoryApi;
import org.eclipse.digitaltwin.basyx.submodelservice.value.SubmodelValueOnly;
import org.eclipse.digitaltwin.basyx.submodelservice.value.exception.ValueMapperNotFoundException;
import org.eclipse.slm.aas.clients.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.base.FeignClientFactory;
import org.eclipse.slm.aas.model.shellrepository.exceptions.SubmodelRuntimeException;
import org.eclipse.slm.aas.clients.utils.ClientUtils;
import org.eclipse.slm.aas.model.submodelrepository.responses.SubmodelQueryResult;
import org.eclipse.slm.aas.repositories.exceptions.SubmodelNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class SubmodelRepositoryClient {

    private static final Logger LOG = LoggerFactory.getLogger(SubmodelRepositoryClient.class);

    private final String submodelRepositoryUrl;

    private final ConnectedSubmodelRepository connectedSubmodelRepository;

    private final SubmodelRepositoryQueryApiClient submodelRepositoryQueryApiClient;

    public SubmodelRepositoryClient(String submodelRepositoryUrl) {
        this(submodelRepositoryUrl, (AuthRequestInterceptor) null);
    }

    public SubmodelRepositoryClient(String submodelRepositoryUrl, AuthRequestInterceptor authRequestInterceptor) {
        this(submodelRepositoryUrl, authRequestInterceptor, false);
    }

    public SubmodelRepositoryClient(String submodelRepositoryUrl,
                                    AuthRequestInterceptor authRequestInterceptor,
                                    boolean disableSslCertificateValidation) {
        this(submodelRepositoryUrl, authRequestInterceptor, disableSslCertificateValidation, null, null);
    }

    /** Repository client with connect and read timeouts ({@code null} keeps the default). */
    public SubmodelRepositoryClient(String submodelRepositoryUrl,
                                    AuthRequestInterceptor authRequestInterceptor,
                                    boolean disableSslCertificateValidation,
                                    Duration connectTimeout,
                                    Duration readTimeout) {
        this.submodelRepositoryUrl = submodelRepositoryUrl;
        var apiClient = ClientUtils.getApiClient(submodelRepositoryUrl, authRequestInterceptor,
                disableSslCertificateValidation, connectTimeout, readTimeout);
        var submodelRepositoryApi = new SubmodelRepositoryApi(apiClient);

        this.connectedSubmodelRepository = new ConnectedSubmodelRepository(submodelRepositoryUrl, submodelRepositoryApi);

        this.submodelRepositoryQueryApiClient = FeignClientFactory.createClient(SubmodelRepositoryQueryApiClient.class, submodelRepositoryUrl,
                authRequestInterceptor, disableSslCertificateValidation, connectTimeout, readTimeout);
    }

    SubmodelRepositoryClient(String submodelRepositoryUrl, ConnectedSubmodelRepository connectedSubmodelRepository) {
        this.submodelRepositoryUrl = submodelRepositoryUrl;
        this.connectedSubmodelRepository = connectedSubmodelRepository;
        this.submodelRepositoryQueryApiClient = null;
    }

    public List<Submodel> getAllSubmodels() throws DeserializationException {
        WebClient webClient = WebClient.create();
        var responseBody = webClient.get()
                .uri(this.submodelRepositoryUrl + "/submodels")
                .retrieve()
                .bodyToMono(JsonNode.class)
                .block();

        var jsonDeserializer = new JsonDeserializer();
        var submodels = jsonDeserializer.readList(responseBody.get("result"), Submodel.class);

        return submodels;
    }

    public Optional<Submodel> getSubmodel(String submodelId) {
        try {
            var submodel = this.getSubmodelOrThrow(submodelId);
            return Optional.of(submodel);
        } catch (SubmodelNotFoundException e) {
            // Expected exception, nothing to do
        } catch (Exception e) {
            LOG.debug("Error while fetching submodel with id '" + submodelId + "': " + e.getMessage(), e);
        }

        return Optional.empty();
    }

    public Submodel getSubmodelOrThrow(String submodelId) throws SubmodelNotFoundException, SubmodelRuntimeException {
        try {
            var submodel = this.connectedSubmodelRepository.getSubmodel(submodelId);
            return submodel;
        } catch (ElementDoesNotExistException e) {
            throw new SubmodelNotFoundException("Submodel with id '" + submodelId + "' not found.");
        }
        catch (Exception e) {
            throw new SubmodelRuntimeException("Error while fetching submodel with id '" + submodelId + "': " + e.getMessage());
        }
    }

    public SubmodelValueOnly getSubmodelValueOnly(String submodelId) {
        try {
            var submodelValueOnly = this.connectedSubmodelRepository.getSubmodelByIdValueOnly(submodelId);

            return submodelValueOnly;
        }
        catch (ValueMapperNotFoundException e) {
            LOG.error("Value mapper not found for submodel with id: " + submodelId);
        }
        catch (Exception e) {
            LOG.error("Error while fetching submodel value only with id '" + submodelId + "': " + e.getMessage(), e);
        }

        return null;
    }

    public void createOrUpdateSubmodel(Submodel submodel) {
        try {
            submodel.setIdShort(SubmodelSanitizer.sanitizeIdShort(submodel.getIdShort(), LOG));
            SubmodelSanitizer.sanitizeSubmodel(submodel, LOG);
            this.connectedSubmodelRepository.createSubmodel(submodel);
        } catch (CollidingIdentifierException e) {
            this.connectedSubmodelRepository.updateSubmodel(submodel.getId(), submodel);
        }
        catch (Exception e) {
            LOG.error("Error while creating/updating submodel with id '" + submodel.getId() + "': " + e.getMessage(), e);
        }
    }

    public void deleteSubmodel(String submodelId) {
        try {
            this.connectedSubmodelRepository.deleteSubmodel(submodelId);
        } catch (Exception e) {
            LOG.error("Error while deleting submodel with id '" + submodelId + "': " + e.getMessage(), e);
        }
    }

    public SubmodelElement getSubmodelElement(String submodelId, String smeIdShort) {
        try {
            var submodelElement = this.connectedSubmodelRepository.getSubmodelElement(submodelId, smeIdShort);
            return submodelElement;
        } catch (Exception e) {
            LOG.error("Error while fetching submodel element with idShortPath '" + smeIdShort + "' in submodel with id '" + submodelId + "': " + e.getMessage(), e);
            return null;
        }
    }

    public OperationVariable[] invokeOperation(String submodelId, String idShortPath, OperationVariable[] input) throws ElementDoesNotExistException {
        return this.connectedSubmodelRepository.invokeOperation(submodelId, idShortPath, input);
    }

    public void createSubmodelElement(String submodelId, SubmodelElement submodelElement) {
        try {
            this.connectedSubmodelRepository.createSubmodelElement(submodelId, submodelElement);
        } catch (Exception e) {
            LOG.error("Error while creating submodel element with idShortPath '" + submodelElement.getIdShort() + "' in submodel with id '" + submodelId + "': " + e.getMessage(), e);
        }
    }

    public void updateSubmodelElement(String submodelId, String idShortPath, SubmodelElement submodelElement) {
        try {
            this.connectedSubmodelRepository.updateSubmodelElement(submodelId, idShortPath, submodelElement);
        } catch (Exception e) {
            LOG.error("Error while updating submodel element with idShortPath '" + idShortPath + "' in submodel with id '" + submodelId + "': " + e.getMessage(), e);
        }
    }

    public void createOrUpdateSubmodelElement(String submodelId, String idShortPath, SubmodelElement submodelElement) {
        try {
            this.connectedSubmodelRepository.updateSubmodelElement(submodelId, idShortPath, submodelElement);
        } catch (ElementDoesNotExistException e) {
            this.connectedSubmodelRepository.createSubmodelElement(submodelId, idShortPath, submodelElement);
        } catch (Exception e) {
            LOG.error("Error while creating/updating submodel element with idShortPath '" + idShortPath + "' in submodel with id '" + submodelId + "': " + e.getMessage(), e);
        }
    }

    public SubmodelQueryResult querySubmodel(int limit, String cursor, Map<String, Object> query) {
        try {
            return this.submodelRepositoryQueryApiClient.querySubmodel(limit, cursor, query);
        } catch (Exception e)    {
            LOG.error("Error while querying submodel repository: " + e.getMessage(), e);
            return null;
        }
    }

    public String getSubmodelRepositoryUrl() {
        return submodelRepositoryUrl;
    }


}

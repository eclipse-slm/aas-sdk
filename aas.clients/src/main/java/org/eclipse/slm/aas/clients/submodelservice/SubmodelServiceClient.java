package org.eclipse.slm.aas.clients.submodelservice;

import org.eclipse.digitaltwin.aas4j.v3.model.OperationVariable;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.basyx.core.exceptions.ElementDoesNotExistException;
import org.eclipse.digitaltwin.basyx.submodelservice.client.ConnectedSubmodelService;
import org.eclipse.digitaltwin.basyx.submodelservice.client.internal.SubmodelServiceApi;
import org.eclipse.slm.aas.clients.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.auth.JwtAuthenticationTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.utils.ClientUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

public class SubmodelServiceClient {

    private static final Logger LOG = LoggerFactory.getLogger(SubmodelServiceClient.class);

    private final String submodelServiceUrl;

    private final ConnectedSubmodelService submodelService;

    public SubmodelServiceClient(String submodelServiceUrl, AuthRequestInterceptor authRequestInterceptor) {
        this(submodelServiceUrl, authRequestInterceptor, false);
    }

    public SubmodelServiceClient(String submodelServiceUrl,
                                 AuthRequestInterceptor authRequestInterceptor,
                                 boolean disableSslCertificateValidation) {
        this. submodelServiceUrl = submodelServiceUrl;
        var apiClient = ClientUtils.getApiClient(submodelServiceUrl, authRequestInterceptor, disableSslCertificateValidation);
        var submodelServiceApi = new SubmodelServiceApi(apiClient);

        this.submodelService = new ConnectedSubmodelService(submodelServiceApi);
    }

    SubmodelServiceClient(String submodelServiceUrl, ConnectedSubmodelService submodelService) {
        this.submodelServiceUrl = submodelServiceUrl;
        this.submodelService = submodelService;
    }

    public static SubmodelServiceClient FromSubmodelDescriptor(SubmodelDescriptor submodelDescriptor, JwtAuthenticationToken jwtAuthenticationToken) {
        var submodelEndpoint = submodelDescriptor.getEndpoints().get(0).getProtocolInformation().getHref();

        if (submodelEndpoint.endsWith("/submodel")) {
            var regExPattern = Pattern.compile("(.*/submodel)$");
            var matcher = regExPattern.matcher(submodelEndpoint);
            var matchesFound = matcher.find();
            if (matchesFound) {
                var submodelServiceBasUrl = matcher.group(1);
                var submodelServiceClient = new SubmodelServiceClient(submodelServiceBasUrl, new JwtAuthenticationTokenAuthRequestInterceptor(jwtAuthenticationToken));

                return submodelServiceClient;
            }
        }

        throw new IllegalArgumentException("Submodel endpoint '" + submodelEndpoint + "' not valid for submodel service");
    }

    public Optional<Submodel> getSubmodel() {
        try {
            var submodel = this.submodelService.getSubmodel();

            return Optional.of(submodel);
        } catch (Exception e) {
            LOG.debug("Submodel of Submodel Service '" + this.submodelServiceUrl + "' not found or failed to get submodel", e);
            return Optional.empty();
        }
    }

    public List<SubmodelElement> getSubmodelElements() {
        var submodelOptional = this.getSubmodel();
        if (submodelOptional.isPresent()) {
            var submodelElements = submodelOptional.get().getSubmodelElements();
            return submodelElements;
        }
        else {
            LOG.debug("Submodel of Submodel Service '" + this.submodelServiceUrl + "' not found, cannot get submodel elements");
            return List.of();
        }
    }

    public Map<String, Object> getSubmodelValues() {
        var submodelElementValues = new HashMap<String, Object>();
        var submodelElements = this.getSubmodelElements();

        for (var submodelElement : submodelElements) {
            if (submodelElement instanceof Property) {
                submodelElementValues.put(submodelElement.getIdShort(), ((Property)submodelElement).getValue());
            }
        }

        return submodelElementValues;
    }

    public OperationVariable[] invokeOperation(String idShortPath, OperationVariable[] input) throws ElementDoesNotExistException {
        return this.submodelService.invokeOperation(idShortPath, input);
    }
}

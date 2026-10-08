package org.eclipse.slm.aas.clients.shellrepository;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.digitaltwin.basyx.aasrepository.client.ConnectedAasRepository;
import org.eclipse.digitaltwin.basyx.aasrepository.client.internal.AssetAdministrationShellRepositoryApi;
import org.eclipse.digitaltwin.basyx.core.exceptions.CollidingIdentifierException;
import org.eclipse.digitaltwin.basyx.core.exceptions.CollidingSubmodelReferenceException;
import org.eclipse.digitaltwin.basyx.core.exceptions.ElementDoesNotExistException;
import org.eclipse.slm.aas.clients.utils.ClientUtils;
import org.eclipse.slm.aas.clients.auth.AuthRequestInterceptor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.Optional;

public class AasRepositoryClient {

    private static final Logger LOG = LoggerFactory.getLogger(AasRepositoryClient.class);

    private final ConnectedAasRepository connectedAasRepository;

    public AasRepositoryClient(String aasRepositoryUrl, AuthRequestInterceptor authRequestInterceptor) {
        this(aasRepositoryUrl, authRequestInterceptor, false);
    }

    public AasRepositoryClient(String aasRepositoryUrl,
                               AuthRequestInterceptor authRequestInterceptor,
                               boolean disableSslCertificateValidation) {
        this(aasRepositoryUrl, authRequestInterceptor, disableSslCertificateValidation, null, null);
    }

    /** Repository client with connect and read timeouts ({@code null} keeps the default). */
    public AasRepositoryClient(String aasRepositoryUrl,
                               AuthRequestInterceptor authRequestInterceptor,
                               boolean disableSslCertificateValidation,
                               Duration connectTimeout,
                               Duration readTimeout) {
        var apiClient = ClientUtils.getApiClient(aasRepositoryUrl, authRequestInterceptor,
                disableSslCertificateValidation, connectTimeout, readTimeout);
        var aasShellRepoApi = new AssetAdministrationShellRepositoryApi(apiClient);
        this.connectedAasRepository = new ConnectedAasRepository(aasRepositoryUrl, aasShellRepoApi);
    }

    public AasRepositoryClient(String aasRepositoryUrl) {
        this(aasRepositoryUrl, null);
    }

    public void createOrUpdateAas(AssetAdministrationShell aas) {
        try {
            this.connectedAasRepository.createAas(aas);
        } catch (CollidingIdentifierException e) {
            this.connectedAasRepository.updateAas(aas.getId(), aas);
        }
        catch (RuntimeException e) {
            LOG.error(e.getMessage());
        }
    }

    public Optional<AssetAdministrationShell> getAas(String aasId) {
        try {
            return Optional.ofNullable(this.connectedAasRepository.getAas(aasId));
        } catch (ElementDoesNotExistException e) {
            return Optional.empty();
        } catch (RuntimeException e) {
            LOG.debug("Error while retrieving AAS with id {}: {}", aasId, e.getMessage());
            return Optional.empty();
        }
    }

    public void addSubmodelReferenceToAas(String aasId, Submodel submodel) {
        this.addSubmodelReferenceToAas(aasId, submodel.getId());
    }

    public void addSubmodelReferenceToAas(String aasId, String smId) {
        try {
            var submodelReference = new DefaultReference.Builder()
                    .type(ReferenceTypes.MODEL_REFERENCE)
                    .keys(new DefaultKey.Builder()
                            .type(KeyTypes.SUBMODEL)
                            .value(smId).build())
                    .build();
            this.connectedAasRepository.addSubmodelReference(aasId, submodelReference);
        } catch (CollidingSubmodelReferenceException e) {
            LOG.debug("Submodel reference already exists");
        } catch (ElementDoesNotExistException e) {
            LOG.error("AAS with id {} does not exist", aasId);
        }
    }

    public void removeSubmodelReferenceFromAas(String aasId, String smId) {
        this.connectedAasRepository.removeSubmodelReference(aasId, smId);
    }

    public void deleteAAS(String aasId) {
        this.connectedAasRepository.deleteAas(aasId);
    }
}

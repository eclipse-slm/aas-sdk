package org.eclipse.slm.aas.testcontainers;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.utility.DockerImageName;

import java.util.Objects;

/**
 * Standalone BaSyx Submodel Service: serves exactly one submodel at {@code /submodel}, loaded from a JSON file
 * (a single Submodel in format "Normal", not an environment) when the container starts. Milestone-15 does not
 * implement PUT/PATCH/DELETE of the whole submodel, {@code $metadata} writes, {@code $reference}, {@code $path}
 * or operation invocation (without custom operation classes).
 */
public class SubmodelServiceTestContainer extends GenericContainer<SubmodelServiceTestContainer> {

    public static final String SERVICE_ALIAS = "sm-service";
    public static final int INTERNAL_PORT = 8081;
    public static final String IMAGE_NAME = BasyxImages.image("submodel-service");
    static final String SUBMODEL_FILE = "/application/submodel.json";

    private final String externalUrlHost;
    private final int externalUrlPort;

    private SubmodelServiceTestContainer(Builder builder) {
        super(DockerImageName.parse(IMAGE_NAME));

        this.externalUrlHost = builder.externalUrlHost;
        this.externalUrlPort = builder.externalUrlPort;

        withNetworkAliases(SERVICE_ALIAS);
        addFixedExposedPort(externalUrlPort, INTERNAL_PORT);
        withCopyToContainer(Transferable.of(builder.submodelJson), SUBMODEL_FILE);
        withEnv("SERVER_PORT", String.valueOf(INTERNAL_PORT));
        withEnv("BASYX_SUBMODELSERVICE_SUBMODEL_FILE", SUBMODEL_FILE);
        withEnv("BASYX_CORS_ALLOWED_ORIGINS", "*");
        withEnv("BASYX_CORS_ALLOWED_METHODS", "GET,POST,PATCH,DELETE,PUT,OPTIONS,HEAD");
        withEnv("MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE", "health,info");
        withEnv("MANAGEMENT_INFO_GIT_ENABLED", "false");
        waitingFor(Wait.forHttp("/actuator/health").forStatusCode(200));
    }

    /** Root URL of the service; the submodel is at {@code {url}/submodel}. */
    public String getExternalUrl() {
        return ExternalUrlSupport.buildUrl(externalUrlHost, externalUrlPort);
    }

    /**
     * @param submodelJson the submodel the service serves, as JSON in format "Normal"
     */
    public static Builder builder(String submodelJson) {
        return new Builder(submodelJson);
    }

    public static final class Builder {

        private final String submodelJson;
        private String externalUrlHost = "localhost";
        private int externalUrlPort = ExternalUrlSupport.reserveFreePort();

        private Builder(String submodelJson) {
            this.submodelJson = Objects.requireNonNull(submodelJson, "submodelJson");
        }

        public Builder withExternalUrlHost(String externalUrlHost) {
            this.externalUrlHost = ExternalUrlSupport.normalizeHost(externalUrlHost);
            return this;
        }

        public Builder withExternalUrlPort(int externalUrlPort) {
            ExternalUrlSupport.validatePort(externalUrlPort);
            this.externalUrlPort = externalUrlPort;
            return this;
        }

        public SubmodelServiceTestContainer build() {
            return new SubmodelServiceTestContainer(this);
        }
    }
}

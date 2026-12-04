package org.eclipse.slm.aas.testcontainers;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

/**
 * BaSyx AASX File Server (in-memory backend). Its milestone-15 image expects the {@code aasIds} and
 * {@code fileName} form fields Base64URL-encoded.
 */
public class AasxFileServerTestContainer extends GenericContainer<AasxFileServerTestContainer> {

    public static final String SERVICE_ALIAS = "aasx-file-server";
    public static final int INTERNAL_PORT = 8081;
    public static final String IMAGE_NAME = BasyxImages.image("aasxfileserver");

    private final String externalUrlHost;
    private final int externalUrlPort;

    public AasxFileServerTestContainer() {
        this(builder());
    }

    private AasxFileServerTestContainer(Builder builder) {
        super(DockerImageName.parse(IMAGE_NAME));

        this.externalUrlHost = builder.externalUrlHost;
        this.externalUrlPort = builder.externalUrlPort;

        withNetworkAliases(SERVICE_ALIAS);
        addFixedExposedPort(externalUrlPort, INTERNAL_PORT);
        withEnv("SERVER_PORT", String.valueOf(INTERNAL_PORT));
        withEnv("BASYX_BACKEND", "InMemory");
        withEnv("BASYX_CORS_ALLOWED_ORIGINS", "*");
        withEnv("BASYX_CORS_ALLOWED_METHODS", "GET,POST,PATCH,DELETE,PUT,OPTIONS,HEAD");
        withEnv("MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE", "health,info");
        withEnv("MANAGEMENT_INFO_GIT_ENABLED", "false");
        waitingFor(Wait.forHttp("/actuator/health").forStatusCode(200));
    }

    public String getExternalUrl() {
        return ExternalUrlSupport.buildUrl(externalUrlHost, externalUrlPort);
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private String externalUrlHost = "localhost";
        private int externalUrlPort = ExternalUrlSupport.reserveFreePort();

        private Builder() {
            // Builder factory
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

        public AasxFileServerTestContainer build() {
            return new AasxFileServerTestContainer(this);
        }
    }
}

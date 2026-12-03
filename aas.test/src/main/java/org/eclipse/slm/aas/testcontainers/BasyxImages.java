package org.eclipse.slm.aas.testcontainers;

/**
 * Pinned Eclipse BaSyx image version used by all test containers.
 * Keep in sync with the {@code basyx.version} property of the root POM.
 */
public final class BasyxImages {

    public static final String VERSION = "2.0.0-milestone-15";

    private BasyxImages() {
    }

    public static String image(String name) {
        return "eclipsebasyx/" + name + ":" + VERSION;
    }
}

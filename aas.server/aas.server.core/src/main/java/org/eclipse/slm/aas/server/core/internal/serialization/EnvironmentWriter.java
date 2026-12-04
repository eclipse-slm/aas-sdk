package org.eclipse.slm.aas.server.core.internal.serialization;

import org.eclipse.digitaltwin.aas4j.v3.model.Environment;

import java.util.List;

/**
 * Writes an environment in a format whose AAS4J module is optional ({@code aas4j-dataformat-xml},
 * {@code aas4j-dataformat-aasx}); obtained from {@link EnvironmentWriters}, which only loads an implementation if
 * its module is on the class path.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public interface EnvironmentWriter {

    /** A file of an AASX package: its path inside the package (the value of a File or a thumbnail) and content. */
    record PackagedFile(String path, byte[] content) {
    }

    /**
     * @param files the files to pack; ignored by formats without files
     */
    byte[] write(Environment environment, List<PackagedFile> files);
}

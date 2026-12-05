package org.eclipse.slm.aas.server.core.internal.serialization;

import org.eclipse.digitaltwin.aas4j.v3.dataformat.aasx.AASXSerializer;
import org.eclipse.digitaltwin.aas4j.v3.dataformat.aasx.InMemoryFile;
import org.eclipse.digitaltwin.aas4j.v3.dataformat.core.SerializationException;
import org.eclipse.digitaltwin.aas4j.v3.model.Environment;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

/**
 * The AASX package of an environment with AAS4J's {@link AASXSerializer}: the environment as XML plus the given
 * files under their paths (AAS4J also marks the default thumbnail of the first shell). Loaded by
 * {@link EnvironmentWriters} only if {@code aas4j-dataformat-aasx} is on the class path.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class AasxEnvironmentWriter implements EnvironmentWriter {

    @Override
    public byte[] write(Environment environment, List<PackagedFile> files) {
        var out = new ByteArrayOutputStream();
        try {
            new AASXSerializer().write(environment,
                    files.stream().map(f -> new InMemoryFile(f.content(), f.path())).toList(), out);
        } catch (SerializationException | IOException e) {
            throw new IllegalStateException("Cannot write the environment as AASX package", e);
        }
        return out.toByteArray();
    }
}

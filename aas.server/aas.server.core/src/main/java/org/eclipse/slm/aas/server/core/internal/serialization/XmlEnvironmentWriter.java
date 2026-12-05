package org.eclipse.slm.aas.server.core.internal.serialization;

import org.eclipse.digitaltwin.aas4j.v3.dataformat.core.SerializationException;
import org.eclipse.digitaltwin.aas4j.v3.dataformat.xml.XmlSerializer;
import org.eclipse.digitaltwin.aas4j.v3.model.Environment;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * The XML environment ({@code application/xml}) with AAS4J's {@link XmlSerializer}. Loaded by
 * {@link EnvironmentWriters} only if {@code aas4j-dataformat-xml} is on the class path.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class XmlEnvironmentWriter implements EnvironmentWriter {

    private final XmlSerializer serializer = new XmlSerializer();

    @Override
    public byte[] write(Environment environment, List<PackagedFile> files) {
        try {
            return serializer.write(environment).getBytes(StandardCharsets.UTF_8);
        } catch (SerializationException e) {
            throw new IllegalStateException("Cannot write the environment as XML", e);
        }
    }
}

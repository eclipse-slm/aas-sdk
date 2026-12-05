package org.eclipse.slm.aas.server.core.internal.serialization;

import java.util.Optional;

/**
 * The writers of the optional formats of {@code GET /serialization}, if their AAS4J modules are on the class path.
 * The implementations are loaded by name, so that the server core runs without the modules.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class EnvironmentWriters {

    private static final Optional<EnvironmentWriter> XML = load(
            "org.eclipse.digitaltwin.aas4j.v3.dataformat.xml.XmlSerializer",
            "org.eclipse.slm.aas.server.core.internal.serialization.XmlEnvironmentWriter");
    private static final Optional<EnvironmentWriter> AASX = load(
            "org.eclipse.digitaltwin.aas4j.v3.dataformat.aasx.AASXSerializer",
            "org.eclipse.slm.aas.server.core.internal.serialization.AasxEnvironmentWriter");

    private EnvironmentWriters() {
    }

    /** The XML writer, or empty without {@code aas4j-dataformat-xml}. */
    public static Optional<EnvironmentWriter> xml() {
        return XML;
    }

    /** The AASX writer, or empty without {@code aas4j-dataformat-aasx}. */
    public static Optional<EnvironmentWriter> aasx() {
        return AASX;
    }

    /** The writer {@code writerClass} if {@code requiredClass} can be loaded, otherwise empty. */
    static Optional<EnvironmentWriter> load(String requiredClass, String writerClass) {
        var loader = EnvironmentWriters.class.getClassLoader();
        try {
            Class.forName(requiredClass, false, loader);
            return Optional.of((EnvironmentWriter) Class.forName(writerClass, true, loader)
                    .getDeclaredConstructor().newInstance());
        } catch (ClassNotFoundException | LinkageError e) {
            return Optional.empty();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot create " + writerClass, e);
        }
    }
}

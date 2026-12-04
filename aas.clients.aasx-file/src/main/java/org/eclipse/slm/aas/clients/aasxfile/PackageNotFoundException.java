package org.eclipse.slm.aas.clients.aasxfile;

import org.eclipse.slm.aas.clients.core.error.NotFoundException;

/**
 * Thrown when the file server answers 404 to a request that addresses one package by id. Carries the requested
 * package id. Exactly these methods of {@link AasxFileClient} throw it: {@code getPackage}, both
 * {@code downloadPackage} methods, {@code putPackage} and {@code deletePackage}. {@code findPackage} turns it into an
 * empty result. The status and result requests of asynchronous uploads throw a plain {@link NotFoundException},
 * because there a 404 means an unknown or expired handle.
 */
public class PackageNotFoundException extends NotFoundException {

    private final String packageId;

    /**
     * @param packageId the (raw, not encoded) id of the package that was not found
     * @param source    the underlying 404 error; its status, messages and cause are preserved
     */
    public PackageNotFoundException(String packageId, NotFoundException source) {
        super("AASX package '" + packageId + "' not found", source);
        this.packageId = packageId;
    }

    /** @return the raw (not encoded) id of the package that was not found */
    public String getPackageId() {
        return packageId;
    }
}

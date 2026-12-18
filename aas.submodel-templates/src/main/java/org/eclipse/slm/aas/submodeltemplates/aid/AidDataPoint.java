package org.eclipse.slm.aas.submodeltemplates.aid;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * A data point of an interface: a value that can be read (and perhaps written) there, e.g. an OPC UA node, a Modbus
 * register or an MQTT topic. Protocol independent; {@code address} is interpreted by the protocol.
 *
 * @param idShort   idShort of the property in the AID, unique within the interface
 * @param address   where the value is, e.g. an OPC UA node id, a register or a topic; becomes the {@code href} of the form
 * @param valueType data type as in JSON schema ({@code string, number, integer, boolean}), {@code null} if unknown
 * @param unit      unit of the value, {@code null} for none
 * @param writable  whether the value can be written
 */
public record AidDataPoint(String idShort, String address, String valueType, String unit, boolean writable) {

    private static final Pattern ID_SHORT = Pattern.compile("[A-Za-z][A-Za-z0-9_]{0,63}");

    public AidDataPoint {
        Objects.requireNonNull(idShort, "idShort");
        Objects.requireNonNull(address, "address");
        if (!ID_SHORT.matcher(idShort).matches()) {
            throw new IllegalArgumentException("Invalid data point idShort: " + idShort);
        }
        if (address.isBlank()) {
            throw new IllegalArgumentException("address must not be blank");
        }
        if (valueType != null && !valueType.matches("string|number|integer|boolean")) {
            throw new IllegalArgumentException("valueType must be string, number, integer or boolean: " + valueType);
        }
    }
}

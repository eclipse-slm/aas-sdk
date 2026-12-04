package org.eclipse.slm.aas.clients.core.valueonly;

import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

class XsdValuesTest {

    private static final IdShortPath PATH = IdShortPath.root().key("Coll").key("P");

    @ParameterizedTest(name = "{1} {0} -> {2}")
    @CsvSource(delimiter = '|', quoteCharacter = '\'', value = {
            "hello                                   | STRING               | '\"hello\"'",
            "5000                                    | INT                  | 5000",
            "9007199254740993                        | LONG                 | 9007199254740993",
            "126789675432332938792837429837429837429 | INTEGER              | 126789675432332938792837429837429837429",
            "100000.00                               | DECIMAL              | 100000.00",
            "234.567e8                               | DOUBLE               | 23456700000",
            "-0.0                                    | FLOAT                | 0.0",
            "255                                     | UNSIGNED_BYTE        | 255",
            "+7                                      | POSITIVE_INTEGER     | 7",
            "true                                    | BOOLEAN              | true",
            "1                                       | BOOLEAN              | true",
            "0                                       | BOOLEAN              | false",
            "2000-01-01T14:23:00.66372+14:00         | DATE_TIME            | '\"2000-01-01T14:23:00.66372+14:00\"'",
            "2000-01-01                              | DATE                 | '\"2000-01-01\"'",
            "P30D                                    | DURATION             | '\"P30D\"'",
            "--04                                    | GMONTH               | '\"--04\"'",
            "6b756d6f77617368657265                  | HEX_BINARY           | '\"6b756d6f77617368657265\"'",
            "SGVsbG8=                                | BASE64BINARY         | '\"SGVsbG8=\"'",
            "urn:example:1                           | ANY_URI              | '\"urn:example:1\"'"})
    void writesTheJsonTypeOfTheValueType(String lexical, DataTypeDefXsd type, String json) {
        assertThat(XsdValues.toJson(lexical, type, PATH, "Property value").toJson()).isEqualTo(json);
    }

    @Test
    void writesNullForMissingValuesAndTextWithoutValueType() {
        assertThat(XsdValues.toJson(null, DataTypeDefXsd.INT, PATH, "Property value").isNull()).isTrue();
        assertThat(XsdValues.toJson("5", null, PATH, "Property value")).isEqualTo(ValueNode.text("5"));
    }

    @ParameterizedTest(name = "{1} {0}")
    @CsvSource(delimiter = '|', quoteCharacter = '"', value = {
            "abc  | INT     | 'abc' is not a valid xs:int",
            "1.5  | INT     | '1.5' is not a valid xs:int",
            "yes  | BOOLEAN | 'yes' is not a valid xs:boolean",
            "INF  | DOUBLE  | cannot be written as a JSON number",
            "NaN  | FLOAT   | cannot be written as a JSON number",
            "1e2x | DECIMAL | is not a valid xs:decimal"})
    void rejectsValuesThatHaveNoJsonForm(String lexical, DataTypeDefXsd type, String message) {
        assertThatThrownBy(() -> XsdValues.toJson(lexical, type, PATH, "Property value"))
                .isInstanceOf(ValueOnlyMappingException.class)
                .hasMessageStartingWith("At 'Coll.P': Property value")
                .hasMessageContaining(message)
                .extracting(e -> ((ValueOnlyMappingException) e).getIdShortPath()).isEqualTo("Coll.P");
    }

    @ParameterizedTest(name = "{1} {0} -> {2}")
    @CsvSource(delimiter = '|', quoteCharacter = '\'', value = {
            "5000                                    | INT        | 5000",
            "1E+2                                    | INT        | 100",
            "5000.0                                  | INT        | 5000",
            "5000.00                                 | LONG       | 5000",
            "-0.0                                    | INT        | 0",
            "1.5E+3                                  | SHORT      | 1500",
            "126789675432332938792837429837429837429.0 | INTEGER  | 126789675432332938792837429837429837429",
            "'\" 5000 \"'                            | INT        | 5000",
            "'\" 2.5 \"'                             | DECIMAL    | 2.5",
            "'\" true \"'                            | BOOLEAN    | true",
            "126789675432332938792837429837429837429 | INTEGER    | 126789675432332938792837429837429837429",
            "100000.00                               | DECIMAL    | 100000.00",
            "1E+300                                  | DOUBLE     | 1E+300",
            "2.5                                     | FLOAT      | 2.5",
            "true                                    | BOOLEAN    | true",
            "'\"5000\"'                              | INT        | 5000",
            "'\"INF\"'                               | DOUBLE     | INF",
            "'\"1\"'                                 | BOOLEAN    | 1",
            "'\"2000-01-01\"'                        | DATE       | 2000-01-01",
            "'\"hello\"'                             | STRING     | hello"})
    void readsTheLexicalForm(String json, DataTypeDefXsd type, String lexical) {
        assertThat(XsdValues.fromJson(ValueNode.parse(json), type, PATH, "Property value")).isEqualTo(lexical);
    }

    @Test
    void readsNullAsNoValue() {
        assertThat(XsdValues.fromJson(ValueNode.nullValue(), DataTypeDefXsd.INT, PATH, "Property value")).isNull();
    }

    @ParameterizedTest(name = "{1} {0}")
    @CsvSource(delimiter = '|', quoteCharacter = '\'', value = {
            "42           | STRING  | is a number, which does not fit valueType xs:string",
            "true         | INT     | is a boolean, which does not fit valueType xs:int",
            "1.5          | LONG    | 1.5 is not an integer, but valueType is xs:long",
            "5000.5       | INT     | 5000.5 is not an integer, but valueType is xs:int",
            "1E-1000      | INTEGER | is not an integer, but valueType is xs:integer",
            "300.0        | BYTE    | '''300.0'' is out of range for xs:byte'",
            "'\"5000.0\"' | INT     | '''5000.0'' is not a valid xs:int'",
            "'\"5E+3\"'   | INT     | '''5E+3'' is not a valid xs:int'",
            "'{\"a\":1}'  | STRING  | is an object",
            "[1]          | INT     | is a list",
            "'\"abc\"'    | INT     | is not a valid xs:int",
            "'\"maybe\"'  | BOOLEAN | is not a valid xs:boolean"})
    void rejectsJsonThatDoesNotFitTheValueType(String json, DataTypeDefXsd type, String message) {
        assertThatThrownBy(() -> XsdValues.fromJson(ValueNode.parse(json), type, PATH, "Property value"))
                .isInstanceOf(ValueOnlyMappingException.class)
                .hasMessageContaining(message);
    }

    @Test
    void namesTypesInSpecSpelling() {
        assertThat(XsdValues.name(DataTypeDefXsd.DATE_TIME)).isEqualTo("xs:dateTime");
        assertThat(XsdValues.name(DataTypeDefXsd.ANY_URI)).isEqualTo("xs:anyURI");
        assertThat(XsdValues.name(null)).isEqualTo("(none)");
    }

    @Test
    void exceptionNamesTheRoot() {
        var exception = new ValueOnlyMappingException("", "boom");

        assertThat(exception).hasMessage("At the root: boom");
        assertThat(exception.getIdShortPath()).isEmpty();
    }

    @ParameterizedTest(name = "{1} {0}")
    @CsvSource(delimiter = '|', value = {
            "300                  | BYTE                 | xs:byte [-128, 127]",
            "-129                 | BYTE                 | xs:byte [-128, 127]",
            "32768                | SHORT                | xs:short",
            "2147483648           | INT                  | xs:int",
            "-9223372036854775809 | LONG                 | xs:long",
            "256                  | UNSIGNED_BYTE        | xs:unsignedByte [0, 255]",
            "65536                | UNSIGNED_SHORT       | xs:unsignedShort",
            "-1                   | UNSIGNED_INT         | xs:unsignedInt [0, 4294967295]",
            "4294967296           | UNSIGNED_INT         | xs:unsignedInt",
            "18446744073709551616 | UNSIGNED_LONG        | xs:unsignedLong",
            "0                    | POSITIVE_INTEGER     | xs:positiveInteger [1, *]",
            "-1                   | NON_NEGATIVE_INTEGER | xs:nonNegativeInteger [0, *]",
            "0                    | NEGATIVE_INTEGER     | xs:negativeInteger [*, -1]",
            "1                    | NON_POSITIVE_INTEGER | xs:nonPositiveInteger [*, 0]"})
    void rejectsIntegersOutsideTheRangeOfTheValueType(String value, DataTypeDefXsd type, String range) {
        assertThatThrownBy(() -> XsdValues.toJson(value, type, PATH, "Property value"))
                .isInstanceOf(ValueOnlyMappingException.class)
                .hasMessageStartingWith("At 'Coll.P': Property value '" + value + "' is out of range for " + range);
        assertThatThrownBy(() -> XsdValues.fromJson(ValueNode.parse(value), type, PATH, "Property value"))
                .isInstanceOf(ValueOnlyMappingException.class)
                .hasMessageContaining("is out of range for " + range);
        assertThatThrownBy(() -> XsdValues.fromJson(ValueNode.text(value), type, PATH, "Property value"))
                .isInstanceOf(ValueOnlyMappingException.class)
                .hasMessageContaining("is out of range for " + range);
    }

    @ParameterizedTest(name = "{1} {0}")
    @CsvSource(delimiter = '|', value = {
            "-128                 | BYTE",
            "127                  | BYTE",
            "-32768               | SHORT",
            "32767                | SHORT",
            "-2147483648          | INT",
            "2147483647           | INT",
            "-9223372036854775808 | LONG",
            "9223372036854775807  | LONG",
            "0                    | UNSIGNED_BYTE",
            "255                  | UNSIGNED_BYTE",
            "65535                | UNSIGNED_SHORT",
            "4294967295           | UNSIGNED_INT",
            "0                    | UNSIGNED_LONG",
            "18446744073709551615 | UNSIGNED_LONG",
            "1                    | POSITIVE_INTEGER",
            "0                    | NON_NEGATIVE_INTEGER",
            "-1                   | NEGATIVE_INTEGER",
            "0                    | NON_POSITIVE_INTEGER",
            "-99999999999999999999999 | INTEGER"})
    void acceptsTheBoundariesOfTheValueType(String value, DataTypeDefXsd type) {
        assertThat(XsdValues.toJson(value, type, PATH, "Property value").toJson()).isEqualTo(value);
        assertThat(XsdValues.fromJson(ValueNode.parse(value), type, PATH, "Property value")).isEqualTo(value);
        assertThat(XsdValues.fromJson(ValueNode.text(value), type, PATH, "Property value")).isEqualTo(value);
    }

    @ParameterizedTest(name = "{1} \"{0}\"")
    @CsvSource(delimiter = '|', quoteCharacter = '\'', value = {
            "1e2      | INT",
            "1.0      | INT",
            "1.       | LONG",
            "0x10     | INTEGER",
            "1 2      | INT",
            "''       | INT",
            "+        | INT",
            "1e2      | DECIMAL",
            "1.5E3    | DECIMAL",
            ".        | DECIMAL",
            "1.2.3    | DECIMAL",
            "''       | DECIMAL"})
    void rejectsLexicalFormsThatTheValueTypeDoesNotAllow(String lexical, DataTypeDefXsd type) {
        assertThatThrownBy(() -> XsdValues.toJson(lexical, type, PATH, "Property value"))
                .isInstanceOf(ValueOnlyMappingException.class)
                .hasMessageContaining("is not a valid " + XsdValues.name(type));
        assertThatThrownBy(() -> XsdValues.fromJson(ValueNode.text(lexical), type, PATH, "Property value"))
                .isInstanceOf(ValueOnlyMappingException.class)
                .hasMessageContaining("is not a valid " + XsdValues.name(type));
    }

    @ParameterizedTest(name = "{1} \"{0}\" -> {2}")
    @CsvSource(delimiter = '|', value = {
            "+7       | INTEGER | 7",
            "007      | INT     | 7",
            "-0       | INT     | 0",
            "1.       | DECIMAL | 1",
            ".5       | DECIMAL | 0.5",
            "+.5      | DECIMAL | 0.5",
            "-1.50    | DECIMAL | -1.50",
            "1.5E3    | DOUBLE  | 1500",
            ".5e-1    | FLOAT   | 0.05"})
    void acceptsLexicalFormsThatTheValueTypeAllows(String lexical, DataTypeDefXsd type, String json) {
        assertThat(XsdValues.toJson(lexical, type, PATH, "Property value").toJson()).isEqualTo(json);
    }

    @Test
    void rejectsNumbersWithHugeExponentsOrTooManyDigitsFast() {
        assertTimeoutPreemptively(Duration.ofSeconds(2), () -> {
            for (var type : List.of(DataTypeDefXsd.DOUBLE, DataTypeDefXsd.FLOAT)) {
                assertThatThrownBy(() -> XsdValues.toJson("1e100000000", type, PATH, "Property value"))
                        .isInstanceOf(ValueOnlyMappingException.class).hasMessageContaining("exponent");
                assertThatThrownBy(() -> XsdValues.fromJson(ValueNode.text("1e-100000000"), type, PATH, "Property value"))
                        .isInstanceOf(ValueOnlyMappingException.class).hasMessageContaining("exponent");
            }
            assertThatThrownBy(() -> XsdValues.toJson("0." + "0".repeat(2000) + "1", DataTypeDefXsd.DECIMAL, PATH,
                    "Property value")).isInstanceOf(ValueOnlyMappingException.class);
            assertThatThrownBy(() -> XsdValues.fromJson(ValueNode.text("1".repeat(100_000)), DataTypeDefXsd.INTEGER,
                    PATH, "Property value")).isInstanceOf(ValueOnlyMappingException.class).hasMessageContaining("too long");
        });
        assertThat(XsdValues.toJson("1e999", DataTypeDefXsd.DOUBLE, PATH, "Property value").toJson()).isEqualTo("1E+999");
    }
}

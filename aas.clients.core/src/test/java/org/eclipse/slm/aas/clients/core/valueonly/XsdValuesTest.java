package org.eclipse.slm.aas.clients.core.valueonly;

import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
            "5000.0                                  | INT        | 5000",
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
}

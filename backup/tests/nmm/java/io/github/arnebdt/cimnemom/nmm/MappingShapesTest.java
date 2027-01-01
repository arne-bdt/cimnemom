package io.github.arnebdt.cimnemom.nmm;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.arnebdt.cimnemom.nmm.model.SuppliedProfile;
import java.util.List;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.shacl.ShaclValidator;
import org.apache.jena.shacl.Shapes;
import org.apache.jena.sparql.core.DatasetGraphFactory;
import org.apache.jena.update.UpdateAction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** Each rule of the supplied shapes finds its error, and finds nothing in a correct mapping. */
class MappingShapesTest {

    private static final String PREFIXES = """
            PREFIX cim: <http://iec.ch/TC57/CIM100#> PREFIX xsd: <http://www.w3.org/2001/XMLSchema#>
            PREFIX tsm: <https://github.com/SOPTIM/cimnemom/time-series-mapping#> PREFIX : <http://example.org/>
            """;
    /** A sum of two providers for one load, an area with two loads, and a switch. */
    private static final String CORRECT = PREFIXES + """
            :plans a tsm:TimeSeriesProvider ; cim:IdentifiedObject.name "PLANS" ; tsm:TimeSeriesProvider.group "forecast" .
            :solar a tsm:TimeSeriesProvider ; cim:IdentifiedObject.name "SOLAR" ; tsm:TimeSeriesProvider.group "forecast" .
            :s1 a tsm:TimeSeries ; cim:IdentifiedObject.name "LF.1" ; tsm:TimeSeries.TimeSeriesProvider :plans ; tsm:TimeSeries.minimumCoverage 0.95 ; tsm:TimeSeries.maximumAge "PT30H"^^xsd:duration .
            :s2 a tsm:TimeSeries ; cim:IdentifiedObject.name "PV.1" ; tsm:TimeSeries.TimeSeriesProvider :solar .
            :s3 a tsm:TimeSeries ; cim:IdentifiedObject.name "AREA" ; tsm:TimeSeries.TimeSeriesProvider :plans .
            :s4 a tsm:TimeSeries ; cim:IdentifiedObject.name "SWITCH" ; tsm:TimeSeries.TimeSeriesProvider :plans .
            :t1 a tsm:NumberTarget ; tsm:TimeSeriesTarget.TimeSeries :s1 ; tsm:TimeSeriesTarget.IdentifiedObject :load1 ; tsm:TimeSeriesTarget.PropertyReference cim:EnergyConsumer.p ;
              tsm:TimeSeriesTarget.profile "SSH" ; tsm:NumberTarget.rule tsm:TimeSeriesRule.mean ; tsm:NumberTarget.share 1.0 ; tsm:NumberTarget.unit "MW" ; tsm:NumberTarget.factor 1.0 ; tsm:NumberTarget.parts 2 .
            :t2 a tsm:NumberTarget ; tsm:TimeSeriesTarget.TimeSeries :s2 ; tsm:TimeSeriesTarget.IdentifiedObject :load1 ; tsm:TimeSeriesTarget.PropertyReference cim:EnergyConsumer.p ;
              tsm:TimeSeriesTarget.profile "SSH" ; tsm:NumberTarget.rule tsm:TimeSeriesRule.mean ; tsm:NumberTarget.share 1.0 ; tsm:NumberTarget.unit "kW" ; tsm:NumberTarget.factor -0.001 ; tsm:NumberTarget.parts 2 .
            :t3 a tsm:NumberTarget ; tsm:TimeSeriesTarget.TimeSeries :s3 ; tsm:TimeSeriesTarget.IdentifiedObject :load2 ; tsm:TimeSeriesTarget.PropertyReference cim:EnergyConsumer.p ;
              tsm:TimeSeriesTarget.profile "SSH" ; tsm:NumberTarget.rule tsm:TimeSeriesRule.mean ; tsm:NumberTarget.share 0.6666 ; tsm:NumberTarget.unit "MW" ; tsm:NumberTarget.factor 1.0 .
            :t4 a tsm:NumberTarget ; tsm:TimeSeriesTarget.TimeSeries :s3 ; tsm:TimeSeriesTarget.IdentifiedObject :load3 ; tsm:TimeSeriesTarget.PropertyReference cim:EnergyConsumer.p ;
              tsm:TimeSeriesTarget.profile "SSH" ; tsm:NumberTarget.rule tsm:TimeSeriesRule.mean ; tsm:NumberTarget.share 0.3333 ; tsm:NumberTarget.unit "MW" ; tsm:NumberTarget.factor 1.0 .
            :b1 a tsm:BooleanTarget ; tsm:TimeSeriesTarget.TimeSeries :s4 ; tsm:TimeSeriesTarget.IdentifiedObject :switch ; tsm:TimeSeriesTarget.PropertyReference cim:Switch.open ;
              tsm:TimeSeriesTarget.profile "SSH" ; tsm:BooleanTarget.conversion tsm:BooleanConversion.not .
            :load1 cim:IdentifiedObject.name "1" . :load2 cim:IdentifiedObject.name "2" . :load3 cim:IdentifiedObject.name "3" . :switch cim:IdentifiedObject.name "4" .
            """;
    private static final Shapes SHAPES = Shapes.parse(read(SuppliedProfile.of("TimeSeriesMapping").shapes().replace("CIM_NAMESPACE", "http://iec.ch/TC57/CIM100#")));

    private static Graph read(String text) {
        var graph = GraphMemFactory.createDefaultGraph();
        RDFParser.fromString(text, Lang.TURTLE).parse(graph);
        return graph;
    }

    private static List<String> examine(Graph data) {
        return ShaclValidator.get().validate(SHAPES, data).getEntries().stream().map(entry -> entry.severity().level().getLocalName() + " " + entry.message()).distinct().sorted().toList();
    }

    // [utest->dsn~supplied-profiles~1]
    @Test
    void aCorrectMappingHasOnlyANoteAboutTheSum() {
        assertThat(examine(read(CORRECT))).singleElement().asString().startsWith("Info").contains("adds the values of 2");
    }

    private static Arguments set(String subject, String property, String value, String message) {
        return Arguments.of("DELETE { " + subject + " " + property + " ?old } INSERT { " + subject + " " + property + " " + value + " } WHERE { " + subject + " " + property + " ?old }", message);
    }

    private static Arguments delete(String subject, String property, String message) {
        return Arguments.of("DELETE WHERE { " + subject + " " + property + " ?old }", message);
    }

    static Stream<Arguments> errors() {
        return Stream.of(
                delete(":plans", "tsm:TimeSeriesProvider.group", "Violation A provider must have one group."),
                set(":plans", "tsm:TimeSeriesProvider.group", "\"two words\"", "Violation A provider must have one group."),
                delete(":plans", "cim:IdentifiedObject.name", "Violation A provider and a time series must have one name."),
                delete(":s1", "cim:IdentifiedObject.name", "Violation A provider and a time series must have one name."),
                set(":s3", "cim:IdentifiedObject.name", "\"LF.1\"", "Violation The provider has two objects for the time series "),
                delete(":s1", "tsm:TimeSeries.TimeSeriesProvider", "Violation A time series must have one provider."),
                set(":s1", "tsm:TimeSeries.minimumCoverage", "95.0", "Violation The minimum coverage must be"),
                set(":s1", "tsm:TimeSeries.maximumAge", "\"PT0H\"^^xsd:duration", "Violation The maximum age must be"),
                delete(":t1", "tsm:TimeSeriesTarget.TimeSeries", "Violation A target must have one time series."),
                delete(":t1", "tsm:TimeSeriesTarget.IdentifiedObject", "Violation A target must have one object."),
                delete(":b1", "tsm:TimeSeriesTarget.PropertyReference", "Violation A target must have one property."),
                delete(":b1", "tsm:TimeSeriesTarget.profile", "Violation A target must have the short name of one profile."),
                delete(":t1", "tsm:NumberTarget.rule", "Violation A number must have one rule"),
                set(":t1", "tsm:NumberTarget.share", "0.0", "Violation A number must have one share"),
                set(":t1", "tsm:NumberTarget.factor", "0.0", "Violation A number must have one factor"),
                set(":t1", "tsm:NumberTarget.factor", "0", "Violation A number must have one factor"),
                delete(":t1", "tsm:NumberTarget.unit", "Violation A number must have the unit"),
                set(":t3", "tsm:NumberTarget.unit", "\"kW\"", "Violation A different target of the same time series has the unit"),
                set(":t1", "tsm:NumberTarget.rule", "tsm:TimeSeriesRule.last", "Violation All targets of one property in the same group must have the same rule."),
                set(":t2", "tsm:TimeSeriesTarget.TimeSeries", ":s1", "Violation A different target connects the same time series with the same property."),
                delete(":b1", "tsm:BooleanTarget.conversion", "Violation A target for true or false must have one conversion"),
                Arguments.of("INSERT { :b2 ?p ?o } WHERE { :b1 ?p ?o }", "Violation A property with true or false can have only one target in a group."),
                set(":t3", "tsm:NumberTarget.share", "0.5", "Warning The sum of the shares for the property"),
                set(":t3", "tsm:NumberTarget.share", "0.7", "Violation The sum of the shares for the property"),
                delete(":load1", "cim:IdentifiedObject.name", "Warning The object <http://example.org/load1> has no name in the data."),
                delete(":t1", "tsm:NumberTarget.parts", "Violation The property has 2 targets, but this target tells a different number of parts."),
                Arguments.of("DELETE WHERE { :t2 ?p ?o }", "Violation The property has 1 targets, but this target tells a different number of parts."));
    }

    // [utest->dsn~supplied-profiles~1]
    @ParameterizedTest(name = "{1}")
    @MethodSource("errors")
    void eachRuleFindsItsError(String change, String message) {
        var data = read(CORRECT);
        UpdateAction.parseExecute(PREFIXES + change, DatasetGraphFactory.wrap(data));
        assertThat(examine(data)).anyMatch(text -> text.startsWith(message));
    }
}

package io.github.arnebdt.cimnemom.core.server;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.deser.jdk.StringDeserializer;
import tools.jackson.databind.deser.std.StdScalarDeserializer;
import tools.jackson.databind.ext.javatime.deser.InstantDeserializer;
import tools.jackson.databind.module.SimpleModule;

/** What is correct in each request: a list has no null, and the database can keep each text and each time. */
@Configuration
class JsonRules {

    private static final Instant FIRST = Instant.parse("0001-01-01T00:00:00Z");
    private static final Instant LAST = Instant.parse("9999-12-31T00:00:00Z");

    @Bean
    JsonMapperBuilderCustomizer rules() {
        var types = new SimpleModule().addDeserializer(String.class, new Text()).addDeserializer(Instant.class, new Time());
        return builder -> builder.addModule(types).changeDefaultNullHandling(present -> present.withOverrides(JsonSetter.Value.forContentNulls(Nulls.FAIL)));
    }

    private static final class Text extends StdScalarDeserializer<String> {

        private Text() {
            super(String.class);
        }

        @Override
        public String deserialize(JsonParser parser, DeserializationContext context) {
            var text = StringDeserializer.instance.deserialize(parser, context);
            if (text != null && text.indexOf('\0') >= 0) {
                throw context.weirdStringException(text, String.class, "PostgreSQL cannot keep U+0000");
            }
            return text;
        }
    }

    private static final class Time extends StdScalarDeserializer<Instant> {

        private Time() {
            super(Instant.class);
        }

        @Override
        public Instant deserialize(JsonParser parser, DeserializationContext context) {
            var time = InstantDeserializer.INSTANT.deserialize(parser, context);
            if (time != null && (time.isBefore(FIRST) || time.isAfter(LAST) || !time.equals(time.truncatedTo(ChronoUnit.MICROS)))) {
                throw context.weirdStringException(time.toString(), Instant.class, "PostgreSQL keeps microseconds, and a year has four digits");
            }
            return time;
        }
    }
}

package io.github.arnebdt.cimnemom.web;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import org.apache.jena.riot.Lang;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.util.MimeTypeUtils;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;

/** Selects the format of a response and of a request. */
public final class Formats {

    /** The formats for RDF data in a request. JSON-LD is not in the list, because it can load data from other servers. */
    private static final List<Lang> INPUT = List.of(Lang.TURTLE, Lang.NTRIPLES, Lang.RDFXML);

    private Formats() {
    }

    /** Select the format that the client prefers. */
    public static Lang accept(String accept, List<Lang> offered) throws HttpMediaTypeNotAcceptableException {
        if (accept == null || accept.isBlank()) {
            return offered.getFirst();
        }
        List<MediaType> wanted;
        try {
            wanted = new ArrayList<>(MediaType.parseMediaTypes(accept));
        } catch (InvalidMediaTypeException e) {
            throw new HttpMediaTypeNotAcceptableException(e.getMessage());
        }
        MimeTypeUtils.sortBySpecificity(wanted);
        wanted.sort(Comparator.comparingDouble(MediaType::getQualityValue).reversed());
        for (var type : wanted) {
            for (var lang : offered) {
                if (type.getQualityValue() > 0 && names(lang).stream().anyMatch(type::includes)) {
                    return lang;
                }
            }
        }
        throw new HttpMediaTypeNotAcceptableException(offered.stream().map(Formats::mediaType).toList());
    }

    private static List<MediaType> names(Lang lang) {
        return Stream.concat(Stream.of(lang.getHeaderString()), lang.getAltContentTypes().stream())
                .map(MediaType::parseMediaType).toList();
    }

    public static MediaType mediaType(Lang lang) {
        return MediaType.parseMediaType(lang.getHeaderString());
    }

    /** Find the format of RDF data in a request. Without a content type, the data is Turtle. */
    public static Lang input(MediaType type) throws HttpMediaTypeNotSupportedException {
        if (type == null) {
            return Lang.TURTLE;
        }
        return INPUT.stream().filter(lang -> names(lang).stream().anyMatch(type::equalsTypeAndSubtype)).findFirst()
                .orElseThrow(() -> new HttpMediaTypeNotSupportedException(type, INPUT.stream().map(Formats::mediaType).toList()));
    }
}

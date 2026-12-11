package org.protege.editor.owl.model.io.jsonld;

import com.github.jsonldjava.core.JsonLdOptions;
import com.github.jsonldjava.core.JsonLdProcessor;
import com.github.jsonldjava.core.RDFDataset;
import com.github.jsonldjava.utils.JsonUtils;

import java.io.InputStream;

/** Test-only reference for the former draft-to-RDF-to-expanded conversion. */
final class LegacyJsonLdDraft {
    private LegacyJsonLdDraft() {
    }

    static Object read(InputStream draft, JsonLdPreferences prefs) throws Exception {
        RDFDataset dataset = (RDFDataset) JsonLdProcessor.toRDF(JsonUtils.fromInputStream(draft), new JsonLdOptions());
        JsonLdOptions options = new JsonLdOptions();
        options.setUseNativeTypes(prefs.isUseNativeTypes());
        options.setUseRdfType(prefs.isUseRdfType());
        return JsonLdProcessor.fromRDF(dataset, options, RDFDataset.class::cast);
    }
}

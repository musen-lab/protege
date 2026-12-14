package com.github.jsonldjava.core;

import com.github.jsonldjava.utils.JsonLdUrl;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Compacts and flattens internally generated documents with a save-local IRI cache.
 *
 * This adapter lives beside the bundled jsonld-java 0.13.6 classes because Context's
 * compaction hook is package-private. It delegates term selection to that implementation;
 * value-independent calls on the parsed, unchanging context are memoized, and identifier
 * prefix candidates are indexed rather than found by scanning every term. Keep the
 * equivalence tests when upgrading the bundled library. No library classes are replaced.
 */
public final class MemoizedJsonLdCompactor {

    private MemoizedJsonLdCompactor() {
    }

    /**
     * Compacts an already-expanded RDF representation, including any blank-node
     * embedding. Callers normalize input before entry; this step does not expand again.
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> compact(Object expanded, Map<String, Object> context,
                                             JsonLdOptions options) throws JsonLdError {
        MemoizedContext active = indexedContext(context, options);
        Object compacted = new JsonLdApi(options).compact(active, null, expanded, options.getCompactArrays());
        // Same wrapping as JsonLdProcessor.compact, for our generated context.
        if (compacted instanceof List) {
            List<?> nodes = (List<?>) compacted;
            Map<String, Object> root = new LinkedHashMap<>();
            if (!nodes.isEmpty()) {
                root.put(active.compactIri("@graph", true), nodes);
            }
            compacted = root;
        }
        Map<String, Object> result = (Map<String, Object>) compacted;
        if (result != null && !context.isEmpty()) {
            result.put("@context", context);
        }
        return result;
    }

    /** Keeps the library's flattening algorithm and replaces only its final context compaction. */
    public static Object flatten(Object input, Map<String, Object> context,
                                 JsonLdOptions options) throws JsonLdError {
        List<?> flattened = (List<?>) JsonLdProcessor.flatten(input, null, options);
        // The bundled processor returns an empty array without context or graph wrapping.
        if (flattened.isEmpty()) {
            return flattened;
        }
        MemoizedContext active = indexedContext(context, options);
        Object compacted = new JsonLdApi(options).compact(active, null, flattened, options.getCompactArrays());
        Map<String, Object> result = new LinkedHashMap<>();
        if (!context.isEmpty()) {
            result.put("@context", context);
        }
        // Flattened output always keeps an array, including a singleton graph. Use the
        // same non-vocabulary graph-key selection as JsonLdProcessor.flatten 0.13.6.
        result.put(active.compactIri("@graph"), compacted instanceof List
                ? compacted : new ArrayList<>(Collections.singletonList(compacted)));
        return result;
    }

    private static MemoizedContext indexedContext(Map<String, Object> context, JsonLdOptions options) {
        if (Context.class.getClassLoader() != MemoizedJsonLdCompactor.class.getClassLoader()) {
            throw new IllegalStateException("JSON-LD context optimization requires jsonld-java "
                    + "to be inlined into the OWL editor bundle (the same runtime package)");
        }
        MemoizedContext active = (MemoizedContext) new MemoizedContext(options).parse(context);
        active.indexDefinitions(context);
        return active;
    }

    private static final class MemoizedContext extends Context {

        private static final long serialVersionUID = 1L;

        private final Map<String, String> identifiers = new HashMap<>();
        private final Map<String, String> vocabulary = new HashMap<>();
        private final Map<String, String> reverseIdentifiers = new HashMap<>();
        private final Map<String, String> reverseVocabulary = new HashMap<>();
        private final Map<List<Object>, String> literals = new HashMap<>();
        private final Map<String, Object> definitions = new LinkedHashMap<>();
        private final PrefixNode prefixes = new PrefixNode();

        MemoizedContext(JsonLdOptions options) {
            super(options);
        }

        void indexDefinitions(Map<String, Object> context) {
            for (String term : context.keySet()) {
                if (term.startsWith("@")) {
                    continue;
                }
                Map<String, Object> definition = getTermDefinition(term);
                definitions.put(term, definition);
                if (term.contains(":") || definition == null || !(definition.get("@id") instanceof String)) {
                    continue;
                }
                String iri = (String) definition.get("@id");
                PrefixNode node = prefixes;
                for (int i = 0; i < iri.length(); i++) {
                    node = node.children.computeIfAbsent(iri.charAt(i), key -> new PrefixNode());
                }
                node.terms.add(term);
            }
        }

        private String compactWithoutTerm(String iri, Object value, boolean relativeToVocab) {
            if (iri == null) {
                return null;
            }
            // Context.compactIri step 3. A missing inverse entry means no term can
            // be selected, but @vocab suffixes still take precedence over prefixes.
            Object vocab = get("@vocab");
            if (relativeToVocab && vocab instanceof String && iri.startsWith((String) vocab)
                    && !iri.equals(vocab)) {
                String suffix = iri.substring(((String) vocab).length());
                if (!definitions.containsKey(suffix)) {
                    return suffix;
                }
            }
            String best = null;
            PrefixNode node = prefixes;
            // Context.compactIri steps 5-8. Stop before
            // the end: an exact term definition is not a prefix of itself. Let the
            // library apply its shortest/least and candidate-collision rules.
            for (int i = 0; i < iri.length() - 1; i++) {
                node = node.children.get(iri.charAt(i));
                if (node == null) {
                    break;
                }
                for (String term : node.terms) {
                    String candidate = term + ":" + iri.substring(i + 1);
                    best = Context._iriCompactionStep5point4(iri, value, best, candidate, definitions);
                }
            }
            return best != null ? best : relativeToVocab ? iri : JsonLdUrl.removeBase(get("@base"), iri);
        }

        @Override
        String compactIri(String iri, Object value, boolean relativeToVocab, boolean reverse) {
            if (iri == null) {
                return null;
            }
            // Without an inverse entry, neither nodes nor lists nor literals can
            // select a term. Preserve the value-dependent prefix-collision rule,
            // but avoid the library's full term scan for each property value.
            if (value != null && (!relativeToVocab || !getInverse().containsKey(iri))) {
                return compactWithoutTerm(iri, value, relativeToVocab);
            }
            if (value instanceof Map && ((Map<?, ?>) value).containsKey("@value")) {
                Map<?, ?> literal = (Map<?, ?>) value;
                // Term selection inspects literal metadata, never its lexical text or
                // native JSON value. Keep absent language/type distinct from explicit null.
                List<Object> key = Arrays.asList(iri, relativeToVocab, reverse,
                        literal.containsKey("@language"), literal.get("@language"),
                        literal.containsKey("@type"), literal.get("@type"), literal.containsKey("@index"));
                String compact = literals.get(key);
                if (compact == null) {
                    compact = super.compactIri(iri, value, relativeToVocab, reverse);
                    literals.put(key, compact);
                }
                return compact;
            }
            // Node and list term choices depend on their values; delegate those calls.
            if (value != null) {
                return super.compactIri(iri, value, relativeToVocab, reverse);
            }
            Map<String, String> cache = relativeToVocab
                    ? (reverse ? reverseVocabulary : vocabulary)
                    : (reverse ? reverseIdentifiers : identifiers);
            String compact = cache.get(iri);
            if (compact == null) {
                // Flattened graphs contain many distinct blank-node references. Even
                // their first lookup must avoid a scan through all class definitions.
                compact = relativeToVocab && getInverse().containsKey(iri)
                        ? super.compactIri(iri, null, true, reverse)
                        : compactWithoutTerm(iri, null, relativeToVocab);
                cache.put(iri, compact);
            }
            return compact;
        }
    }

    private static final class PrefixNode {
        private final Map<Character, PrefixNode> children = new HashMap<>();
        private final List<String> terms = new ArrayList<>();
    }
}

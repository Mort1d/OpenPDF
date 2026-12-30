package org.openpdf.text.pdf;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Merges the /OCProperties dictionaries ("layers", optional content groups) of the documents that are
 * copied to one output, so that every layer keeps the initial visibility it has in its own document.
 */
final class MergedLayers {

    private static final PdfName BASE_STATE = new PdfName("BaseState");
    private static final PdfName CONFIGS = new PdfName("Configs");

    private final List<PdfDictionary> documents = new ArrayList<>();

    /**
     * Adds the layers of a document.
     *
     * @param ocProperties the /OCProperties of the document, with references to the objects of the output
     */
    void add(PdfDictionary ocProperties) {
        documents.add(ocProperties);
    }

    /**
     * Returns the /OCProperties of the output.
     *
     * @return the dictionary, which is unchanged for a single document, or null when no document has layers
     */
    PdfDictionary toOcProperties() {
        if (documents.size() < 2) {
            return documents.isEmpty() ? null : documents.get(0);
        }
        PdfDictionary merged = new PdfDictionary();
        PdfDictionary mergedConfig = new PdfDictionary();
        Set<PdfObject> intents = new LinkedHashSet<>();
        for (PdfDictionary document : documents) {
            append(merged, PdfName.OCGS, document.getAsArray(PdfName.OCGS));
            append(merged, CONFIGS, document.getAsArray(CONFIGS));
            PdfDictionary config = document.getAsDict(PdfName.D);
            if (config == null) {
                config = new PdfDictionary();
            }
            for (PdfName key : List.of(PdfName.NAME, PdfName.CREATOR, PdfName.LISTMODE)) {
                if (!mergedConfig.contains(key)) {
                    mergedConfig.put(key, config.get(key));
                }
            }
            for (PdfName key : List.of(PdfName.ORDER, PdfName.RBGROUPS, PdfName.LOCKED, PdfName.AS)) {
                append(mergedConfig, key, config.getAsArray(key));
            }
            append(mergedConfig, PdfName.OFF, hiddenLayers(document, config));
            intents.addAll(intents(config));
        }
        if (!intents.equals(Set.of(PdfName.VIEW))) {
            mergedConfig.put(PdfName.INTENT, new PdfArray(new ArrayList<>(intents)));
        }
        merged.put(PdfName.D, mergedConfig);
        return merged;
    }

    /**
     * Returns the layers that are initially hidden. The /BaseState of a document would apply to the layers
     * of all documents, so the layers that it hides are listed instead.
     */
    private static PdfArray hiddenLayers(PdfDictionary document, PdfDictionary config) {
        PdfArray layers = document.getAsArray(PdfName.OCGS);
        if (layers == null || !PdfName.OFF.equals(config.getAsName(BASE_STATE))) {
            return config.getAsArray(PdfName.OFF);
        }
        PdfArray shown = config.getAsArray(PdfName.ON);
        PdfArray hidden = new PdfArray();
        for (PdfObject layer : layers.getElements()) {
            if (shown == null || !shown.contains(layer)) {
                hidden.add(layer);
            }
        }
        return hidden;
    }

    /**
     * Returns the intents of the layers that a configuration applies to, /View by default.
     */
    private static List<PdfObject> intents(PdfDictionary config) {
        PdfObject intent = config.getDirectObject(PdfName.INTENT);
        if (intent instanceof PdfArray names) {
            return names.getElements();
        }
        return List.of(intent instanceof PdfName ? intent : PdfName.VIEW);
    }

    private static void append(PdfDictionary target, PdfName key, PdfArray added) {
        if (added == null || added.isEmpty()) {
            return;
        }
        PdfArray array = target.getAsArray(key);
        if (array == null) {
            array = new PdfArray();
            target.put(key, array);
        }
        added.getElements().forEach(array::add);
    }
}

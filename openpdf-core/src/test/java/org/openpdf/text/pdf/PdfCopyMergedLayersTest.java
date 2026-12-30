package org.openpdf.text.pdf;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openpdf.text.Document;

/**
 * A document that is merged with other documents keeps its layers, so its hidden layers stay hidden.
 */
class PdfCopyMergedLayersTest {

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void hiddenLayerStaysHiddenBeforeDocumentWithoutLayers(boolean smart) throws IOException {
        PdfReader merged = merge(smart, new PdfReader(layers("A")), new PdfReader(withoutLayers()));

        assertThat(names(merged, PdfName.OCGS)).containsExactlyInAnyOrder("A shown", "A hidden");
        assertThat(names(merged, PdfName.OFF)).containsExactly("A hidden");
        assertThat(hiddenOnPage(merged, 1)).containsExactly("A hidden");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void layersOfAllDocumentsAreKept(boolean smart) throws IOException {
        PdfReader merged = merge(smart, new PdfReader(layers("A")), new PdfReader(withoutLayers()),
                new PdfReader(layers("B")));

        assertThat(names(merged, PdfName.OCGS))
                .containsExactlyInAnyOrder("A shown", "A hidden", "B shown", "B hidden");
        assertThat(names(merged, PdfName.ORDER)).containsExactly("A shown", "A hidden", "B shown", "B hidden");
        assertThat(names(merged, PdfName.OFF)).containsExactly("A hidden", "B hidden");
        assertThat(names(merged, PdfName.LOCKED)).containsExactly("A shown", "B shown");
        PdfDictionary config = merged.getCatalog().getAsDict(PdfName.OCPROPERTIES).getAsDict(PdfName.D);
        assertThat(config.getAsArray(PdfName.RBGROUPS).size()).isEqualTo(2);
        assertThat(config.getAsArray(PdfName.AS).size()).isEqualTo(2);
        assertThat(config.getAsString(PdfName.NAME)).hasToString("Default");
        assertThat(hiddenOnPage(merged, 1)).containsExactly("A hidden");
        assertThat(hiddenOnPage(merged, 3)).containsExactly("B hidden");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void layersInIndirectObjectsAreKept(boolean smart) throws IOException {
        PdfReader first = new PdfReader(layers("A"));
        PdfDictionary properties = first.getCatalog().getAsDict(PdfName.OCPROPERTIES);
        PdfDictionary config = properties.getAsDict(PdfName.D);
        config.put(PdfName.OFF, first.addPdfObject(config.get(PdfName.OFF)));
        properties.put(PdfName.D, first.addPdfObject(config));
        properties.put(PdfName.OCGS, first.addPdfObject(properties.get(PdfName.OCGS)));
        first.getCatalog().put(PdfName.OCPROPERTIES, first.addPdfObject(properties));

        PdfReader merged = merge(smart, first, new PdfReader(layers("B")));

        assertThat(names(merged, PdfName.OCGS))
                .containsExactlyInAnyOrder("A shown", "A hidden", "B shown", "B hidden");
        assertThat(names(merged, PdfName.OFF)).containsExactly("A hidden", "B hidden");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void layersOfDocumentAreAddedOnce(boolean smart) throws IOException {
        PdfReader first = new PdfReader(layers("A"));
        PdfReader second = new PdfReader(withoutLayers());
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        Document document = new Document();
        PdfCopy copy = create(smart, document, bytes);
        document.open();
        copy.addPage(copy.getImportedPage(first, 1));
        copy.addPage(copy.getImportedPage(second, 1));
        copy.addPage(copy.getImportedPage(first, 1));
        document.close();

        PdfReader merged = new PdfReader(bytes.toByteArray());
        assertThat(names(merged, PdfName.OCGS)).containsExactlyInAnyOrder("A shown", "A hidden");
        assertThat(names(merged, PdfName.OFF)).containsExactly("A hidden");
        assertThat(hiddenOnPage(merged, 3)).containsExactly("A hidden");
    }

    /**
     * A /BaseState or /Intent in the configuration of one document must not change the layers of the others.
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void configurationOfDocumentDoesNotChangeOtherDocuments(boolean first) throws IOException {
        PdfReader special = new PdfReader(layers("A"));
        PdfDictionary properties = special.getCatalog().getAsDict(PdfName.OCPROPERTIES);
        PdfDictionary config = properties.getAsDict(PdfName.D);
        config.put(new PdfName("BaseState"), special.addPdfObject(PdfName.OFF));
        config.put(PdfName.ON, new PdfArray(config.getAsArray(PdfName.ORDER).getAsIndirectObject(0)));
        config.remove(PdfName.OFF);
        config.put(PdfName.INTENT, special.addPdfObject(new PdfName("Design")));
        PdfReader other = new PdfReader(layers("B"));

        PdfReader merged = first ? merge(false, special, other) : merge(false, other, special);

        assertThat(names(merged, PdfName.OFF)).containsExactlyInAnyOrder("A hidden", "B hidden");
        PdfDictionary mergedConfig = merged.getCatalog().getAsDict(PdfName.OCPROPERTIES).getAsDict(PdfName.D);
        assertThat(mergedConfig.contains(new PdfName("BaseState"))).isFalse();
        assertThat(mergedConfig.getAsArray(PdfName.INTENT).getElements())
                .containsExactlyInAnyOrder(PdfName.VIEW, new PdfName("Design"));
    }

    @Test
    void configurationThatRefersToItselfIsCopied() throws IOException {
        PdfReader damaged = new PdfReader(layers("A"));
        PdfDictionary properties = damaged.getCatalog().getAsDict(PdfName.OCPROPERTIES);
        PRIndirectReference reference = damaged.addPdfObject(properties);
        damaged.getCatalog().put(PdfName.OCPROPERTIES, reference);
        properties.put(PdfName.D, reference);

        PdfReader merged = merge(false, damaged, new PdfReader(layers("B")));

        assertThat(names(merged, PdfName.OFF)).containsExactly("B hidden");
    }

    @Test
    void equalFormsKeepTheLayerOfTheirDocument() throws IOException {
        PdfReader merged = merge(true, new PdfReader(formWithLayer(false)), new PdfReader(formWithLayer(true)));

        int hiddenLayer = layerOfForm(merged, 1);
        int shownLayer = layerOfForm(merged, 2);
        PdfArray off = merged.getCatalog().getAsDict(PdfName.OCPROPERTIES).getAsDict(PdfName.D)
                .getAsArray(PdfName.OFF);
        assertThat(off.size()).isEqualTo(1);
        assertThat(off.getAsIndirectObject(0).getNumber()).isEqualTo(hiddenLayer).isNotEqualTo(shownLayer);
    }

    private static PdfCopy create(boolean smart, Document document, ByteArrayOutputStream bytes) {
        return smart ? new PdfSmartCopy(document, bytes) : new PdfCopy(document, bytes);
    }

    /**
     * Merges the first pages of documents and frees every reader as soon as its page is copied.
     */
    private static PdfReader merge(boolean smart, PdfReader... readers) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        Document document = new Document();
        PdfCopy copy = create(smart, document, bytes);
        document.open();
        for (PdfReader reader : readers) {
            copy.addPage(copy.getImportedPage(reader, 1));
            copy.freeReader(reader);
        }
        document.close();
        return new PdfReader(bytes.toByteArray());
    }

    private static byte[] layers(String prefix) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        Document document = new Document();
        PdfWriter writer = PdfWriter.getInstance(document, bytes);
        document.open();
        PdfLayer shown = new PdfLayer(prefix + " shown", writer);
        shown.setPrint("Print", true);
        PdfLayer hidden = new PdfLayer(prefix + " hidden", writer);
        hidden.setOn(false);
        writer.lockLayer(shown);
        writer.addOCGRadioGroup(List.of(shown, hidden));
        PdfContentByte content = writer.getDirectContent();
        for (PdfLayer layer : List.of(shown, hidden)) {
            content.beginLayer(layer);
            content.rectangle(100, 100, 50, 50);
            content.fill();
            content.endLayer();
        }
        document.close();
        return bytes.toByteArray();
    }

    private static byte[] formWithLayer(boolean on) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        Document document = new Document();
        PdfWriter writer = PdfWriter.getInstance(document, bytes);
        document.open();
        PdfLayer layer = new PdfLayer("Watermark", writer);
        layer.setOn(on);
        PdfTemplate form = writer.getDirectContent().createTemplate(50, 50);
        form.beginLayer(layer);
        form.rectangle(0, 0, 50, 50);
        form.fill();
        form.endLayer();
        writer.getDirectContent().addTemplate(form, 100, 100);
        document.close();
        return bytes.toByteArray();
    }

    /**
     * Returns the object number of the layer in the only form of a page.
     */
    private static int layerOfForm(PdfReader reader, int page) {
        PdfDictionary forms = reader.getPageN(page).getAsDict(PdfName.RESOURCES).getAsDict(PdfName.XOBJECT);
        PdfDictionary form = forms.getAsStream(forms.getKeys().iterator().next());
        PdfDictionary layers = form.getAsDict(PdfName.RESOURCES).getAsDict(PdfName.PROPERTIES);
        return layers.getAsIndirectObject(layers.getKeys().iterator().next()).getNumber();
    }

    private static byte[] withoutLayers() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        Document document = new Document();
        PdfWriter writer = PdfWriter.getInstance(document, bytes);
        document.open();
        writer.getDirectContent().rectangle(100, 100, 50, 50);
        writer.getDirectContent().fill();
        document.close();
        return bytes.toByteArray();
    }

    /**
     * Returns the names of the layers in an array of /OCProperties or of its default configuration.
     */
    private static List<String> names(PdfReader reader, PdfName key) {
        PdfDictionary properties = reader.getCatalog().getAsDict(PdfName.OCPROPERTIES);
        assertThat(properties).as("/OCProperties").isNotNull();
        PdfDictionary parent = PdfName.OCGS.equals(key) ? properties : properties.getAsDict(PdfName.D);
        PdfArray layers = parent.getAsArray(key);
        List<String> names = new ArrayList<>();
        for (int i = 0; i < layers.size(); i++) {
            names.add(layers.getAsDict(i).getAsString(PdfName.NAME).toUnicodeString());
        }
        return names;
    }

    /**
     * Returns the names of the layers of a page that are the same objects as the ones in /OFF.
     */
    private static List<String> hiddenOnPage(PdfReader reader, int page) {
        PdfArray off = reader.getCatalog().getAsDict(PdfName.OCPROPERTIES).getAsDict(PdfName.D)
                .getAsArray(PdfName.OFF);
        PdfDictionary layers = reader.getPageN(page).getAsDict(PdfName.RESOURCES).getAsDict(PdfName.PROPERTIES);
        List<String> names = new ArrayList<>();
        for (PdfName key : layers.getKeys()) {
            int number = ((PdfIndirectReference) layers.get(key)).getNumber();
            for (int i = 0; i < off.size(); i++) {
                if (off.getAsIndirectObject(i).getNumber() == number) {
                    names.add(layers.getAsDict(key).getAsString(PdfName.NAME).toUnicodeString());
                }
            }
        }
        return names;
    }
}

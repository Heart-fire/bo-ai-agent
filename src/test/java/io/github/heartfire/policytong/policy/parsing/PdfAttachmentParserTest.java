package io.github.heartfire.policytong.policy.parsing;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PdfAttachmentParserTest {
    private final PdfAttachmentParser parser = new PdfAttachmentParser();

    @Test
    void parsesTextPagesWithPageLocations() throws Exception {
        byte[] pdf = pdf(List.of(
                "First page policy text with enough characters for local extraction.",
                "Second page policy text also has enough characters for extraction."));
        ParsedAttachment parsed = parser.parse(pdf, "notice.pdf");
        assertEquals(PdfAttachmentParser.RECIPE, parsed.recipe());
        assertEquals("notice", parsed.title());
        assertTrue(parsed.blocks().stream().anyMatch(b -> b.location().equals("pdf:p1")));
        assertTrue(parsed.blocks().stream().anyMatch(b -> b.location().equals("pdf:p2")));
        assertTrue(parsed.blocks().stream().allMatch(b -> b.kind().equals("PARAGRAPH")));
        assertEquals(2, parsed.metadata().get("pageCount"));
        assertFalse(parsed.metadata().containsKey("scanKind"));
    }

    @Test
    void pureScanPdfNeedsExternalParse() throws Exception {
        byte[] pdf = pdf(List.of("", ""));
        var error = assertThrows(AttachmentParseException.class, () -> parser.parse(pdf, "scan.pdf"));
        assertEquals(AttachmentParseException.Kind.NEEDS_EXTERNAL_PARSE, error.kind());
        assertEquals("PURE_SCAN", error.metadata().get("scanKind"));
        assertEquals(2, error.metadata().get("pageCount"));
    }

    @Test
    void mixedPdfIsHandledAsWholeDocument() throws Exception {
        byte[] pdf = pdf(List.of(
                "This text page is long enough but must not be published on its own.",
                ""));
        var error = assertThrows(AttachmentParseException.class, () -> parser.parse(pdf, "mixed.pdf"));
        assertEquals(AttachmentParseException.Kind.NEEDS_EXTERNAL_PARSE, error.kind());
        assertEquals("MIXED_SCAN", error.metadata().get("scanKind"));
        @SuppressWarnings("unchecked")
        List<Integer> chars = (List<Integer>) error.metadata().get("pageTextChars");
        assertEquals(2, chars.size());
        assertTrue(chars.get(0) >= PdfAttachmentParser.MIN_CHARS_PER_PAGE);
        assertTrue(chars.get(1) < PdfAttachmentParser.MIN_CHARS_PER_PAGE);
    }

    @Test
    void shortTextPageBelowThresholdIsTreatedAsScan() throws Exception {
        byte[] pdf = pdf(List.of("page 1", "Another full sentence that exceeds twenty characters easily."));
        var error = assertThrows(AttachmentParseException.class, () -> parser.parse(pdf, "short.pdf"));
        assertEquals(AttachmentParseException.Kind.NEEDS_EXTERNAL_PARSE, error.kind());
        assertEquals("MIXED_SCAN", error.metadata().get("scanKind"));
    }

    @Test
    void encryptedPdfIsRejected() throws Exception {
        PDDocument document = new PDDocument();
        PDPage page = new PDPage();
        document.addPage(page);
        try (PDPageContentStream stream = new PDPageContentStream(document, page)) {
            stream.beginText();
            stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
            stream.newLineAtOffset(50, 700);
            stream.showText("Encrypted policy text that is long enough for extraction but should never publish.");
            stream.endText();
        }
        AccessPermission permission = new AccessPermission();
        StandardProtectionPolicy protection = new StandardProtectionPolicy("owner-secret", "user-secret", permission);
        protection.setEncryptionKeyLength(128);
        document.protect(protection);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        document.save(out);
        document.close();
        var error = assertThrows(AttachmentParseException.class, () -> parser.parse(out.toByteArray(), "locked.pdf"));
        assertEquals(AttachmentParseException.Kind.REJECTED, error.kind());
    }

    @Test
    void corruptedBytesAreRejectedNotThrownAsInfrastructureFailure() throws Exception {
        byte[] junk = "%PDF-1.4\nnot really a pdf".getBytes(StandardCharsets.ISO_8859_1);
        var error = assertThrows(AttachmentParseException.class, () -> parser.parse(junk, "broken.pdf"));
        assertEquals(AttachmentParseException.Kind.REJECTED, error.kind());
    }

    @Test
    void registryRoutesPdfAndRejectsUnsupportedType() throws Exception {
        var registry = new AttachmentParserRegistry(List.of(parser));
        assertSame(parser, registry.parserFor("application/pdf"));
        var error = assertThrows(AttachmentParseException.class, () -> registry.parserFor("image/png"));
        assertEquals(AttachmentParseException.Kind.UNSUPPORTED, error.kind());
        assertThrows(IllegalStateException.class, () -> new AttachmentParserRegistry(List.of(parser, new PdfAttachmentParser())));
    }

    private static byte[] pdf(List<String> pages) throws Exception {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (String text : pages) {
                PDPage page = new PDPage();
                document.addPage(page);
                if (!text.isEmpty()) {
                    try (PDPageContentStream stream = new PDPageContentStream(document, page)) {
                        stream.beginText();
                        stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                        stream.newLineAtOffset(50, 700);
                        stream.showText(text);
                        stream.endText();
                    }
                }
            }
            document.save(out);
            return out.toByteArray();
        }
    }
}

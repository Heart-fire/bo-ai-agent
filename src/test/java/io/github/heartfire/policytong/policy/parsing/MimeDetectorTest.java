package io.github.heartfire.policytong.policy.parsing;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class MimeDetectorTest {
    @Test
    void detectsPdfFromMagicBytesEvenWhenDeclaredTypeIsWrong() {
        byte[] pdf = "%PDF-1.4\n1 0 obj\n<<>>\nendobj\ntrailer\n<<>>\n%%EOF".getBytes(StandardCharsets.ISO_8859_1);
        assertEquals("application/pdf", MimeDetector.detect(pdf, "attachment.bin"));
        assertEquals("application/pdf", MimeDetector.detect(pdf, "attachment.bin", "text/html"));
    }

    @Test
    void usesFileNameHintForZipBasedOfficeFormats() {
        byte[] zip = {(byte) 0x50, 0x4B, 0x03, 0x04, 0x14, 0x00, 0x00, 0x00};
        assertEquals("application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                MimeDetector.detect(zip, "notice.docx"));
    }

    @Test
    void fallsBackToDeclaredTypeOnlyWhenBytesCannotDecide() {
        assertEquals("application/pdf", MimeDetector.detect(new byte[0], "unknown.bin", "application/pdf; charset=binary"));
        assertNull(MimeDetector.detect(new byte[0], null, null));
    }

    @Test
    void normalizeStripsParametersAndLowercases() {
        assertEquals("application/pdf", MimeDetector.normalize(" Application/PDF ; charset=utf-8"));
        assertNull(MimeDetector.normalize("  "));
    }
}

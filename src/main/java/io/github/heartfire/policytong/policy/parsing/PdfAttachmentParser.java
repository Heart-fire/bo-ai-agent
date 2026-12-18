package io.github.heartfire.policytong.policy.parsing;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 文本层 PDF 的本地解析器。任意一页文本量不足即整份转外部解析，
 * 不做文本页与扫描页的混合发布，保证页序与引用位置一致。
 */
public final class PdfAttachmentParser implements AttachmentParser {
    public static final String RECIPE = "pdf-pdfbox-v1";
    public static final int MIN_CHARS_PER_PAGE = 20;
    private static final Set<String> MIME_TYPES = Set.of("application/pdf", "application/x-pdf");

    @Override
    public String recipe() {
        return RECIPE;
    }

    @Override
    public Set<String> mimeTypes() {
        return MIME_TYPES;
    }

    @Override
    public ParsedAttachment parse(byte[] content, String fileName) throws IOException, AttachmentParseException {
        if (content == null || content.length == 0) {
            throw new AttachmentParseException(AttachmentParseException.Kind.REJECTED, "PDF 内容为空");
        }
        PDDocument document;
        try {
            document = Loader.loadPDF(content);
        } catch (InvalidPasswordException e) {
            throw new AttachmentParseException(AttachmentParseException.Kind.REJECTED, "PDF 已加密，需人工核对后再处理");
        } catch (IOException e) {
            if (e.getMessage() != null && e.getMessage().toLowerCase(java.util.Locale.ROOT).contains("password")) {
                throw new AttachmentParseException(AttachmentParseException.Kind.REJECTED, "PDF 已加密，需人工核对后再处理");
            }
            throw new AttachmentParseException(AttachmentParseException.Kind.REJECTED, "PDF 无法读取或已损坏");
        }
        try (document) {
            if (document.isEncrypted()) {
                throw new AttachmentParseException(AttachmentParseException.Kind.REJECTED, "PDF 已加密，需人工核对后再处理");
            }
            int pages = document.getNumberOfPages();
            if (pages <= 0) {
                throw new AttachmentParseException(AttachmentParseException.Kind.REJECTED, "PDF 没有可解析页面");
            }
            List<String> pageTexts = new ArrayList<>(pages);
            List<Integer> pageChars = new ArrayList<>(pages);
            int scannedPages = 0;
            for (int page = 1; page <= pages; page++) {
                String text = extractPage(document, page);
                pageTexts.add(text);
                int chars = nonWhitespaceCount(text);
                pageChars.add(chars);
                if (chars < MIN_CHARS_PER_PAGE) {
                    scannedPages++;
                }
            }
            String title = titleOf(document, fileName);
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("mimeType", "application/pdf");
            metadata.put("pageCount", pages);
            metadata.put("pageTextChars", List.copyOf(pageChars));
            metadata.put("minCharsPerPage", MIN_CHARS_PER_PAGE);
            if (scannedPages > 0) {
                metadata.put("scannedPages", scannedPages);
                metadata.put("scanKind", scannedPages == pages ? "PURE_SCAN" : "MIXED_SCAN");
                String reason = scannedPages == pages
                        ? "PDF 为扫描件，整份等待外部版面解析"
                        : "PDF 含 " + scannedPages + " 页扫描/低文本页，整份等待外部版面解析";
                throw new AttachmentParseException(AttachmentParseException.Kind.NEEDS_EXTERNAL_PARSE, reason, metadata);
            }
            List<HtmlPolicyParser.Block> blocks = new ArrayList<>();
            for (int page = 1; page <= pages; page++) {
                String pageText = normalizeText(pageTexts.get(page - 1));
                if (pageText.isEmpty()) {
                    continue;
                }
                for (String paragraph : paragraphs(pageText)) {
                    AttachmentBlockSupport.appendText(blocks, "PARAGRAPH", paragraph,
                            "pdf:p" + page, AttachmentBlockSupport.MAX_BLOCK_CHARS);
                }
            }
            if (blocks.isEmpty()) {
                throw new AttachmentParseException(AttachmentParseException.Kind.REJECTED, "PDF 未提取到有效文本", metadata);
            }
            String hash = ParsedAttachment.hash(title, blocks);
            return new ParsedAttachment(title, hash, RECIPE, blocks, metadata);
        }
    }

    private static String extractPage(PDDocument document, int page) throws IOException {
        PDFTextStripper stripper = new PDFTextStripper();
        stripper.setSortByPosition(true);
        stripper.setStartPage(page);
        stripper.setEndPage(page);
        return stripper.getText(document);
    }

    private static String titleOf(PDDocument document, String fileName) {
        var information = document.getDocumentInformation();
        String title = information == null ? null : information.getTitle();
        if (title != null && !title.isBlank()) {
            return title.strip();
        }
        return ParsedAttachment.fileTitle(fileName);
    }

    static int nonWhitespaceCount(String text) {
        if (text == null) {
            return 0;
        }
        int count = 0;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            if (!Character.isWhitespace(cp) && !Character.isSpaceChar(cp)) {
                count++;
            }
        }
        return count;
    }

    private static String normalizeText(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("\r\n", "\n").replace('\r', '\n').replace('\u0000', ' ')
                .replaceAll("[\\p{Cntrl}&&[^\\n\\t]]", " ").strip();
    }

    private static List<String> paragraphs(String text) {
        String[] parts = text.split("\\n\\s*\\n+");
        if (parts.length == 1) {
            parts = text.split("\\n+");
        }
        List<String> result = new ArrayList<>();
        for (String part : parts) {
            String value = part.strip();
            if (!value.isEmpty()) {
                result.add(value);
            }
        }
        return result;
    }
}

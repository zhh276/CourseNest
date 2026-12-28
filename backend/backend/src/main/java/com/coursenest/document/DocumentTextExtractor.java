package com.coursenest.document;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.ooxml.POIXMLException;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFShape;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.apache.poi.xslf.usermodel.XSLFTable;
import org.apache.poi.xslf.usermodel.XSLFTableCell;
import org.apache.poi.xslf.usermodel.XSLFTextShape;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * PDF / PPTX / DOCX 统一文本抽取（成员B）。
 *
 * <p>每个文本块都带 locationLabel（第 N 页 / 第 N 段 / 表 N 第 R 行第 C 列），
 * 供回答引用回溯原文。抽取不到文本时返回 emptyText=true，调用方按“需 OCR”处理；
 * 解析异常统一收敛为 ExtractResult.failure，保证单个文件失败不阻塞同批其他文件。</p>
 */
@Component
public class DocumentTextExtractor {

    public record TextBlock(String text, String blockType, String headingPath, String locationLabel) {}

    public record ExtractResult(
            boolean success,
            boolean emptyText,
            String message,
            List<TextBlock> blocks
    ) {
        public static ExtractResult ok(List<TextBlock> blocks, boolean emptyText, String message) {
            return new ExtractResult(true, emptyText, message, blocks);
        }

        public static ExtractResult failure(String message) {
            return new ExtractResult(false, false, message, List.of());
        }
    }

    private static final Pattern HEADING_NO = Pattern.compile("(\\d+)");

    /** 按文件扩展名选择解析器；未知扩展名直接失败，不尝试内容嗅探。 */
    public ExtractResult extract(Path file, String originalName) {
        String name = originalName == null ? file.getFileName().toString() : originalName;
        String lower = name.toLowerCase(Locale.ROOT);
        try {
            if (lower.endsWith(".pdf")) return extractPdf(file);
            if (lower.endsWith(".docx")) return extractDocx(file);
            if (lower.endsWith(".pptx")) return extractPptx(file);
            return ExtractResult.failure("不支持的文件类型，仅支持 PDF / DOCX / PPTX");
        } catch (Exception exception) {
            return ExtractResult.failure("解析失败：" + rootMessage(exception));
        }
    }

    private ExtractResult extractPdf(Path file) throws IOException {
        try (PDDocument document = Loader.loadPDF(file.toFile())) {
            if (document.isEncrypted()) {
                return ExtractResult.failure("文档已加密，无法解析");
            }
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            int pages = document.getNumberOfPages();
            // 一次性抽取全文再按分页符拆分：逐页调用 getText 会让 PDFBox 每页重复遍历整份文档，
            // 页数越多开销呈平方增长，直接影响「十页以内中位数 ≤ 2 分钟」的解析指标。
            String[] pageTexts = stripper.getText(document).split("\f", -1);
            List<TextBlock> blocks = new ArrayList<>();
            int chars = 0;
            for (int page = 1; page <= pages; page++) {
                String text = page <= pageTexts.length ? pageTexts[page - 1].trim() : "";
                chars += text.length();
                blocks.add(new TextBlock(text, "PAGE_TEXT", "", "第 " + page + " 页"));
            }
            return ExtractResult.ok(blocks, chars == 0,
                    "抽取 " + pages + " 页 / " + chars + " 字符");
        }
    }

    private ExtractResult extractDocx(Path file) throws IOException {
        try (InputStream in = java.nio.file.Files.newInputStream(file);
             XWPFDocument document = new XWPFDocument(in)) {
            String[] headingPath = new String[10];
            int paragraphNo = 0;
            int tableNo = 0;
            int chars = 0;
            List<TextBlock> blocks = new ArrayList<>();
            for (IBodyElement element : document.getBodyElements()) {
                if (element instanceof XWPFParagraph paragraph) {
                    paragraphNo++;
                    String text = paragraph.getText().trim();
                    if (text.isEmpty()) continue;
                    int level = headingLevel(paragraph.getStyle());
                    String path = "";
                    if (level > 0) {
                        headingPath[level] = text;
                        for (int i = 1; i <= level; i++) {
                            if (headingPath[i] != null && !headingPath[i].isEmpty()) {
                                path = path.isEmpty() ? headingPath[i] : path + " > " + headingPath[i];
                            }
                        }
                        for (int i = level + 1; i < headingPath.length; i++) headingPath[i] = null;
                    } else {
                        for (int i = headingPath.length - 1; i >= 1; i--) {
                            if (headingPath[i] != null && !headingPath[i].isEmpty()) {
                                path = headingPath[i];
                                break;
                            }
                        }
                    }
                    chars += text.length();
                    blocks.add(new TextBlock(text, level > 0 ? "HEADING" : "PARAGRAPH",
                            path, "第 " + paragraphNo + " 段"));
                } else if (element instanceof XWPFTable table) {
                    tableNo++;
                    int rowNo = 0;
                    for (XWPFTableRow row : table.getRows()) {
                        rowNo++;
                        int colNo = 0;
                        for (XWPFTableCell cell : row.getTableCells()) {
                            colNo++;
                            String text = cell.getText().trim();
                            if (text.isEmpty()) continue;
                            chars += text.length();
                            blocks.add(new TextBlock(text, "TABLE_CELL", "",
                                    "表 " + tableNo + " 第 " + rowNo + " 行第 " + colNo + " 列"));
                        }
                    }
                }
            }
            return ExtractResult.ok(blocks, chars == 0,
                    "抽取 " + blocks.size() + " 个文本块 / " + chars + " 字符");
        }
    }

    private ExtractResult extractPptx(Path file) throws IOException {
        try (InputStream in = java.nio.file.Files.newInputStream(file);
             XMLSlideShow slideshow = new XMLSlideShow(in)) {
            int slideNo = 0;
            int chars = 0;
            List<TextBlock> blocks = new ArrayList<>();
            for (XSLFSlide slide : slideshow.getSlides()) {
                slideNo++;
                int shapeNo = 0;
                for (XSLFShape shape : slide.getShapes()) {
                    shapeNo++;
                    if (shape instanceof XSLFTable table) {
                        int rowNo = 0;
                        for (org.apache.poi.xslf.usermodel.XSLFTableRow row : table.getRows()) {
                            rowNo++;
                            int colNo = 0;
                            for (XSLFTableCell cell : row.getCells()) {
                                colNo++;
                                String text = cell.getText().trim();
                                if (text.isEmpty()) continue;
                                chars += text.length();
                                blocks.add(new TextBlock(text, "TABLE_CELL", "",
                                        "第 " + slideNo + " 页 表 第 " + rowNo + " 行第 " + colNo + " 列"));
                            }
                        }
                    } else if (shape instanceof XSLFTextShape textShape) {
                        String text = textShape.getText().trim();
                        if (text.isEmpty()) continue;
                        chars += text.length();
                        blocks.add(new TextBlock(text, "SLIDE_TEXT", "",
                                "第 " + slideNo + " 页 形状 " + shapeNo));
                    }
                }
            }
            return ExtractResult.ok(blocks, chars == 0,
                    "抽取 " + blocks.size() + " 个文本块 / " + chars + " 字符");
        }
    }

    private static int headingLevel(String style) {
        if (style == null) return 0;
        String normalized = style.toLowerCase(Locale.ROOT);
        if (!normalized.contains("heading") && !normalized.contains("标题")) return 0;
        Matcher matcher = HEADING_NO.matcher(normalized);
        return matcher.find() ? Math.min(Integer.parseInt(matcher.group(1)), 9) : 1;
    }

    private static String rootMessage(Throwable throwable) {
        Throwable root = throwable;
        while (root.getCause() != null) root = root.getCause();
        String message = root.getMessage();
        return message == null || message.isBlank() ? root.getClass().getSimpleName() : message;
    }
}

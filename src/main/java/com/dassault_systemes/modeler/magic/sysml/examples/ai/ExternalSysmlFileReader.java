package com.dassault_systemes.modeler.magic.sysml.examples.ai;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 外部文件读取器（基于 Apache PDFBox + 标准文本解析）：
 * 支持高保真读取 .pdf / .sysml / .txt / .md 中的文本，并智能提取 SysML v2 脚本片段。
 */
public class ExternalSysmlFileReader {

    private static final int MAX_EXTRACT_CHARS = 120_000;

    private static final Pattern MARKDOWN_CODE_BLOCK = Pattern.compile("```(?:sysml|sysmlv2|kerml)?\\s*\\R([\\s\\S]*?)```", Pattern.CASE_INSENSITIVE);
    private static final Pattern SYSML_START_LINE = Pattern.compile(
            "^\\s*(?:private\\s+import|public\\s+import|import|package|standard\\s+library\\s+package|library\\s+package|"
                    + "part\\s+def|part|port\\s+def|port|item\\s+def|item|attribute\\s+def|attribute|"
                    + "action\\s+def|action|state\\s+def|state|exhibit\\s+state|perform\\s+action|"
                    + "requirement\\s+def|requirement|satisfy|constraint\\s+def|constraint|"
                    + "interface\\s+def|interface|connection\\s+def|connection|connect|flow|"
                    + "allocation\\s+def|allocation|allocate|calc\\s+def|calc|use\\s+case\\s+def|use\\s+case|"
                    + "view\\s+def|view|enum\\s+def|enum|metadata\\s+def|comment|doc|ref\\s+|abstract\\s+)\\b.*"
    );
    private static final Pattern PAGE_NUMBER_LINE = Pattern.compile("^\\s*(?:[-–—]?\\s*\\d+\\s*[-–—]?|Page\\s+\\d+(?:\\s+of\\s+\\d+)?|第\\s*\\d+\\s*页)\\s*$", Pattern.CASE_INSENSITIVE);

    public static class ReadResult {
        public final String fileName;
        public final String fileType;
        public final String rawText;
        public final String extractedSysml;

        public ReadResult(String fileName, String fileType, String rawText, String extractedSysml) {
            this.fileName = fileName;
            this.fileType = fileType;
            this.rawText = rawText;
            this.extractedSysml = extractedSysml;
        }
    }

    /**
     * 读取外部文件（.pdf / .sysml / .txt / .md）并提取 SysML v2 脚本
     */
    public static ReadResult readFile(File file) throws IOException {
        if (file == null || !file.exists() || !file.isFile()) {
            throw new IOException("文件不存在或无法读取。");
        }

        String name = file.getName();
        String lower = name.toLowerCase(Locale.ROOT);
        String rawText;
        String fileType;

        if (lower.endsWith(".pdf")) {
            fileType = "PDF";
            rawText = extractPdfText(file);
            if (rawText.isBlank()) {
                throw new IOException("未能从该 PDF 中提取到可复制文本（可能为扫描版图片 PDF）。");
            }
        } else {
            fileType = lower.endsWith(".sysml") ? "SysML" : (lower.endsWith(".md") ? "Markdown" : "Text");
            rawText = readTextWithFallbackCharset(file);
            if (rawText.isBlank()) {
                throw new IOException("文件内容为空。");
            }
        }

        if (rawText.length() > MAX_EXTRACT_CHARS) {
            rawText = rawText.substring(0, MAX_EXTRACT_CHARS) + "\n// ... (文件过长，已截断超出部分)";
        }

        String extractedSysml = extractSysmlScript(rawText, lower);
        return new ReadResult(name, fileType, rawText.trim(), extractedSysml.trim());
    }

    private static String extractPdfText(File pdfFile) throws IOException {
        try (PDDocument document = PDDocument.load(pdfFile)) {
            if (document.isEncrypted()) {
                throw new IOException("该 PDF 文件已加密，无法直接提取文本。");
            }
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            stripper.setLineSeparator("\n");
            String text = stripper.getText(document);
            return text != null ? text : "";
        }
    }

    private static String readTextWithFallbackCharset(File file) throws IOException {
        try {
            return Files.readString(file.toPath(), StandardCharsets.UTF_8);
        } catch (MalformedInputException e) {
            try {
                return Files.readString(file.toPath(), Charset.forName("GBK"));
            } catch (Exception ex) {
                return Files.readString(file.toPath(), StandardCharsets.ISO_8859_1);
            }
        }
    }

    /**
     * 从读取到的文本中提取 SysML v2 脚本：
     * - .sysml 直接返回全文
     * - .md 优先提取 fenced code block
     * - .pdf / .txt 过滤页码与非代码说明，按平衡大括号提取顶层 SysML v2 声明块
     */
    public static String extractSysmlScript(String rawText, String lowerFileName) {
        if (rawText == null || rawText.isBlank()) return "";

        if (lowerFileName.endsWith(".sysml")) {
            return rawText.trim();
        }

        // Markdown 优先抽取 ```sysml / ``` 代码块
        if (lowerFileName.endsWith(".md") || rawText.contains("```")) {
            Matcher m = MARKDOWN_CODE_BLOCK.matcher(rawText);
            StringBuilder blocks = new StringBuilder();
            while (m.find()) {
                String block = m.group(1).trim();
                if (!block.isEmpty()) {
                    if (blocks.length() > 0) blocks.append("\n\n");
                    blocks.append(block);
                }
            }
            if (blocks.length() > 0) {
                return blocks.toString();
            }
        }

        // 从 PDF / 普通文本中抽取 SysML v2 声明块
        String[] lines = rawText.replace("\r\n", "\n").replace("\r", "\n").split("\n");
        StringBuilder extracted = new StringBuilder();
        int braceDepth = 0;
        boolean insideSysmlBlock = false;
        int matchedStatements = 0;

        for (String line : lines) {
            if (PAGE_NUMBER_LINE.matcher(line).matches()) {
                continue;
            }
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                if (insideSysmlBlock && braceDepth > 0) {
                    extracted.append("\n");
                }
                continue;
            }

            if (insideSysmlBlock) {
                extracted.append(line).append("\n");
                braceDepth += countBraceDelta(trimmed);
                if (braceDepth <= 0 && (trimmed.endsWith("}") || trimmed.endsWith(";"))) {
                    braceDepth = 0;
                    insideSysmlBlock = false;
                    extracted.append("\n");
                }
            } else if (SYSML_START_LINE.matcher(line).matches()) {
                matchedStatements++;
                extracted.append(line).append("\n");
                int delta = countBraceDelta(trimmed);
                if (delta > 0) {
                    braceDepth = delta;
                    insideSysmlBlock = true;
                } else if (!trimmed.endsWith(";") && !trimmed.endsWith("}")) {
                    // 多行头部或注释声明（例如下一行才出现 '{'、';' 或 '*/'）
                    insideSysmlBlock = true;
                    braceDepth = 0;
                }
            }
        }

        String result = extracted.toString().trim();
        if (matchedStatements > 0 && !result.isEmpty()) {
            return result;
        }
        return rawText.trim();
    }

    private static int countBraceDelta(String line) {
        int delta = 0;
        boolean inString = false;
        boolean inSingle = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"' && !inSingle && (i == 0 || line.charAt(i - 1) != '\\')) {
                inString = !inString;
            } else if (c == '\'' && !inString && (i == 0 || line.charAt(i - 1) != '\\')) {
                inSingle = !inSingle;
            } else if (!inString && !inSingle) {
                if (c == '/' && i + 1 < line.length() && line.charAt(i + 1) == '/') {
                    break;
                }
                if (c == '{') delta++;
                else if (c == '}') delta--;
            }
        }
        return delta;
    }
}

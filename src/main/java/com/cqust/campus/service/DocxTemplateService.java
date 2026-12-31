package com.cqust.campus.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 学院 Word 申请表模板：上传后提取需填写字段（表格标签右侧空格 / “标签：____”段落），
 * 表单提交后把内容回填到原文档，供下载打印。
 */
@Service
public class DocxTemplateService {

    private static final Logger log = LoggerFactory.getLogger(DocxTemplateService.class);
    private static final Pattern PARAGRAPH_FIELD = Pattern.compile("^\\s*([\\u4e00-\\u9fa5A-Za-z（）()]{2,16})\\s*[：:]\\s*[＿_—\\s]*$");
    private static final Pattern SENTENCE_CHAR = Pattern.compile("[。，；！？]");
    private static final Pattern CELL_PLACEHOLDER = Pattern.compile("^[\\s＿_×xX/／—]*$");

    private final ObjectMapper objectMapper;

    public DocxTemplateService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * 解析模板：提取表格“标签 | 空值”对与段落“标签：____”占位字段。
     */
    public List<Map<String, Object>> parse(MultipartFile file) throws Exception {
        try (InputStream inputStream = file.getInputStream();
             XWPFDocument document = new XWPFDocument(inputStream)) {
            List<Map<String, Object>> fields = new ArrayList<>();
            List<XWPFTable> tables = document.getTables();
            for (int tableIndex = 0; tableIndex < tables.size(); tableIndex++) {
                List<XWPFTableRow> rows = tables.get(tableIndex).getRows();
                for (int rowIndex = 0; rowIndex < rows.size(); rowIndex++) {
                    List<XWPFTableCell> cells = rows.get(rowIndex).getTableCells();
                    for (int cellIndex = 0; cellIndex + 1 < cells.size(); cellIndex++) {
                        String label = clean(cells.get(cellIndex).getText());
                        String value = clean(cells.get(cellIndex + 1).getText());
                        if (!isFieldLabel(label) || !isBlankCell(value)) {
                            continue;
                        }
                        fields.add(field(label, "t" + tableIndex + "-r" + rowIndex + "-c" + (cellIndex + 1)));
                    }
                }
            }
            List<XWPFParagraph> paragraphs = document.getParagraphs();
            for (int index = 0; index < paragraphs.size(); index++) {
                String text = paragraphs.get(index).getText();
                if (text == null) {
                    continue;
                }
                Matcher matcher = PARAGRAPH_FIELD.matcher(text);
                if (matcher.find()) {
                    String label = matcher.group(1).trim();
                    if (isFieldLabel(label)) {
                        fields.add(field(label, "p" + index));
                    }
                }
            }
            deduplicate(fields);
            log.info("模板解析完成 file={} fields={}", file.getOriginalFilename(), fields.size());
            return fields;
        }
    }

    /**
     * 回填模板：values 的 key = 字段 key（标签文本），输出填写后的 docx 字节。
     */
    public byte[] fill(InputStream template, List<Map<String, Object>> fields,
                       Map<String, String> values) throws Exception {
        try (XWPFDocument document = new XWPFDocument(template)) {
            List<XWPFTable> tables = document.getTables();
            List<XWPFParagraph> paragraphs = document.getParagraphs();
            for (Map<String, Object> field : fields) {
                String key = String.valueOf(field.get("key"));
                String value = values == null ? null : values.get(key);
                if (value == null || value.isBlank()) {
                    continue;
                }
                String loc = String.valueOf(field.get("loc"));
                try {
                    if (loc.startsWith("p")) {
                        int index = Integer.parseInt(loc.substring(1));
                        if (index < paragraphs.size()) {
                            fillParagraph(paragraphs.get(index), value);
                        }
                    } else {
                        Matcher locMatcher = Pattern.compile("t(\\d+)-r(\\d+)-c(\\d+)").matcher(loc);
                        if (!locMatcher.matches()) {
                            continue;
                        }
                        int tableIndex = Integer.parseInt(locMatcher.group(1));
                        int rowIndex = Integer.parseInt(locMatcher.group(2));
                        int cellIndex = Integer.parseInt(locMatcher.group(3));
                        if (tableIndex < tables.size()
                                && rowIndex < tables.get(tableIndex).getRows().size()) {
                            List<XWPFTableCell> cells = tables.get(tableIndex)
                                    .getRows().get(rowIndex).getTableCells();
                            if (cellIndex < cells.size()) {
                                fillCell(cells.get(cellIndex), value);
                            }
                        }
                    }
                } catch (Exception e) {
                    log.warn("字段回填失败 key={} loc={}: {}", key, loc, e.getMessage());
                }
            }
            ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
            document.write(outputStream);
            return outputStream.toByteArray();
        }
    }

    public String toJson(List<Map<String, Object>> fields) {
        try {
            return objectMapper.writeValueAsString(fields);
        } catch (Exception e) {
            return "[]";
        }
    }

    public List<Map<String, Object>> fromJson(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {
            });
        } catch (Exception e) {
            return List.of();
        }
    }

    private void fillCell(XWPFTableCell cell, String value) {
        List<XWPFParagraph> paragraphs = cell.getParagraphs();
        XWPFParagraph paragraph = paragraphs.isEmpty() ? cell.addParagraph() : paragraphs.get(0);
        List<XWPFRun> runs = paragraph.getRuns();
        if (runs.isEmpty()) {
            paragraph.createRun().setText(value);
            return;
        }
        XWPFRun first = runs.get(0);
        first.setText(value, 0);
        for (int index = runs.size() - 1; index >= 1; index--) {
            paragraph.removeRun(index);
        }
        for (int index = paragraphs.size() - 1; index >= 1; index--) {
            cell.removeParagraph(index);
        }
    }

    private void fillParagraph(XWPFParagraph paragraph, String value) {
        String text = paragraph.getText();
        if (text == null) {
            return;
        }
        Matcher matcher = PARAGRAPH_FIELD.matcher(text);
        if (!matcher.find()) {
            return;
        }
        String replaced = text.replaceAll("[＿_—\\s]+$", "") + value;
        List<XWPFRun> runs = paragraph.getRuns();
        if (runs.isEmpty()) {
            paragraph.createRun().setText(replaced);
            return;
        }
        runs.get(0).setText(replaced, 0);
        for (int index = runs.size() - 1; index >= 1; index--) {
            paragraph.removeRun(index);
        }
    }

    private Map<String, Object> field(String label, String loc) {
        Map<String, Object> field = new LinkedHashMap<>();
        field.put("key", label);
        field.put("label", label);
        field.put("type", guessType(label));
        field.put("loc", loc);
        return field;
    }

    private String guessType(String label) {
        if (label.contains("电话") || label.contains("手机")) {
            return "phonenum";
        }
        if (label.contains("日期") || label.contains("时间")) {
            return "date";
        }
        if (label.contains("理由") || label.contains("原因") || label.contains("说明")
                || label.contains("事由") || label.contains("意见")) {
            return "textarea";
        }
        return "text";
    }

    private boolean isFieldLabel(String label) {
        if (label == null || label.isBlank() || label.length() > 16) {
            return false;
        }
        if (SENTENCE_CHAR.matcher(label).find()) {
            return false;
        }
        String normalized = label.replaceAll("[\\s]", "");
        return !normalized.equals("序号") && !normalized.equals("合计");
    }

    private boolean isBlankCell(String value) {
        return value == null || value.isBlank() || CELL_PLACEHOLDER.matcher(value).matches();
    }

    private String clean(String text) {
        return text == null ? "" : text.replaceAll("[\\s\\u00a0]+", " ").trim();
    }

    private void deduplicate(List<Map<String, Object>> fields) {
        java.util.Set<String> seen = new java.util.HashSet<>();
        fields.removeIf(field -> !seen.add(String.valueOf(field.get("key"))));
    }
}

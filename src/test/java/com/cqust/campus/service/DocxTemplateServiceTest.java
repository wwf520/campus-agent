package com.cqust.campus.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Word 模板单测：字段提取（表格/段落）与回填。
 */
class DocxTemplateServiceTest {

    private final DocxTemplateService service = new DocxTemplateService(new ObjectMapper());

    private byte[] templateDocx() throws Exception {
        try (XWPFDocument document = new XWPFDocument()) {
            XWPFParagraph title = document.createParagraph();
            title.createRun().setText("国家助学金申请表");
            XWPFTable table = document.createTable(4, 2);
            fillRow(table.getRow(0), "姓名", "");
            fillRow(table.getRow(1), "联系电话", "");
            fillRow(table.getRow(2), "申请理由", "");
            fillRow(table.getRow(3), "填表日期", "");
            XWPFParagraph remark = document.createParagraph();
            remark.createRun().setText("备注：____");
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            document.write(output);
            return output.toByteArray();
        }
    }

    private void fillRow(XWPFTableRow row, String label, String value) {
        row.getCell(0).setText(label);
        row.getCell(1).setText(value);
    }

    @Test
    void parseExtractsTableAndParagraphFields() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "template.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                templateDocx());

        List<Map<String, Object>> fields = service.parse(file);

        List<String> keys = fields.stream().map(f -> String.valueOf(f.get("key"))).toList();
        assertTrue(keys.contains("姓名"));
        assertTrue(keys.contains("联系电话"));
        assertTrue(keys.contains("申请理由"));
        assertTrue(keys.contains("填表日期"));
        assertEquals(5, fields.size());
        Map<String, Object> phone = fields.stream()
                .filter(f -> "联系电话".equals(f.get("key"))).findFirst().orElseThrow();
        assertEquals("phonenum", phone.get("type"));
        assertEquals("t0-r1-c1", phone.get("loc"));
        Map<String, Object> reason = fields.stream()
                .filter(f -> "申请理由".equals(f.get("key"))).findFirst().orElseThrow();
        assertEquals("textarea", reason.get("type"));
    }

    @Test
    void fillWritesValuesBackIntoTemplate() throws Exception {
        byte[] template = templateDocx();
        List<Map<String, Object>> fields = service.parse(new MockMultipartFile("file",
                "template.docx", "application/octet-stream", template));

        byte[] filled = service.fill(new ByteArrayInputStream(template), fields, Map.of(
                "姓名", "李文锐",
                "联系电话", "13800001111",
                "申请理由", "家庭经济困难，申请助学金",
                "备注", "已核对"));

        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(filled))) {
            XWPFTable table = document.getTables().get(0);
            assertEquals("李文锐", table.getRow(0).getCell(1).getText());
            assertEquals("13800001111", table.getRow(1).getCell(1).getText());
            assertEquals("家庭经济困难，申请助学金", table.getRow(2).getCell(1).getText());
            String paragraphs = document.getParagraphs().stream()
                    .map(XWPFParagraph::getText).reduce("", (a, b) -> a + b);
            assertTrue(paragraphs.contains("已核对"));
        }
    }
}

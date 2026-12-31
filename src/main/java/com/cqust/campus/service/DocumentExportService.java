package com.cqust.campus.service;

import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.BizItem;
import com.cqust.campus.mapper.BizItemMapper;
import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * P3-06 导出服务：表单与材料清单导出 Word（POI）/ PDF（OpenPDF），中文字体优先系统雅黑/黑体。
 */
@Service
public class DocumentExportService {

    private static final Logger log = LoggerFactory.getLogger(DocumentExportService.class);
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final String[] CJK_FONT_CANDIDATES = {
            "C:/Windows/Fonts/msyh.ttc,0",
            "C:/Windows/Fonts/simhei.ttf",
            "C:/Windows/Fonts/simsun.ttc,0"
    };

    private final BizItemMapper itemMapper;
    private final FormSchemaService formSchemaService;
    private final MaterialChecklistService materialChecklistService;

    public DocumentExportService(BizItemMapper itemMapper,
                                 FormSchemaService formSchemaService,
                                 MaterialChecklistService materialChecklistService) {
        this.itemMapper = itemMapper;
        this.formSchemaService = formSchemaService;
        this.materialChecklistService = materialChecklistService;
    }

    public String itemName(long itemId) {
        return requireItem(itemId).getItemName();
    }

    public String normalizeFormat(String format) {
        String value = format == null ? "docx" : format.trim().toLowerCase();
        if ("word".equals(value) || "doc".equals(value)) {
            return "docx";
        }
        if ("docx".equals(value) || "pdf".equals(value)) {
            return value;
        }
        throw new BusinessException(ErrorCode.PARAM_ERROR, "仅支持 docx 或 pdf 导出");
    }

    public String contentType(String format) {
        return "pdf".equals(format)
                ? "application/pdf"
                : "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    }

    public byte[] exportForm(long userId, long itemId, String format, Map<String, String> values) {
        BizItem item = requireItem(itemId);
        Map<String, Object> form = formSchemaService.buildForm(userId, itemId);
        Map<String, Object> profile = asMap(form.get("profile"));
        List<Map<String, Object>> fields = asList(form.get("fields"));
        List<String[]> rows = new ArrayList<>();
        for (Map<String, Object> field : fields) {
            String key = String.valueOf(field.get("key"));
            Object prefill = field.get("prefillValue");
            String value = values != null && values.get(key) != null && !values.get(key).isBlank()
                    ? values.get(key)
                    : (prefill == null ? "" : String.valueOf(prefill));
            rows.add(new String[]{String.valueOf(field.get("label")), value.isBlank() ? "—" : value});
        }
        String subtitle = "申请人：" + text(profile.get("name"))
                + "    学号：" + text(profile.get("studentNo"))
                + "    导出时间：" + LocalDateTime.now().format(TIME_FORMAT);
        return "pdf".equals(format)
                ? pdfDocument(item.getItemName() + " 申请表", subtitle, rows)
                : wordDocument(item.getItemName() + " 申请表", subtitle, rows);
    }

    public byte[] exportChecklist(long userId, long itemId, String format) {
        BizItem item = requireItem(itemId);
        MaterialChecklistResult checklist = materialChecklistService.generate(userId, itemId, null, null);
        Map<String, Object> profile = checklist.profile();
        String subtitle = "申请人：" + text(profile.get("name"))
                + "    完成进度：" + checklist.progressPercent() + "%"
                + "    导出时间：" + LocalDateTime.now().format(TIME_FORMAT);
        List<String[]> rows = new ArrayList<>();
        for (MaterialChecklistItem material : checklist.items()) {
            String status = material.autoCollected() ? "已归集（免提交）"
                    : (material.required() ? "待准备" : "视情况");
            String detail = material.copies() + " 份"
                    + (material.obtainWay() == null ? "" : " · " + material.obtainWay())
                    + (material.note() == null ? "" : " · " + material.note());
            rows.add(new String[]{material.name(), status, detail});
        }
        return "pdf".equals(format)
                ? pdfTableDocument(item.getItemName() + " 材料清单", subtitle,
                new String[]{"材料名称", "状态", "说明"}, rows)
                : wordTableDocument(item.getItemName() + " 材料清单", subtitle,
                new String[]{"材料名称", "状态", "说明"}, rows);
    }

    private byte[] wordDocument(String title, String subtitle, List<String[]> rows) {
        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            addWordTitle(document, title, subtitle);
            XWPFTable table = document.createTable(rows.size() + 1, 2);
            fillWordRow(table.getRow(0), new String[]{"字段", "内容"}, true);
            for (int i = 0; i < rows.size(); i++) {
                fillWordRow(table.getRow(i + 1), rows.get(i), false);
            }
            document.write(out);
            return out.toByteArray();
        } catch (Exception e) {
            log.warn("Word 表单导出失败: {}", e.getMessage());
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "Word 导出失败");
        }
    }

    private byte[] wordTableDocument(String title, String subtitle, String[] headers, List<String[]> rows) {
        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            addWordTitle(document, title, subtitle);
            XWPFTable table = document.createTable(rows.size() + 1, headers.length);
            fillWordRow(table.getRow(0), headers, true);
            for (int i = 0; i < rows.size(); i++) {
                fillWordRow(table.getRow(i + 1), rows.get(i), false);
            }
            document.write(out);
            return out.toByteArray();
        } catch (Exception e) {
            log.warn("Word 清单导出失败: {}", e.getMessage());
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "Word 导出失败");
        }
    }

    private void addWordTitle(XWPFDocument document, String title, String subtitle) {
        XWPFParagraph titleParagraph = document.createParagraph();
        titleParagraph.setAlignment(ParagraphAlignment.CENTER);
        XWPFRun titleRun = titleParagraph.createRun();
        titleRun.setText(title);
        titleRun.setBold(true);
        titleRun.setFontSize(18);
        titleRun.setFontFamily("微软雅黑");

        XWPFParagraph subtitleParagraph = document.createParagraph();
        subtitleParagraph.setAlignment(ParagraphAlignment.CENTER);
        XWPFRun subtitleRun = subtitleParagraph.createRun();
        subtitleRun.setText(subtitle);
        subtitleRun.setFontSize(10);
        subtitleRun.setFontFamily("微软雅黑");
        document.createParagraph();
    }

    private void fillWordRow(XWPFTableRow row, String[] values, boolean header) {
        for (int i = 0; i < values.length; i++) {
            XWPFTableCell cell = row.getCell(i);
            cell.setText(values[i] == null ? "" : values[i]);
            if (header) {
                cell.getParagraphs().get(0).getRuns().forEach(run -> run.setBold(true));
            }
        }
    }

    private byte[] pdfDocument(String title, String subtitle, List<String[]> rows) {
        return pdfTableDocument(title, subtitle, new String[]{"字段", "内容"}, rows);
    }

    private byte[] pdfTableDocument(String title, String subtitle, String[] headers, List<String[]> rows) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Document document = new Document(PageSize.A4, 48, 48, 54, 54);
            PdfWriter.getInstance(document, out);
            document.open();
            BaseFont baseFont = loadCjkFont();
            Font titleFont = new Font(baseFont, 18, Font.BOLD);
            Font normalFont = new Font(baseFont, 10.5f, Font.NORMAL);
            Font headerFont = new Font(baseFont, 10.5f, Font.BOLD);

            Paragraph titleParagraph = new Paragraph(title, titleFont);
            titleParagraph.setAlignment(Element.ALIGN_CENTER);
            document.add(titleParagraph);
            Paragraph subtitleParagraph = new Paragraph(subtitle, normalFont);
            subtitleParagraph.setAlignment(Element.ALIGN_CENTER);
            document.add(subtitleParagraph);
            document.add(new Paragraph(" ", normalFont));

            PdfPTable table = new PdfPTable(headers.length);
            table.setWidthPercentage(100);
            if (headers.length == 2) {
                table.setWidths(new float[]{1f, 2.6f});
            }
            for (String header : headers) {
                PdfPCell cell = new PdfPCell(new Phrase(header, headerFont));
                cell.setHorizontalAlignment(Element.ALIGN_CENTER);
                cell.setPadding(6);
                table.addCell(cell);
            }
            for (String[] row : rows) {
                for (String value : row) {
                    PdfPCell cell = new PdfPCell(new Phrase(value == null ? "" : value, normalFont));
                    cell.setPadding(6);
                    table.addCell(cell);
                }
            }
            document.add(table);
            document.close();
            return out.toByteArray();
        } catch (Exception e) {
            log.warn("PDF 导出失败: {}", e.getMessage());
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "PDF 导出失败");
        }
    }

    private BaseFont loadCjkFont() throws Exception {
        for (String candidate : CJK_FONT_CANDIDATES) {
            String path = candidate.split(",")[0];
            if (new File(path).exists()) {
                return BaseFont.createFont(candidate, BaseFont.IDENTITY_H, BaseFont.EMBEDDED);
            }
        }
        return BaseFont.createFont(BaseFont.HELVETICA, BaseFont.WINANSI, BaseFont.NOT_EMBEDDED);
    }

    private BizItem requireItem(long itemId) {
        BizItem item = itemMapper.selectById(itemId);
        if (item == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "事项不存在：" + itemId);
        }
        return item;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(Object value) {
        return value instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> asList(Object value) {
        return value instanceof List<?> list ? (List<Map<String, Object>>) list : List.of();
    }

    private String text(Object value) {
        return value == null ? "—" : String.valueOf(value);
    }
}

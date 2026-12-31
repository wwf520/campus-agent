package com.cqust.campus.service;

import com.cqust.campus.domain.entity.BizItem;
import com.cqust.campus.mapper.BizItemMapper;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

/**
 * 导出服务单测：Word（POI）可解析且包含预填/填值，PDF 文件头正确。
 */
@ExtendWith(MockitoExtension.class)
class DocumentExportServiceTest {

    @Mock
    private BizItemMapper itemMapper;
    @Mock
    private FormSchemaService formSchemaService;
    @Mock
    private MaterialChecklistService materialChecklistService;

    private DocumentExportService service;

    @BeforeEach
    void setUp() {
        service = new DocumentExportService(itemMapper, formSchemaService, materialChecklistService);
    }

    private BizItem item() {
        BizItem item = new BizItem();
        item.setId(1L);
        item.setItemName("国家助学金申请");
        return item;
    }

    private Map<String, Object> formDefinition() {
        Map<String, Object> profile = new LinkedHashMap<>();
        profile.put("name", "李文锐");
        profile.put("studentNo", "2025520537");
        profile.put("grade", "2023");
        profile.put("college", "计算机科学与工程学院");
        Map<String, Object> field1 = new LinkedHashMap<>();
        field1.put("key", "name");
        field1.put("label", "姓名");
        field1.put("prefillValue", "李文锐");
        Map<String, Object> field2 = new LinkedHashMap<>();
        field2.put("key", "phone");
        field2.put("label", "联系电话");
        field2.put("prefillValue", null);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("profile", profile);
        result.put("fields", List.of(field1, field2));
        return result;
    }

    @Test
    void exportsFormDocxWithValues() throws Exception {
        when(itemMapper.selectById(1L)).thenReturn(item());
        when(formSchemaService.buildForm(anyLong(), anyLong())).thenReturn(formDefinition());

        byte[] bytes = service.exportForm(2L, 1L, "docx", Map.of("phone", "13800138000"));

        assertTrue(bytes.length > 1000);
        assertEquals('P', bytes[0]);
        assertEquals('K', bytes[1]);
        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(bytes));
             XWPFWordExtractor extractor = new XWPFWordExtractor(document)) {
            String text = extractor.getText();
            assertTrue(text.contains("国家助学金申请 申请表"));
            assertTrue(text.contains("李文锐"));
            assertTrue(text.contains("13800138000"));
        }
    }

    @Test
    void exportsFormPdfWithHeader() {
        when(itemMapper.selectById(1L)).thenReturn(item());
        when(formSchemaService.buildForm(anyLong(), anyLong())).thenReturn(formDefinition());

        byte[] bytes = service.exportForm(2L, 1L, "pdf", Map.of());

        assertTrue(bytes.length > 800);
        assertEquals("%PDF", new String(bytes, 0, 4, StandardCharsets.US_ASCII));
    }

    @Test
    void exportsChecklistDocxWithStatuses() throws Exception {
        when(itemMapper.selectById(1L)).thenReturn(item());
        MaterialChecklistItem auto = new MaterialChecklistItem(12L, "家庭经济困难认定表", 1,
                "学院办理", true, true, true, "AUTO_COLLECTED", "学工系统", "已归集", false, false);
        MaterialChecklistItem todo = new MaterialChecklistItem(13L, "身份证复印件", 1,
                "自行准备", false, true, false, "TODO", null, null, true, false);
        when(materialChecklistService.generate(anyLong(), anyLong(), any(), any()))
                .thenReturn(new MaterialChecklistResult(1L, "国家助学金申请",
                        Map.of("name", "李文锐"), List.of(auto, todo), 2, 1, 1, 50));

        byte[] bytes = service.exportChecklist(2L, 1L, "docx");

        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(bytes));
             XWPFWordExtractor extractor = new XWPFWordExtractor(document)) {
            String text = extractor.getText();
            assertTrue(text.contains("家庭经济困难认定表"));
            assertTrue(text.contains("已归集（免提交）"));
            assertTrue(text.contains("50%"));
        }
    }
}

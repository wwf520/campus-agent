package com.cqust.campus.controller;

import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.api.Result;
import com.cqust.campus.common.audit.AuditLog;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.BizItem;
import com.cqust.campus.mapper.BizItemMapper;
import com.cqust.campus.service.DocxTemplateService;
import com.cqust.campus.service.ObjectStorageService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 学院 Word 模板（增强）：上传提取字段、查看配置、回填导出（下载打印）。
 */
@RestController
@RequestMapping("/api/v1/biz/items/{id}/template")
@Tag(name = "办件链路")
public class BizTemplateController {

    private static final String DOCX_MIME =
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document";

    private final DocxTemplateService templateService;
    private final ObjectStorageService objectStorageService;
    private final BizItemMapper itemMapper;

    public BizTemplateController(DocxTemplateService templateService,
                                 ObjectStorageService objectStorageService,
                                 BizItemMapper itemMapper) {
        this.templateService = templateService;
        this.objectStorageService = objectStorageService;
        this.itemMapper = itemMapper;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('process:manage')")
    @AuditLog(module = "流程配置", action = "上传Word模板")
    @Operation(summary = "上传学院 Word 申请表：解析提取字段并保存模板")
    public Result<Map<String, Object>> upload(@PathVariable Long id,
                                              @RequestPart("file") MultipartFile file) {
        BizItem item = requireItem(id);
        String fileName = file.getOriginalFilename() == null ? "template.docx" : file.getOriginalFilename();
        if (!fileName.toLowerCase().endsWith(".docx")) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "仅支持 .docx 格式的 Word 模板");
        }
        try {
            List<Map<String, Object>> fields = templateService.parse(file);
            if (fields.isEmpty()) {
                throw new BusinessException(ErrorCode.PARAM_ERROR,
                        "未识别到可填写字段：请使用“标签 + 空白单元格”或“标签：____”格式的表格模板");
            }
            String path = objectStorageService.store(file, "template");
            itemMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<BizItem>()
                    .eq("id", item.getId())
                    .set("template_file_path", path)
                    .set("template_fields", templateService.toJson(fields)));
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("fileName", fileName);
            view.put("fieldCount", fields.size());
            view.put("fields", fields);
            return Result.ok(view);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "模板解析失败：" + e.getMessage());
        }
    }

    @GetMapping
    @Operation(summary = "查看模板配置与字段（学生表单页据此显示模板导出）")
    public Result<Map<String, Object>> info(@PathVariable Long id) {
        BizItem item = requireItem(id);
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("configured", item.getTemplateFilePath() != null && item.getTemplateFields() != null);
        view.put("fields", templateService.fromJson(item.getTemplateFields()));
        return Result.ok(view);
    }

    @DeleteMapping
    @PreAuthorize("hasAuthority('process:manage')")
    @AuditLog(module = "流程配置", action = "移除Word模板")
    @Operation(summary = "移除模板配置")
    public Result<Void> remove(@PathVariable Long id) {
        requireItem(id);
        itemMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<BizItem>()
                .eq("id", id)
                .set("template_file_path", null)
                .set("template_fields", null));
        return Result.ok(null);
    }

    @PostMapping("/fill")
    @AuditLog(module = "办件链路", action = "模板回填导出")
    @Operation(summary = "按模板回填表单值并下载 docx（供打印）")
    public ResponseEntity<byte[]> fill(@PathVariable Long id,
                                       @RequestBody(required = false) Map<String, String> values) {
        BizItem item = requireItem(id);
        if (item.getTemplateFilePath() == null || item.getTemplateFields() == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "该事项未配置 Word 模板");
        }
        try (InputStream template = objectStorageService.load(item.getTemplateFilePath())) {
            byte[] content = templateService.fill(template,
                    templateService.fromJson(item.getTemplateFields()), values);
            String fileName = item.getItemName() + "-已填写.docx";
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.parseMediaType(DOCX_MIME));
            headers.setContentDisposition(ContentDisposition.attachment()
                    .filename(fileName, StandardCharsets.UTF_8).build());
            return ResponseEntity.ok().headers(headers).body(content);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "模板回填失败：" + e.getMessage());
        }
    }

    private BizItem requireItem(Long id) {
        BizItem item = itemMapper.selectById(id);
        if (item == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "事项不存在：" + id);
        }
        return item;
    }
}

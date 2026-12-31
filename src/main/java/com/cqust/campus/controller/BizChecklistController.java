package com.cqust.campus.controller;

import com.cqust.campus.common.api.Result;
import com.cqust.campus.common.util.SecurityUtils;
import com.cqust.campus.service.FormSchemaService;
import com.cqust.campus.service.MaterialChecklistResult;
import com.cqust.campus.service.MaterialChecklistService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 个性化材料清单（P3-03）：按当前登录用户档案生成，免提交项自动归集。
 */
@RestController
@RequestMapping("/api/v1/biz")
@Tag(name = "办件链路")
public class BizChecklistController {

    private final MaterialChecklistService materialChecklistService;
    private final FormSchemaService formSchemaService;

    public BizChecklistController(MaterialChecklistService materialChecklistService,
                                  FormSchemaService formSchemaService) {
        this.materialChecklistService = materialChecklistService;
        this.formSchemaService = formSchemaService;
    }

    @GetMapping("/items/{id}/form")
    @Operation(summary = "事项配置驱动的动态表单：字段定义 + 档案预填（6 项）")
    public Result<Map<String, Object>> form(@PathVariable Long id) {
        long userId = SecurityUtils.currentUser().getId();
        return Result.ok(formSchemaService.buildForm(userId, id));
    }

    @GetMapping("/items/{id}/checklist")
    @Operation(summary = "生成个性化材料清单：按当前用户档案生成，档案已有项自动归集，返回 TODO 与进度")
    public Result<MaterialChecklistResult> checklist(@PathVariable Long id) {
        long userId = SecurityUtils.currentUser().getId();
        // 困难等级/学籍状态只取档案，不接受客户端覆盖（否则可伪造“系统归集”记录）
        return Result.ok(materialChecklistService.generate(userId, id, null, null));
    }
}

package com.cqust.campus.controller;

import com.cqust.campus.common.api.Result;
import com.cqust.campus.common.audit.AuditLog;
import com.cqust.campus.common.util.SecurityUtils;
import com.cqust.campus.service.CounselorService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * C1/C2 辅导员工作台：名下学生列表、困难等级配置与认定记录。
 */
@RestController
@RequestMapping("/api/v1/counselor")
@PreAuthorize("hasAuthority('counselor:student')")
@Tag(name = "辅导员工作台")
public class CounselorController {

    private final CounselorService counselorService;

    public CounselorController(CounselorService counselorService) {
        this.counselorService = counselorService;
    }

    @GetMapping("/students")
    @Operation(summary = "我的学生分页（counselor_id = 当前用户）：基本信息 + 困难等级")
    public Result<Map<String, Object>> students(@RequestParam(required = false) String keyword,
                                                @RequestParam(defaultValue = "1") long page,
                                                @RequestParam(defaultValue = "10") long size) {
        long counselorId = SecurityUtils.currentUser().getId();
        return Result.ok(counselorService.pageStudents(counselorId, keyword, page, size));
    }

    @PutMapping("/students/{id}/difficulty")
    @AuditLog(module = "学生信息", action = "配置困难等级")
    @Operation(summary = "配置名下学生困难等级（0未认定/1一般困难/2困难/3特别困难），写入认定记录并即时生效")
    public Result<Map<String, Object>> updateDifficulty(@PathVariable Long id,
                                                        @RequestBody Map<String, Object> payload) {
        long counselorId = SecurityUtils.currentUser().getId();
        return Result.ok(counselorService.updateDifficulty(counselorId, id, payload));
    }

    @GetMapping("/students/{id}/difficulty-records")
    @Operation(summary = "名下学生困难认定历史记录")
    public Result<List<Map<String, Object>>> difficultyRecords(@PathVariable Long id) {
        long counselorId = SecurityUtils.currentUser().getId();
        return Result.ok(counselorService.difficultyRecords(counselorId, id));
    }
}

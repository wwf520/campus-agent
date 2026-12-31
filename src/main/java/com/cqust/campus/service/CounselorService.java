package com.cqust.campus.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.BizDifficultyRecord;
import com.cqust.campus.domain.entity.SysOrg;
import com.cqust.campus.domain.entity.SysUser;
import com.cqust.campus.mapper.BizDifficultyRecordMapper;
import com.cqust.campus.mapper.SysOrgMapper;
import com.cqust.campus.mapper.SysUserMapper;
import com.cqust.campus.security.LoginUserSnapshotService;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * C1/C2/C3 辅导员工作台：名下学生基本信息分页、困难等级配置（留痕认定记录并即时生效）。
 */
@Service
public class CounselorService {

    private final SysUserMapper userMapper;
    private final SysOrgMapper orgMapper;
    private final BizDifficultyRecordMapper recordMapper;
    private final LoginUserSnapshotService snapshotService;

    public CounselorService(SysUserMapper userMapper,
                            SysOrgMapper orgMapper,
                            BizDifficultyRecordMapper recordMapper,
                            LoginUserSnapshotService snapshotService) {
        this.userMapper = userMapper;
        this.orgMapper = orgMapper;
        this.recordMapper = recordMapper;
        this.snapshotService = snapshotService;
    }

    public Map<String, Object> pageStudents(long counselorId, String keyword, long current, long size) {
        long pageNo = Math.max(current, 1);
        long pageSize = Math.min(Math.max(size, 1), 50);
        QueryWrapper<SysUser> query = new QueryWrapper<SysUser>()
                .eq("counselor_id", counselorId);
        if (keyword != null && !keyword.isBlank()) {
            String trimmed = keyword.trim();
            query.and(wrapper -> wrapper.like("student_no", trimmed)
                    .or().like("real_name", trimmed)
                    .or().like("major", trimmed)
                    .or().like("class_name", trimmed));
        }
        query.orderByAsc("id");
        Page<SysUser> page = userMapper.selectPage(new Page<>(pageNo, pageSize), query);
        Map<Long, String> orgNames = orgNames();
        List<Map<String, Object>> rows = page.getRecords().stream()
                .map(user -> studentView(user, orgNames))
                .toList();
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("records", rows);
        view.put("total", page.getTotal());
        view.put("size", pageSize);
        view.put("current", pageNo);
        return view;
    }

    public Map<String, Object> updateDifficulty(long counselorId, long studentId, Map<String, Object> payload) {
        SysUser student = requireOwnedStudent(counselorId, studentId);
        Object rawLevel = payload == null ? null : payload.get("difficultyLevel");
        if (rawLevel == null || String.valueOf(rawLevel).isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "请选择困难等级");
        }
        int level;
        try {
            level = Integer.parseInt(String.valueOf(rawLevel).trim());
        } catch (NumberFormatException e) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "困难等级格式不正确");
        }
        if (level < 0 || level > 3) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "困难等级仅支持 0未认定/1一般困难/2困难/3特别困难");
        }
        String academicYear = text(payload, "academicYear");
        if (academicYear == null) {
            academicYear = currentAcademicYear();
        }
        String remark = text(payload, "remark");
        if (remark != null && remark.length() > 500) {
            remark = remark.substring(0, 500);
        }
        userMapper.update(null, new UpdateWrapper<SysUser>()
                .eq("id", studentId)
                .set("difficulty_level", level)
                .set("updated_at", LocalDateTime.now()));
        BizDifficultyRecord record = new BizDifficultyRecord();
        record.setStudentId(studentId);
        record.setAcademicYear(academicYear);
        record.setDifficultyLevel(level);
        record.setRecognizedBy(counselorId);
        record.setRecognizedAt(LocalDateTime.now());
        record.setRemark(remark);
        recordMapper.insert(record);
        // 困难等级进入登录快照（资格校验/材料清单使用），变更后立即失效
        snapshotService.invalidateAll();
        student.setDifficultyLevel(level);
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("studentId", studentId);
        view.put("studentName", student.getRealName());
        view.put("academicYear", academicYear);
        view.put("difficultyLevel", level);
        view.put("difficultyText", difficultyText(level));
        view.put("recordId", record.getId());
        view.put("recognizedAt", record.getRecognizedAt());
        return view;
    }

    public List<Map<String, Object>> difficultyRecords(long counselorId, long studentId) {
        requireOwnedStudent(counselorId, studentId);
        List<BizDifficultyRecord> records = recordMapper.selectList(new QueryWrapper<BizDifficultyRecord>()
                .eq("student_id", studentId)
                .orderByDesc("recognized_at")
                .orderByDesc("id"));
        if (records == null || records.isEmpty()) {
            return List.of();
        }
        List<Long> userIds = records.stream().map(BizDifficultyRecord::getRecognizedBy)
                .filter(Objects::nonNull).distinct().toList();
        Map<Long, String> names = userIds.isEmpty() ? Map.of()
                : userMapper.selectBatchIds(userIds).stream()
                .collect(Collectors.toMap(SysUser::getId, this::displayName, (a, b) -> a));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (BizDifficultyRecord record : records) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", record.getId());
            row.put("studentId", record.getStudentId());
            row.put("academicYear", record.getAcademicYear());
            row.put("difficultyLevel", record.getDifficultyLevel());
            row.put("difficultyText", difficultyText(record.getDifficultyLevel()));
            row.put("recognizedBy", record.getRecognizedBy());
            row.put("recognizedByName", record.getRecognizedBy() == null ? null
                    : names.getOrDefault(record.getRecognizedBy(), "用户#" + record.getRecognizedBy()));
            row.put("recognizedAt", record.getRecognizedAt());
            row.put("remark", record.getRemark());
            rows.add(row);
        }
        return rows;
    }

    private SysUser requireOwnedStudent(long counselorId, long studentId) {
        SysUser student = userMapper.selectById(studentId);
        if (student == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "学生不存在：" + studentId);
        }
        if (student.getCounselorId() == null || student.getCounselorId() != counselorId) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "仅可为名下学生配置困难等级或查看记录");
        }
        return student;
    }

    private Map<String, Object> studentView(SysUser user, Map<Long, String> orgNames) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", user.getId());
        row.put("studentNo", user.getStudentNo());
        row.put("realName", user.getRealName());
        row.put("gender", user.getGender());
        row.put("phone", user.getPhone());
        row.put("email", user.getEmail());
        row.put("orgId", user.getOrgId());
        row.put("orgName", user.getOrgId() == null ? null : orgNames.get(user.getOrgId()));
        row.put("major", user.getMajor());
        row.put("grade", user.getGrade());
        row.put("className", user.getClassName());
        row.put("enrollmentYear", user.getEnrollmentYear());
        row.put("studentStatus", user.getStudentStatus());
        int level = user.getDifficultyLevel() == null ? 0 : user.getDifficultyLevel();
        row.put("difficultyLevel", level);
        row.put("difficultyText", difficultyText(level));
        row.put("status", user.getStatus());
        return row;
    }

    private Map<Long, String> orgNames() {
        List<SysOrg> orgs = orgMapper.selectList(null);
        if (orgs == null) {
            return Map.of();
        }
        return orgs.stream().filter(org -> org.getId() != null)
                .collect(Collectors.toMap(SysOrg::getId, SysOrg::getOrgName, (a, b) -> a));
    }

    public static String difficultyText(Integer level) {
        if (level == null) {
            return "未认定";
        }
        return switch (level) {
            case 1 -> "一般困难";
            case 2 -> "困难";
            case 3 -> "特别困难";
            default -> "未认定";
        };
    }

    private String currentAcademicYear() {
        LocalDate today = LocalDate.now();
        int year = today.getYear();
        return today.getMonthValue() >= 8 ? year + "-" + (year + 1) : (year - 1) + "-" + year;
    }

    private String text(Map<String, Object> payload, String key) {
        Object value = payload == null ? null : payload.get(key);
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    private String displayName(SysUser user) {
        if (user == null) {
            return null;
        }
        if (user.getRealName() != null && !user.getRealName().isBlank()) {
            return user.getRealName();
        }
        return user.getWorkNo() != null ? user.getWorkNo() : user.getStudentNo();
    }
}

package com.cqust.campus.service;

import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.BizItem;
import com.cqust.campus.domain.entity.SysOrg;
import com.cqust.campus.domain.entity.SysUser;
import com.cqust.campus.mapper.BizItemMapper;
import com.cqust.campus.mapper.SysOrgMapper;
import com.cqust.campus.mapper.SysUserMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 事项配置驱动的动态表单（P3-05）：读取 biz_item.form_schema，
 * 用当前用户档案预填姓名/学号/年级/学院/学籍/困难等级 6 项。
 */
@Service
public class FormSchemaService {

    private final BizItemMapper itemMapper;
    private final SysUserMapper userMapper;
    private final SysOrgMapper orgMapper;
    private final ObjectMapper objectMapper;

    public FormSchemaService(BizItemMapper itemMapper,
                             SysUserMapper userMapper,
                             SysOrgMapper orgMapper,
                             ObjectMapper objectMapper) {
        this.itemMapper = itemMapper;
        this.userMapper = userMapper;
        this.orgMapper = orgMapper;
        this.objectMapper = objectMapper;
    }

    public Map<String, Object> buildForm(long userId, long itemId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        BizItem item = itemMapper.selectById(itemId);
        if (item == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "事项不存在：" + itemId);
        }
        if (item.getFormSchema() == null || item.getFormSchema().isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "该事项未配置表单字段");
        }
        Map<String, Object> profile = buildProfile(user);
        JsonNode schema;
        try {
            schema = objectMapper.readTree(item.getFormSchema());
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "表单配置格式错误");
        }
        List<Map<String, Object>> fields = new ArrayList<>();
        int prefilled = 0;
        for (JsonNode node : schema) {
            Map<String, Object> field = new LinkedHashMap<>();
            String key = text(node, "key");
            field.put("key", key);
            field.put("label", text(node, "label"));
            field.put("type", text(node, "type") == null ? "text" : text(node, "type"));
            field.put("required", node.path("required").asBoolean(false));
            field.put("readonly", node.path("readonly").asBoolean(false));
            field.put("placeholder", text(node, "placeholder"));
            List<String> options = new ArrayList<>();
            JsonNode optionNode = node.get("options");
            if (optionNode != null && optionNode.isArray()) {
                optionNode.forEach(option -> options.add(option.asText()));
            }
            field.put("options", options);
            String source = text(node, "source");
            Object prefillValue = source == null ? null : profile.get(source);
            field.put("prefillValue", prefillValue);
            if (prefillValue != null && !String.valueOf(prefillValue).isBlank()) {
                field.put("readonly", true);
                prefilled++;
            }
            fields.add(field);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("itemId", itemId);
        result.put("itemName", item.getItemName());
        result.put("prefilledCount", prefilled);
        result.put("profile", profile);
        result.put("fields", fields);
        return result;
    }

    private Map<String, Object> buildProfile(SysUser user) {
        Map<String, Object> profile = new LinkedHashMap<>();
        profile.put("name", user.getRealName());
        profile.put("studentNo", user.getStudentNo());
        profile.put("grade", user.getGrade());
        profile.put("major", user.getMajor());
        profile.put("college", collegeName(user.getOrgId()));
        profile.put("enrollmentStatus", user.getStudentStatus());
        profile.put("difficultyLevel", difficultyLabel(user.getDifficultyLevel()));
        return profile;
    }

    private String collegeName(Long orgId) {
        if (orgId == null) {
            return null;
        }
        SysOrg org = orgMapper.selectById(orgId);
        return org == null ? null : org.getOrgName();
    }

    private String difficultyLabel(Integer level) {
        if (level == null) {
            return null;
        }
        return switch (level) {
            case 3 -> "特别困难";
            case 2 -> "困难";
            case 1 -> "一般困难";
            default -> "未认定";
        };
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }
}

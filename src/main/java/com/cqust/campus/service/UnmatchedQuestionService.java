package com.cqust.campus.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.SysUser;
import com.cqust.campus.domain.entity.UnmatchedQuestion;
import com.cqust.campus.mapper.SysUserMapper;
import com.cqust.campus.mapper.UnmatchedQuestionMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * P4-03 未命中问题分析：按归一化哈希聚合频次，支持处理（已处理/已忽略/重新打开），
 * 已处理问题再次出现时自动重新打开，形成“发现—补充—验证”的闭环。
 */
@Service
public class UnmatchedQuestionService {

    private static final Logger log = LoggerFactory.getLogger(UnmatchedQuestionService.class);

    private final UnmatchedQuestionMapper unmatchedMapper;
    private final SysUserMapper userMapper;

    public UnmatchedQuestionService(UnmatchedQuestionMapper unmatchedMapper, SysUserMapper userMapper) {
        this.unmatchedMapper = unmatchedMapper;
        this.userMapper = userMapper;
    }

    public void record(String question, int reason) {
        if (question == null || question.isBlank()) {
            return;
        }
        String hash = sha256(normalize(question));
        LocalDateTime now = LocalDateTime.now();
        UnmatchedQuestion existing = unmatchedMapper.selectOne(new QueryWrapper<UnmatchedQuestion>()
                .eq("question_hash", hash)
                .last("limit 1"));
        if (existing == null) {
            UnmatchedQuestion row = new UnmatchedQuestion();
            row.setQuestion(trimTo(question.trim(), 500));
            row.setQuestionHash(hash);
            row.setReason(reason);
            row.setOccurCount(1);
            row.setFirstSeenAt(now);
            row.setLastSeenAt(now);
            row.setStatus(0);
            try {
                unmatchedMapper.insert(row);
                log.info("未命中问题新增 question={} reason={}", row.getQuestion(), reason);
                return;
            } catch (DuplicateKeyException e) {
                existing = unmatchedMapper.selectOne(new QueryWrapper<UnmatchedQuestion>()
                        .eq("question_hash", hash)
                        .last("limit 1"));
                if (existing == null) {
                    return;
                }
            }
        }
        UpdateWrapper<UnmatchedQuestion> update = new UpdateWrapper<UnmatchedQuestion>()
                .eq("id", existing.getId())
                .setSql("occur_count = occur_count + 1")
                .set("last_seen_at", now)
                .set("reason", reason)
                .set("updated_at", now);
        if (existing.getStatus() != null && existing.getStatus() == 1) {
            // 已处理的问题再次出现：重新待处理，便于复核补充效果
            update.set("status", 0);
        }
        unmatchedMapper.update(null, update);
    }

    public Map<String, Object> page(Integer status, String keyword, long current, long size) {
        Page<UnmatchedQuestion> page = new Page<>(Math.max(current, 1), Math.min(Math.max(size, 1), 50));
        QueryWrapper<UnmatchedQuestion> query = new QueryWrapper<>();
        if (status != null) {
            query.eq("status", status);
        }
        if (keyword != null && !keyword.isBlank()) {
            query.like("question", keyword.trim());
        }
        query.orderByDesc("occur_count").orderByDesc("last_seen_at");
        Page<UnmatchedQuestion> result = unmatchedMapper.selectPage(page, query);

        List<Long> handlerIds = result.getRecords().stream()
                .map(UnmatchedQuestion::getHandledBy)
                .filter(java.util.Objects::nonNull)
                .distinct().toList();
        Map<Long, String> handlerNames = handlerIds.isEmpty() ? Map.of()
                : userMapper.selectBatchIds(handlerIds).stream()
                .collect(Collectors.toMap(SysUser::getId, this::displayName, (a, b) -> a));

        List<Map<String, Object>> rows = new ArrayList<>();
        for (UnmatchedQuestion row : result.getRecords()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", row.getId());
            item.put("question", row.getQuestion());
            item.put("reason", row.getReason());
            item.put("reasonText", reasonText(row.getReason()));
            item.put("occurCount", row.getOccurCount());
            item.put("firstSeenAt", row.getFirstSeenAt());
            item.put("lastSeenAt", row.getLastSeenAt());
            item.put("status", row.getStatus());
            item.put("statusText", statusText(row.getStatus()));
            item.put("handleNote", row.getHandleNote());
            item.put("handledBy", row.getHandledBy());
            item.put("handlerName", row.getHandledBy() == null ? null
                    : handlerNames.getOrDefault(row.getHandledBy(), "管理员#" + row.getHandledBy()));
            rows.add(item);
        }
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("records", rows);
        view.put("total", result.getTotal());
        view.put("size", result.getSize());
        view.put("current", result.getCurrent());
        return view;
    }

    public void handle(long operatorId, long id, int status, String note) {
        if (status != 1 && status != 2) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "处理状态仅支持：1 已处理 / 2 已忽略");
        }
        UnmatchedQuestion row = requireQuestion(id);
        if (row.getStatus() != null && row.getStatus() == status) {
            return;
        }
        unmatchedMapper.update(null, new UpdateWrapper<UnmatchedQuestion>()
                .eq("id", id)
                .set("status", status)
                .set("handle_note", note == null || note.isBlank()
                        ? (status == 1 ? "已处理" : "已忽略") : note.trim())
                .set("handled_by", operatorId)
                .set("updated_at", LocalDateTime.now()));
        log.info("未命中问题处理 id={} status={} by={}", id, status, operatorId);
    }

    public void reopen(long id) {
        UnmatchedQuestion row = requireQuestion(id);
        if (row.getStatus() != null && row.getStatus() == 0) {
            return;
        }
        unmatchedMapper.update(null, new UpdateWrapper<UnmatchedQuestion>()
                .eq("id", id)
                .set("status", 0)
                .set("updated_at", LocalDateTime.now()));
    }

    public Map<String, Object> summary() {
        List<Map<String, Object>> rows = unmatchedMapper.selectMaps(new QueryWrapper<UnmatchedQuestion>()
                .select("status AS status", "COUNT(*) AS c", "COALESCE(SUM(occur_count), 0) AS total_occur")
                .groupBy("status"));
        Map<Integer, Long> counts = new LinkedHashMap<>();
        long totalOccur = 0;
        for (Map<String, Object> row : rows) {
            Object status = valueIgnoreCase(row, "status");
            Object count = valueIgnoreCase(row, "c");
            Object occur = valueIgnoreCase(row, "total_occur");
            if (status != null && count != null) {
                counts.put(((Number) status).intValue(), ((Number) count).longValue());
            }
            if (occur != null) {
                totalOccur += ((Number) occur).longValue();
            }
        }
        long pending = counts.getOrDefault(0, 0L);
        long handled = counts.getOrDefault(1, 0L);
        long ignored = counts.getOrDefault(2, 0L);
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("pending", pending);
        view.put("handled", handled);
        view.put("ignored", ignored);
        view.put("totalCount", pending + handled + ignored);
        view.put("totalOccur", totalOccur);
        return view;
    }

    private String displayName(SysUser user) {
        if (user.getRealName() != null && !user.getRealName().isBlank()) {
            return user.getRealName();
        }
        if (user.getStudentNo() != null) {
            return user.getStudentNo();
        }
        if (user.getWorkNo() != null) {
            return user.getWorkNo();
        }
        return "用户#" + user.getId();
    }

    private UnmatchedQuestion requireQuestion(long id) {        UnmatchedQuestion row = unmatchedMapper.selectById(id);
        if (row == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "未命中问题不存在：" + id);
        }
        return row;
    }

    private String normalize(String question) {
        return question.toLowerCase(Locale.ROOT)
                .replaceAll("\\s+", "")
                .replaceAll("[\\p{P}\\p{S}]", "");
    }

    private String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                builder.append(String.format("%02x", b));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    private String trimTo(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }

    private Object valueIgnoreCase(Map<String, Object> row, String key) {
        for (Map.Entry<String, Object> entry : row.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(key)) {
                return entry.getValue();
            }
        }
        return null;
    }

    private String reasonText(Integer reason) {
        if (reason == null) {
            return "未知";
        }
        return switch (reason) {
            case 1 -> "无召回";
            case 2 -> "低置信";
            case 3 -> "无匹配流程";
            default -> "未知";
        };
    }

    private String statusText(Integer status) {
        if (status == null) {
            return "待处理";
        }
        return switch (status) {
            case 0 -> "待处理";
            case 1 -> "已处理";
            case 2 -> "已忽略";
            default -> "未知";
        };
    }
}

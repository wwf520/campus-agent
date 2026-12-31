package com.cqust.campus.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.BizItem;
import com.cqust.campus.domain.entity.BizItemMaterial;
import com.cqust.campus.domain.entity.SysAttachment;
import com.cqust.campus.domain.entity.SysOrg;
import com.cqust.campus.domain.entity.SysUser;
import com.cqust.campus.mapper.BizItemMapper;
import com.cqust.campus.mapper.BizItemMaterialMapper;
import com.cqust.campus.mapper.SysAttachmentMapper;
import com.cqust.campus.mapper.SysOrgMapper;
import com.cqust.campus.mapper.SysUserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 个性化材料清单（P3-03）：按学生档案生成清单，系统已有数据（困难认定、学籍）
 * 自动归集并写入附件归档，学生只需处理 TODO 项。
 */
@Service
public class MaterialChecklistService {

    private static final Logger log = LoggerFactory.getLogger(MaterialChecklistService.class);
    private static final String ARCHIVE_BIZ_TYPE = "material_archive";

    private final BizItemMapper itemMapper;
    private final BizItemMaterialMapper materialMapper;
    private final SysUserMapper userMapper;
    private final SysOrgMapper orgMapper;
    private final SysAttachmentMapper attachmentMapper;

    public MaterialChecklistService(BizItemMapper itemMapper,
                                    BizItemMaterialMapper materialMapper,
                                    SysUserMapper userMapper,
                                    SysOrgMapper orgMapper,
                                    SysAttachmentMapper attachmentMapper) {
        this.itemMapper = itemMapper;
        this.materialMapper = materialMapper;
        this.userMapper = userMapper;
        this.orgMapper = orgMapper;
        this.attachmentMapper = attachmentMapper;
    }

    public MaterialChecklistResult generate(long userId, long itemId,
                                            String difficultyOverride, String enrollmentOverride) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        BizItem item = itemMapper.selectById(itemId);
        if (item == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "事项不存在：" + itemId);
        }
        List<BizItemMaterial> materials = materialMapper.selectList(
                new QueryWrapper<BizItemMaterial>().eq("item_id", itemId).orderByAsc("sort_no"));

        int difficultyLevel = resolveDifficulty(user, difficultyOverride);
        String enrollmentStatus = enrollmentOverride != null && !enrollmentOverride.isBlank()
                ? enrollmentOverride : user.getStudentStatus();
        Map<String, Object> profile = buildProfile(user, difficultyLevel, enrollmentStatus);

        List<MaterialChecklistItem> items = new ArrayList<>(materials.size());
        int requiredTotal = 0;
        int autoCollected = 0;
        for (BizItemMaterial material : materials) {
            boolean required = material.getRequired() == null || material.getRequired() == 1;
            AutoCollect auto = tryAutoCollect(material, user, difficultyLevel, profile);
            if (required) {
                requiredTotal++;
                if (auto.autoCollected) {
                    autoCollected++;
                    archive(userId, itemId, material, auto);
                }
            }
            items.add(new MaterialChecklistItem(
                    material.getId(),
                    material.getMaterialName(),
                    material.getCopies() == null ? 1 : material.getCopies(),
                    material.getObtainWay(),
                    material.getNeedSeal() != null && material.getNeedSeal() == 1,
                    required,
                    auto.autoCollected,
                    auto.autoCollected ? "AUTO_COLLECTED" : "TODO",
                    auto.source,
                    auto.note,
                    material.getOfflinePaper() != null && material.getOfflinePaper() == 1,
                    material.getNeedUpload() != null && material.getNeedUpload() == 1));
        }
        int todo = items.stream().filter(item1 -> item1.required() && !item1.autoCollected()).toList().size();
        int progress = requiredTotal == 0 ? 100 : (int) Math.round(autoCollected * 100.0 / requiredTotal);
        return new MaterialChecklistResult(itemId, item.getItemName(), profile, items,
                requiredTotal, autoCollected, todo, progress);
    }

    private Map<String, Object> buildProfile(SysUser user, int difficultyLevel, String enrollmentStatus) {
        Map<String, Object> profile = new LinkedHashMap<>();
        profile.put("name", user.getRealName());
        profile.put("studentNo", user.getStudentNo());
        profile.put("grade", user.getGrade());
        profile.put("major", user.getMajor());
        profile.put("college", collegeName(user.getOrgId()));
        profile.put("enrollmentStatus", enrollmentStatus);
        profile.put("difficultyLevel", difficultyLabel(difficultyLevel));
        return profile;
    }

    private String collegeName(Long orgId) {
        if (orgId == null) {
            return null;
        }
        SysOrg org = orgMapper.selectById(orgId);
        return org == null ? null : org.getOrgName();
    }

    private int resolveDifficulty(SysUser user, String override) {
        if (override != null && !override.isBlank()) {
            return switch (override.trim()) {
                case "特别困难" -> 3;
                case "困难" -> 2;
                case "一般困难" -> 1;
                default -> 0;
            };
        }
        return user.getDifficultyLevel() == null ? 0 : user.getDifficultyLevel();
    }

    private AutoCollect tryAutoCollect(BizItemMaterial material, SysUser user,
                                       int difficultyLevel, Map<String, Object> profile) {
        String name = material.getMaterialName() == null ? "" : material.getMaterialName();
        boolean hasStudentArchive = user.getStudentNo() != null && !user.getStudentNo().isBlank();
        if (name.contains("认定表") || name.contains("困难认定")) {
            if (difficultyLevel > 0) {
                return new AutoCollect(true, "学工系统",
                        "已归集本学年家庭经济困难认定结果：" + difficultyLabel(difficultyLevel) + "，无需上传");
            }
            return new AutoCollect(false, null, "需先在学院完成家庭经济困难认定");
        }
        if (name.contains("学籍") || name.contains("在读证明") || name.contains("成绩单")) {
            if (hasStudentArchive) {
                return new AutoCollect(true, "教务系统",
                        "已归集学籍信息（" + profile.get("grade") + "级 · " + profile.get("major") + "），无需上传");
            }
            return new AutoCollect(false, null, "学籍档案未关联，请上传或联系教务处");
        }
        return new AutoCollect(false, null, null);
    }

    /** 免提交项自动归档到 sys_attachment（按 用户+事项+材料 幂等）。 */
    private void archive(long userId, long itemId, BizItemMaterial material, AutoCollect auto) {
        try {
            String archiveName = material.getMaterialName() + "（系统归集）";
            Long existing = attachmentMapper.selectCount(new QueryWrapper<SysAttachment>()
                    .eq("biz_type", ARCHIVE_BIZ_TYPE)
                    .eq("biz_id", itemId)
                    .eq("file_name", archiveName)
                    .eq("uploader_id", userId));
            if (existing != null && existing > 0) {
                return;
            }
            SysAttachment attachment = new SysAttachment();
            attachment.setBizType(ARCHIVE_BIZ_TYPE);
            attachment.setBizId(itemId);
            attachment.setFileName(archiveName);
            attachment.setStoragePath("system://" + (auto.source == null ? "archive" : auto.source));
            attachment.setFileSize(0L);
            attachment.setUploaderId(userId);
            attachmentMapper.insert(attachment);
        } catch (Exception e) {
            log.warn("材料归集归档失败 userId={} itemId={}: {}", userId, itemId, e.getMessage());
        }
    }

    private String difficultyLabel(int level) {
        return switch (level) {
            case 3 -> "特别困难";
            case 2 -> "困难";
            case 1 -> "一般困难";
            default -> "未认定";
        };
    }

    private record AutoCollect(boolean autoCollected, String source, String note) {
    }
}

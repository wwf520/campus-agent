package com.cqust.campus.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.BizApplication;
import com.cqust.campus.domain.entity.BizApplicationMaterial;
import com.cqust.campus.domain.entity.BizApprovalRecord;
import com.cqust.campus.domain.entity.BizItemMaterial;
import com.cqust.campus.domain.entity.BizItemStep;
import com.cqust.campus.domain.entity.SysAttachment;
import com.cqust.campus.domain.entity.SysUser;
import com.cqust.campus.mapper.BizApplicationMapper;
import com.cqust.campus.mapper.BizApplicationMaterialMapper;
import com.cqust.campus.mapper.BizApprovalRecordMapper;
import com.cqust.campus.mapper.BizItemMaterialMapper;
import com.cqust.campus.mapper.BizItemStepMapper;
import com.cqust.campus.mapper.SysAttachmentMapper;
import com.cqust.campus.mapper.SysUserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 佐证材料附件：学生表单页上传电子佐证（经 ObjectStorageService 落本地目录/ MinIO，
 * sys_attachment 记账），提交时绑定到办件材料（biz_application_material.attachment_id），
 * 审批端按办件查看/下载，权限与办件详情一致。
 */
@Service
public class MaterialAttachmentService {

    private static final Logger log = LoggerFactory.getLogger(MaterialAttachmentService.class);
    public static final String BIZ_TYPE = "application_material";
    private static final long MAX_FILE_SIZE = 10L * 1024 * 1024;
    private static final Set<String> ALLOWED_EXT = Set.of("pdf", "jpg", "jpeg", "png", "doc", "docx");

    private final SysAttachmentMapper attachmentMapper;
    private final BizItemMaterialMapper materialMapper;
    private final BizApplicationMapper applicationMapper;
    private final BizApplicationMaterialMapper applicationMaterialMapper;
    private final BizItemStepMapper stepMapper;
    private final BizApprovalRecordMapper recordMapper;
    private final SysUserMapper userMapper;
    private final ApproverResolver approverResolver;
    private final ObjectStorageService objectStorageService;

    public MaterialAttachmentService(SysAttachmentMapper attachmentMapper,
                                     BizItemMaterialMapper materialMapper,
                                     BizApplicationMapper applicationMapper,
                                     BizApplicationMaterialMapper applicationMaterialMapper,
                                     BizItemStepMapper stepMapper,
                                     BizApprovalRecordMapper recordMapper,
                                     SysUserMapper userMapper,
                                     ApproverResolver approverResolver,
                                     ObjectStorageService objectStorageService) {
        this.attachmentMapper = attachmentMapper;
        this.materialMapper = materialMapper;
        this.applicationMapper = applicationMapper;
        this.applicationMaterialMapper = applicationMaterialMapper;
        this.stepMapper = stepMapper;
        this.recordMapper = recordMapper;
        this.userMapper = userMapper;
        this.approverResolver = approverResolver;
        this.objectStorageService = objectStorageService;
    }

    public record AttachmentFile(String fileName, String mimeType, byte[] content) {
    }

    public Map<String, Object> upload(long userId, long itemId, long materialId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "请选择要上传的附件文件");
        }
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "单个文件不能超过 10MB");
        }
        String fileName = sanitizeName(file.getOriginalFilename());
        String ext = extensionOf(fileName);
        if (!ALLOWED_EXT.contains(ext)) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "仅支持上传 PDF、图片（jpg/png）或 Word（doc/docx）格式的附件");
        }
        BizItemMaterial material = materialMapper.selectById(materialId);
        if (material == null || material.getItemId() == null || material.getItemId() != itemId) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "材料要求不存在：" + materialId);
        }
        if (material.getNeedUpload() == null || material.getNeedUpload() != 1) {
            throw new BusinessException(ErrorCode.PARAM_ERROR,
                    "材料《" + material.getMaterialName() + "》无需上传附件");
        }
        String storagePath = objectStorageService.store(file, BIZ_TYPE);
        if (storagePath == null) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "文件存储失败，请稍后重试");
        }
        SysAttachment attachment = new SysAttachment();
        attachment.setBizType(BIZ_TYPE);
        attachment.setFileName(fileName);
        attachment.setStoragePath(storagePath);
        attachment.setFileSize(file.getSize());
        attachment.setMimeType(file.getContentType());
        attachment.setUploaderId(userId);
        attachment.setCreatedAt(LocalDateTime.now());
        attachmentMapper.insert(attachment);
        log.info("附件上传 attachmentId={} itemId={} materialId={} by={} path={}",
                attachment.getId(), itemId, materialId, userId, storagePath);
        Map<String, Object> view = attachmentView(attachment);
        view.put("materialId", materialId);
        return view;
    }

    public void delete(long userId, long attachmentId) {
        SysAttachment attachment = attachmentMapper.selectById(attachmentId);
        if (attachment == null || !BIZ_TYPE.equals(attachment.getBizType())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "附件不存在：" + attachmentId);
        }
        if (attachment.getUploaderId() == null || attachment.getUploaderId() != userId) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "仅上传人可删除该附件");
        }
        if (attachment.getBizId() != null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "材料已随办件提交，不可删除");
        }
        attachmentMapper.deleteById(attachmentId);
        objectStorageService.delete(attachment.getStoragePath());
    }

    /**
     * 提交前校验上传的佐证附件：材料归属当前事项且需上传、附件存在且为本人上传、未被其他办件占用。
     */
    public Map<Long, SysAttachment> validateForSubmit(long userId, long itemId, Map<Long, Long> materialAttachments) {
        if (materialAttachments == null || materialAttachments.isEmpty()) {
            return Map.of();
        }
        Map<Long, SysAttachment> result = new LinkedHashMap<>();
        for (Map.Entry<Long, Long> entry : materialAttachments.entrySet()) {
            Long materialId = entry.getKey();
            Long attachmentId = entry.getValue();
            if (materialId == null || attachmentId == null) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "附件参数不完整");
            }
            BizItemMaterial material = materialMapper.selectById(materialId);
            if (material == null || material.getItemId() == null || material.getItemId() != itemId) {
                throw new BusinessException(ErrorCode.PARAM_ERROR, "上传的附件不属于当前事项");
            }
            if (material.getNeedUpload() == null || material.getNeedUpload() != 1) {
                throw new BusinessException(ErrorCode.PARAM_ERROR,
                        "材料《" + material.getMaterialName() + "》无需上传附件");
            }
            SysAttachment attachment = attachmentMapper.selectById(attachmentId);
            if (attachment == null || !BIZ_TYPE.equals(attachment.getBizType())) {
                throw new BusinessException(ErrorCode.PARAM_ERROR,
                        "《" + material.getMaterialName() + "》的附件文件不存在，请重新上传");
            }
            if (attachment.getUploaderId() == null || attachment.getUploaderId() != userId) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "只能提交本人上传的附件");
            }
            if (attachment.getBizId() != null) {
                throw new BusinessException(ErrorCode.PARAM_ERROR,
                        "《" + material.getMaterialName() + "》的附件已关联其他办件，请重新上传");
            }
            result.put(materialId, attachment);
        }
        return result;
    }

    /** 提交成功后：附件关联办件并写入办件材料表（每项材料对应最近上传的一个附件）。 */
    public void bindToApplication(long applicationId, Map<Long, SysAttachment> attachments) {
        if (attachments == null || attachments.isEmpty()) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        for (Map.Entry<Long, SysAttachment> entry : attachments.entrySet()) {
            Long materialId = entry.getKey();
            SysAttachment attachment = entry.getValue();
            attachmentMapper.update(null, new UpdateWrapper<SysAttachment>()
                    .eq("id", attachment.getId())
                    .set("biz_id", applicationId));
            attachment.setBizId(applicationId);
            LocalDateTime uploadedAt = attachment.getCreatedAt() == null ? now : attachment.getCreatedAt();
            BizApplicationMaterial existing = applicationMaterialMapper.selectOne(
                    new QueryWrapper<BizApplicationMaterial>()
                            .eq("application_id", applicationId)
                            .eq("material_id", materialId)
                            .last("limit 1"));
            if (existing == null) {
                BizApplicationMaterial row = new BizApplicationMaterial();
                row.setApplicationId(applicationId);
                row.setMaterialId(materialId);
                row.setAttachmentId(attachment.getId());
                row.setStatus(0);
                row.setUploadedAt(uploadedAt);
                applicationMaterialMapper.insert(row);
            } else {
                existing.setAttachmentId(attachment.getId());
                existing.setUploadedAt(uploadedAt);
                applicationMaterialMapper.updateById(existing);
            }
        }
    }

    /** 办件各材料已上传的佐证附件视图（key=materialId）。 */
    public Map<Long, Map<String, Object>> attachmentsByMaterial(long applicationId) {
        Map<Long, Map<String, Object>> result = new LinkedHashMap<>();
        List<BizApplicationMaterial> rows = applicationMaterialMapper.selectList(
                new QueryWrapper<BizApplicationMaterial>()
                        .eq("application_id", applicationId)
                        .isNotNull("attachment_id"));
        if (rows == null || rows.isEmpty()) {
            return result;
        }
        List<Long> attachmentIds = rows.stream().map(BizApplicationMaterial::getAttachmentId)
                .filter(Objects::nonNull).distinct().toList();
        if (attachmentIds.isEmpty()) {
            return result;
        }
        Map<Long, SysAttachment> files = attachmentMapper.selectBatchIds(attachmentIds).stream()
                .collect(Collectors.toMap(SysAttachment::getId, file -> file, (a, b) -> a));
        for (BizApplicationMaterial row : rows) {
            SysAttachment file = row.getAttachmentId() == null ? null : files.get(row.getAttachmentId());
            if (file == null) {
                continue;
            }
            Map<String, Object> view = attachmentView(file);
            if (row.getUploadedAt() != null) {
                view.put("uploadedAt", row.getUploadedAt());
            }
            result.put(row.getMaterialId(), view);
        }
        return result;
    }

    /** 下载佐证附件：未绑定办件时仅上传人可下载；已绑定办件时按办件详情权限校验。 */
    public AttachmentFile download(long userId, boolean admin, long attachmentId) {
        SysAttachment attachment = attachmentMapper.selectById(attachmentId);
        if (attachment == null || !BIZ_TYPE.equals(attachment.getBizType())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "附件不存在：" + attachmentId);
        }
        if (attachment.getBizId() == null) {
            if (attachment.getUploaderId() == null || attachment.getUploaderId() != userId) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "无权下载该附件");
            }
        } else if (!canAccessApplication(attachment.getBizId(), userId, admin)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权下载该附件");
        }
        try (InputStream input = objectStorageService.load(attachment.getStoragePath())) {
            return new AttachmentFile(attachment.getFileName(), attachment.getMimeType(), input.readAllBytes());
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "附件读取失败：" + e.getMessage());
        }
    }

    private boolean canAccessApplication(long applicationId, long userId, boolean admin) {
        BizApplication application = applicationMapper.selectById(applicationId);
        if (application == null) {
            return false;
        }
        if (admin) {
            return true;
        }
        if (application.getUserId() != null && application.getUserId() == userId) {
            return true;
        }
        SysUser owner = application.getUserId() == null ? null : userMapper.selectById(application.getUserId());
        boolean counselor = owner != null && owner.getCounselorId() != null && owner.getCounselorId() == userId;
        if (counselor) {
            return true;
        }
        List<BizItemStep> steps = stepMapper.selectList(new QueryWrapper<BizItemStep>()
                .eq("item_id", application.getItemId())
                .orderByAsc("step_no"));
        int current = application.getCurrentStepNo() == null ? 1 : application.getCurrentStepNo();
        BizItemStep step = steps.stream()
                .filter(item -> item.getStepNo() != null && item.getStepNo() == current)
                .findFirst().orElse(null);
        if (step != null && approverResolver.canHandleStep(step, userId, owner)) {
            return true;
        }
        Long handled = recordMapper.selectCount(new QueryWrapper<BizApprovalRecord>()
                .eq("application_id", applicationId)
                .eq("handler_user_id", userId)
                .in("action", List.of(1, 2, 3)));
        return handled != null && handled > 0;
    }

    private Map<String, Object> attachmentView(SysAttachment attachment) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("attachmentId", attachment.getId());
        view.put("fileName", attachment.getFileName());
        view.put("fileSize", attachment.getFileSize());
        view.put("mimeType", attachment.getMimeType());
        view.put("uploadedAt", attachment.getCreatedAt());
        return view;
    }

    private String sanitizeName(String original) {
        String name = original == null || original.isBlank() ? "附件" : original.trim();
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        return name.length() > 200 ? name.substring(name.length() - 200) : name;
    }

    private String extensionOf(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot < 0 ? "" : fileName.substring(dot + 1).toLowerCase();
    }
}

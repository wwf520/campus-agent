package com.cqust.campus.service;

import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.BizApplication;
import com.cqust.campus.domain.entity.BizItemMaterial;
import com.cqust.campus.domain.entity.SysAttachment;
import com.cqust.campus.domain.entity.SysUser;
import com.cqust.campus.mapper.BizApplicationMapper;
import com.cqust.campus.mapper.BizApplicationMaterialMapper;
import com.cqust.campus.mapper.BizApprovalRecordMapper;
import com.cqust.campus.mapper.BizItemMaterialMapper;
import com.cqust.campus.mapper.BizItemStepMapper;
import com.cqust.campus.mapper.SysAttachmentMapper;
import com.cqust.campus.mapper.SysUserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 佐证材料附件单测：上传校验与本地存储记账、删除归属校验、提交校验、下载权限。
 */
@ExtendWith(MockitoExtension.class)
class MaterialAttachmentServiceTest {

    @Mock
    private SysAttachmentMapper attachmentMapper;
    @Mock
    private BizItemMaterialMapper materialMapper;
    @Mock
    private BizApplicationMapper applicationMapper;
    @Mock
    private BizApplicationMaterialMapper applicationMaterialMapper;
    @Mock
    private BizItemStepMapper stepMapper;
    @Mock
    private BizApprovalRecordMapper recordMapper;
    @Mock
    private SysUserMapper userMapper;
    @Mock
    private ApproverResolver approverResolver;
    @Mock
    private ObjectStorageService objectStorageService;

    private MaterialAttachmentService service;

    @BeforeEach
    void setUp() {
        service = new MaterialAttachmentService(attachmentMapper, materialMapper, applicationMapper,
                applicationMaterialMapper, stepMapper, recordMapper, userMapper, approverResolver,
                objectStorageService);
    }

    private BizItemMaterial uploadMaterial(int needUpload) {
        BizItemMaterial material = new BizItemMaterial();
        material.setId(12L);
        material.setItemId(1L);
        material.setMaterialName("家庭经济困难佐证材料");
        material.setNeedUpload(needUpload);
        return material;
    }

    private SysAttachment attachment(long id, Long bizId) {
        SysAttachment attachment = new SysAttachment();
        attachment.setId(id);
        attachment.setBizType(MaterialAttachmentService.BIZ_TYPE);
        attachment.setBizId(bizId);
        attachment.setFileName("低保证明.pdf");
        attachment.setStoragePath("local://application_material/202612/" + id + ".pdf");
        attachment.setFileSize(5L);
        attachment.setMimeType("application/pdf");
        attachment.setUploaderId(2L);
        return attachment;
    }

    @Test
    void uploadStoresFileLocallyAndRecordsAttachment() {
        when(materialMapper.selectById(12L)).thenReturn(uploadMaterial(1));
        when(objectStorageService.store(any(), eq("application_material")))
                .thenReturn("local://application_material/202612/abc.pdf");
        when(attachmentMapper.insert(any(SysAttachment.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, SysAttachment.class).setId(77L);
            return 1;
        });
        MockMultipartFile file = new MockMultipartFile("file", "低保证明.pdf", "application/pdf",
                "PDFDATA".getBytes(StandardCharsets.UTF_8));

        Map<String, Object> view = service.upload(2L, 1L, 12L, file);

        assertEquals(77L, ((Number) view.get("attachmentId")).longValue());
        assertEquals(12L, ((Number) view.get("materialId")).longValue());
        assertEquals("低保证明.pdf", view.get("fileName"));
        assertEquals("local://application_material/202612/abc.pdf",
                objectStorageService.store(file, "application_material"));
        ArgumentCaptor<SysAttachment> captor = ArgumentCaptor.forClass(SysAttachment.class);
        verify(attachmentMapper).insert(captor.capture());
        assertEquals("application_material", captor.getValue().getBizType());
        assertEquals(2L, captor.getValue().getUploaderId());
        assertEquals("local://application_material/202612/abc.pdf", captor.getValue().getStoragePath());
        assertEquals(7L, captor.getValue().getFileSize());
    }

    @Test
    void uploadRejectsDisallowedTypeAndNonUploadMaterial() {
        MockMultipartFile exe = new MockMultipartFile("file", "evil.exe", "application/octet-stream",
                "x".getBytes(StandardCharsets.UTF_8));
        BusinessException badType = assertThrows(BusinessException.class,
                () -> service.upload(2L, 1L, 12L, exe));
        assertEquals(ErrorCode.PARAM_ERROR.getCode(), badType.getCode());

        when(materialMapper.selectById(1L)).thenReturn(uploadMaterial(0));
        MockMultipartFile pdf = new MockMultipartFile("file", "a.pdf", "application/pdf",
                "x".getBytes(StandardCharsets.UTF_8));
        BusinessException notNeedUpload = assertThrows(BusinessException.class,
                () -> service.upload(2L, 1L, 1L, pdf));
        assertEquals(ErrorCode.PARAM_ERROR.getCode(), notNeedUpload.getCode());
        assertTrue(notNeedUpload.getMessage().contains("无需上传"));
        verify(objectStorageService, never()).store(any(), any());
    }

    @Test
    void deleteOnlyAllowedForUploaderOfUnboundAttachment() {
        when(attachmentMapper.selectById(9L)).thenReturn(attachment(9L, null));

        BusinessException other = assertThrows(BusinessException.class,
                () -> service.delete(3L, 9L));
        assertEquals(ErrorCode.FORBIDDEN.getCode(), other.getCode());
        verify(attachmentMapper, never()).deleteById(anyLong());

        service.delete(2L, 9L);

        verify(attachmentMapper).deleteById(9L);
        verify(objectStorageService).delete("local://application_material/202612/9.pdf");
    }

    @Test
    void deleteRejectedAfterBoundToApplication() {
        when(attachmentMapper.selectById(9L)).thenReturn(attachment(9L, 88L));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.delete(2L, 9L));

        assertEquals(ErrorCode.PARAM_ERROR.getCode(), error.getCode());
        assertTrue(error.getMessage().contains("不可删除"));
    }

    @Test
    void validateForSubmitChecksOwnershipAndFreshness() {
        when(materialMapper.selectById(12L)).thenReturn(uploadMaterial(1));
        when(attachmentMapper.selectById(77L)).thenReturn(attachment(77L, null));

        Map<Long, SysAttachment> validated = service.validateForSubmit(2L, 1L, Map.of(12L, 77L));
        assertEquals(77L, validated.get(12L).getId());

        BusinessException otherUser = assertThrows(BusinessException.class,
                () -> service.validateForSubmit(3L, 1L, Map.of(12L, 77L)));
        assertEquals(ErrorCode.FORBIDDEN.getCode(), otherUser.getCode());

        SysAttachment bound = attachment(78L, 99L);
        when(attachmentMapper.selectById(78L)).thenReturn(bound);
        BusinessException boundError = assertThrows(BusinessException.class,
                () -> service.validateForSubmit(2L, 1L, Map.of(12L, 78L)));
        assertEquals(ErrorCode.PARAM_ERROR.getCode(), boundError.getCode());
    }

    @Test
    void downloadAllowsUploaderForDraftAndOwnerForBoundApplication() throws Exception {
        SysAttachment draft = attachment(9L, null);
        when(attachmentMapper.selectById(9L)).thenReturn(draft);
        when(objectStorageService.load(draft.getStoragePath())).thenReturn(
                new ByteArrayInputStream("PDFDATA".getBytes(StandardCharsets.UTF_8)));

        BusinessException denied = assertThrows(BusinessException.class,
                () -> service.download(3L, false, 9L));
        assertEquals(ErrorCode.FORBIDDEN.getCode(), denied.getCode());

        MaterialAttachmentService.AttachmentFile file = service.download(2L, false, 9L);
        assertEquals("低保证明.pdf", file.fileName());
        assertEquals("PDFDATA", new String(file.content(), StandardCharsets.UTF_8));

        SysAttachment bound = attachment(10L, 88L);
        when(attachmentMapper.selectById(10L)).thenReturn(bound);
        when(objectStorageService.load(bound.getStoragePath())).thenReturn(
                new ByteArrayInputStream("PDFDATA".getBytes(StandardCharsets.UTF_8)));
        BizApplication application = new BizApplication();
        application.setId(88L);
        application.setUserId(2L);
        application.setItemId(1L);
        application.setCurrentStepNo(1);
        when(applicationMapper.selectById(88L)).thenReturn(application);
        SysUser owner = new SysUser();
        owner.setId(2L);
        owner.setCounselorId(5L);
        when(userMapper.selectById(2L)).thenReturn(owner);
        when(stepMapper.selectList(any())).thenReturn(List.of());
        when(recordMapper.selectCount(any())).thenReturn(0L);

        assertEquals("低保证明.pdf", service.download(2L, false, 10L).fileName());
        assertEquals("低保证明.pdf", service.download(5L, false, 10L).fileName());
        BusinessException outsider = assertThrows(BusinessException.class,
                () -> service.download(99L, false, 10L));
        assertEquals(ErrorCode.FORBIDDEN.getCode(), outsider.getCode());
    }
}

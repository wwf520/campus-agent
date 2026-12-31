package com.cqust.campus.service;

import com.cqust.campus.domain.entity.BizItem;
import com.cqust.campus.domain.entity.BizItemMaterial;
import com.cqust.campus.domain.entity.SysAttachment;
import com.cqust.campus.domain.entity.SysUser;
import com.cqust.campus.mapper.BizItemMapper;
import com.cqust.campus.mapper.BizItemMaterialMapper;
import com.cqust.campus.mapper.SysAttachmentMapper;
import com.cqust.campus.mapper.SysOrgMapper;
import com.cqust.campus.mapper.SysUserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 材料清单引擎单测：免提交归集、未认定回退、归集幂等与困难等级覆盖。
 */
@ExtendWith(MockitoExtension.class)
class MaterialChecklistServiceTest {

    @Mock
    private BizItemMapper itemMapper;
    @Mock
    private BizItemMaterialMapper materialMapper;
    @Mock
    private SysUserMapper userMapper;
    @Mock
    private SysOrgMapper orgMapper;
    @Mock
    private SysAttachmentMapper attachmentMapper;

    private MaterialChecklistService service;

    @BeforeEach
    void setUp() {
        service = new MaterialChecklistService(itemMapper, materialMapper, userMapper,
                orgMapper, attachmentMapper);
    }

    private SysUser user(int difficultyLevel, String studentNo) {
        SysUser user = new SysUser();
        user.setId(2L);
        user.setRealName("李文锐");
        user.setStudentNo(studentNo);
        user.setGrade("2023");
        user.setMajor("计算机科学与技术");
        user.setStudentStatus("在籍");
        user.setDifficultyLevel(difficultyLevel);
        return user;
    }

    private BizItem item() {
        BizItem item = new BizItem();
        item.setId(1L);
        item.setItemName("国家助学金申请");
        return item;
    }

    private BizItemMaterial material(long id, String name) {
        BizItemMaterial material = new BizItemMaterial();
        material.setId(id);
        material.setMaterialName(name);
        material.setCopies(1);
        material.setRequired(1);
        material.setNeedSeal(0);
        return material;
    }

    @Test
    void autoCollectsDifficultyCertificateAndArchives() {
        when(userMapper.selectById(2L)).thenReturn(user(3, "2025520537"));
        when(itemMapper.selectById(1L)).thenReturn(item());
        when(materialMapper.selectList(any())).thenReturn(List.of(
                material(11L, "国家助学金申请表"),
                material(12L, "家庭经济困难认定表"),
                material(13L, "身份证复印件")));
        when(attachmentMapper.selectCount(any())).thenReturn(0L);
        when(attachmentMapper.insert(any(SysAttachment.class))).thenReturn(1);

        MaterialChecklistResult result = service.generate(2L, 1L, null, null);

        assertEquals(3, result.requiredTotal());
        assertEquals(1, result.autoCollected());
        assertEquals(2, result.todo());
        assertEquals(33, result.progressPercent());
        MaterialChecklistItem certificate = result.items().stream()
                .filter(item1 -> item1.name().contains("认定表")).findFirst().orElseThrow();
        assertTrue(certificate.autoCollected());
        assertEquals("AUTO_COLLECTED", certificate.status());
        assertEquals("学工系统", certificate.source());
        assertEquals("特别困难", result.profile().get("difficultyLevel"));

        ArgumentCaptor<SysAttachment> captor = ArgumentCaptor.forClass(SysAttachment.class);
        verify(attachmentMapper).insert(captor.capture());
        assertEquals("material_archive", captor.getValue().getBizType());
        assertEquals(1L, captor.getValue().getBizId());
        assertTrue(captor.getValue().getFileName().contains("系统归集"));
    }

    @Test
    void leavesCertificateTodoWhenNotCertified() {
        when(userMapper.selectById(2L)).thenReturn(user(0, null));
        when(itemMapper.selectById(1L)).thenReturn(item());
        when(materialMapper.selectList(any())).thenReturn(List.of(
                material(12L, "家庭经济困难认定表")));

        MaterialChecklistResult result = service.generate(2L, 1L, null, null);

        MaterialChecklistItem certificate = result.items().get(0);
        assertFalse(certificate.autoCollected());
        assertEquals("TODO", certificate.status());
        assertEquals("未认定", result.profile().get("difficultyLevel"));
        assertEquals(0, result.progressPercent());
        verify(attachmentMapper, never()).insert(any(SysAttachment.class));
    }

    @Test
    void archiveIsIdempotentWhenAlreadyCollected() {
        when(userMapper.selectById(2L)).thenReturn(user(3, "2025520537"));
        when(itemMapper.selectById(1L)).thenReturn(item());
        when(materialMapper.selectList(any())).thenReturn(List.of(
                material(12L, "家庭经济困难认定表")));
        when(attachmentMapper.selectCount(any())).thenReturn(1L);

        MaterialChecklistResult result = service.generate(2L, 1L, null, null);

        assertTrue(result.items().get(0).autoCollected());
        verify(attachmentMapper, never()).insert(any(SysAttachment.class));
    }

    @Test
    void difficultyOverridePromotesAutoCollection() {
        when(userMapper.selectById(2L)).thenReturn(user(0, null));
        when(itemMapper.selectById(1L)).thenReturn(item());
        when(materialMapper.selectList(any())).thenReturn(List.of(
                material(12L, "家庭经济困难认定表")));
        when(attachmentMapper.selectCount(any())).thenReturn(0L);
        when(attachmentMapper.insert(any(SysAttachment.class))).thenReturn(1);

        MaterialChecklistResult result = service.generate(2L, 1L, "特别困难", null);

        assertTrue(result.items().get(0).autoCollected());
        assertEquals("特别困难", result.profile().get("difficultyLevel"));
    }

    @Test
    void studentArchiveMaterialsAutoCollected() {
        when(userMapper.selectById(2L)).thenReturn(user(0, "2025520537"));
        when(itemMapper.selectById(1L)).thenReturn(item());
        when(materialMapper.selectList(any())).thenReturn(List.of(
                material(14L, "在读证明")));
        when(attachmentMapper.selectCount(any())).thenReturn(0L);
        when(attachmentMapper.insert(any(SysAttachment.class))).thenReturn(1);

        MaterialChecklistResult result = service.generate(2L, 1L, null, null);

        assertTrue(result.items().get(0).autoCollected());
        assertEquals("教务系统", result.items().get(0).source());
    }

    @Test
    void exposesNeedUploadFlagForEvidenceMaterials() {
        when(userMapper.selectById(2L)).thenReturn(user(2, "2025520537"));
        when(itemMapper.selectById(1L)).thenReturn(item());
        BizItemMaterial evidence = material(15L, "家庭经济困难佐证材料");
        evidence.setRequired(0);
        evidence.setNeedUpload(1);
        when(materialMapper.selectList(any())).thenReturn(List.of(evidence));

        MaterialChecklistResult result = service.generate(2L, 1L, null, null);

        assertEquals(1, result.items().size());
        assertTrue(result.items().get(0).needUpload());
        assertFalse(result.items().get(0).required());
        assertFalse(result.items().get(0).offlinePaper());
    }
}

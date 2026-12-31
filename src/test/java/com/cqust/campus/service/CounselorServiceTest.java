package com.cqust.campus.service;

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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * C1/C2/C3 辅导员工作台测试：名下学生分页、困难等级配置校验与留痕。
 */
@ExtendWith(MockitoExtension.class)
class CounselorServiceTest {

    @Mock
    private SysUserMapper userMapper;
    @Mock
    private SysOrgMapper orgMapper;
    @Mock
    private BizDifficultyRecordMapper recordMapper;
    @Mock
    private LoginUserSnapshotService snapshotService;

    private CounselorService service;

    @BeforeEach
    void setUp() {
        service = new CounselorService(userMapper, orgMapper, recordMapper, snapshotService);
    }

    private SysUser student(long id, Long counselorId) {
        SysUser student = new SysUser();
        student.setId(id);
        student.setStudentNo("2025520537");
        student.setRealName("李文锐");
        student.setOrgId(1L);
        student.setCounselorId(counselorId);
        student.setGrade("2023");
        student.setMajor("计算机科学与技术");
        student.setStudentStatus("在读");
        student.setDifficultyLevel(3);
        student.setStatus(1);
        return student;
    }

    private SysOrg org(long id, String name) {
        SysOrg org = new SysOrg();
        org.setId(id);
        org.setOrgName(name);
        org.setStatus(1);
        return org;
    }

    @Test
    void pageStudentsReturnsProfileWithDifficultyText() {
        Page<SysUser> page = new Page<>(1, 10);
        page.setRecords(List.of(student(2L, 5L)));
        page.setTotal(1);
        when(userMapper.selectPage(any(), any())).thenReturn(page);
        when(orgMapper.selectList(any())).thenReturn(List.of(org(1L, "计算机科学与工程学院")));

        Map<String, Object> result = service.pageStudents(5L, null, 1, 10);

        assertEquals(1L, result.get("total"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("records");
        assertEquals("李文锐", rows.get(0).get("realName"));
        assertEquals("计算机科学与工程学院", rows.get(0).get("orgName"));
        assertEquals("特别困难", rows.get(0).get("difficultyText"));
    }

    @Test
    void updateDifficultyRejectsUnboundStudent() {
        when(userMapper.selectById(2L)).thenReturn(student(2L, 5L));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.updateDifficulty(9L, 2L, Map.of("difficultyLevel", 2)));

        assertEquals(ErrorCode.FORBIDDEN.getCode(), error.getCode());
        verify(recordMapper, never()).insert(any(BizDifficultyRecord.class));
    }

    @Test
    void updateDifficultyRejectsInvalidLevel() {
        when(userMapper.selectById(2L)).thenReturn(student(2L, 5L));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.updateDifficulty(5L, 2L, Map.of("difficultyLevel", 5)));

        assertEquals(ErrorCode.PARAM_ERROR.getCode(), error.getCode());
    }

    @Test
    @SuppressWarnings("unchecked")
    void updateDifficultyWritesRecordAndInvalidatesSnapshot() {
        SysUser student = student(2L, 5L);
        when(userMapper.selectById(2L)).thenReturn(student);
        when(recordMapper.insert(any(BizDifficultyRecord.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, BizDifficultyRecord.class).setId(77L);
            return 1;
        });

        Map<String, Object> result = service.updateDifficulty(5L, 2L,
                Map.of("difficultyLevel", 2, "academicYear", "2025-2026", "remark", "复核调整为困难"));

        assertEquals("困难", result.get("difficultyText"));
        assertEquals(77L, result.get("recordId"));
        ArgumentCaptor<BizDifficultyRecord> captor = ArgumentCaptor.forClass(BizDifficultyRecord.class);
        verify(recordMapper).insert(captor.capture());
        assertEquals("2025-2026", captor.getValue().getAcademicYear());
        assertEquals(2, captor.getValue().getDifficultyLevel());
        assertEquals(5L, captor.getValue().getRecognizedBy());
        assertEquals("复核调整为困难", captor.getValue().getRemark());
        verify(userMapper).update(isNull(), any());
        verify(snapshotService).invalidateAll();
    }

    @Test
    void difficultyRecordsMapsRecognizerName() {
        when(userMapper.selectById(2L)).thenReturn(student(2L, 5L));
        BizDifficultyRecord record = new BizDifficultyRecord();
        record.setId(1L);
        record.setStudentId(2L);
        record.setAcademicYear("2025-2026");
        record.setDifficultyLevel(3);
        record.setRecognizedBy(5L);
        when(recordMapper.selectList(any())).thenReturn(List.of(record));
        SysUser counselor = new SysUser();
        counselor.setId(5L);
        counselor.setRealName("王辅导员");
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(counselor));

        List<Map<String, Object>> rows = service.difficultyRecords(5L, 2L);

        assertEquals(1, rows.size());
        assertEquals("特别困难", rows.get(0).get("difficultyText"));
        assertEquals("王辅导员", rows.get(0).get("recognizedByName"));
        assertTrue(rows.get(0).containsKey("recognizedAt"));
    }
}

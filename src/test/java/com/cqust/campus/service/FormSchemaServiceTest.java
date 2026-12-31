package com.cqust.campus.service;

import com.cqust.campus.common.api.ErrorCode;
import com.cqust.campus.common.exception.BusinessException;
import com.cqust.campus.domain.entity.BizItem;
import com.cqust.campus.domain.entity.SysOrg;
import com.cqust.campus.domain.entity.SysUser;
import com.cqust.campus.mapper.BizItemMapper;
import com.cqust.campus.mapper.SysOrgMapper;
import com.cqust.campus.mapper.SysUserMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

/**
 * 动态表单单测：6 项档案预填、选择项渲染、缺失/损坏配置兜底。
 */
@ExtendWith(MockitoExtension.class)
class FormSchemaServiceTest {

    @Mock
    private BizItemMapper itemMapper;
    @Mock
    private SysUserMapper userMapper;
    @Mock
    private SysOrgMapper orgMapper;

    private FormSchemaService service;

    private static final String SCHEMA = """
            [
              {"key":"name","label":"姓名","type":"text","source":"name","readonly":true},
              {"key":"studentNo","label":"学号","type":"text","source":"studentNo","readonly":true},
              {"key":"grade","label":"年级","type":"text","source":"grade","readonly":true},
              {"key":"college","label":"学院","type":"text","source":"college","readonly":true},
              {"key":"enrollmentStatus","label":"学籍状态","type":"text","source":"enrollmentStatus","readonly":true},
              {"key":"difficultyLevel","label":"困难认定等级","type":"text","source":"difficultyLevel","readonly":true},
              {"key":"phone","label":"联系电话","type":"phonenum","required":true},
              {"key":"reason","label":"申请理由","type":"textarea","required":true},
              {"key":"leaveType","label":"请假类型","type":"select","options":["病假","事假"]}
            ]
            """;

    @BeforeEach
    void setUp() {
        service = new FormSchemaService(itemMapper, userMapper, orgMapper, new ObjectMapper());
    }

    private SysUser user() {
        SysUser user = new SysUser();
        user.setId(2L);
        user.setRealName("李文锐");
        user.setStudentNo("2025520537");
        user.setGrade("2023");
        user.setMajor("计算机科学与技术");
        user.setOrgId(1L);
        user.setStudentStatus("在籍");
        user.setDifficultyLevel(3);
        return user;
    }

    private SysOrg org() {
        SysOrg org = new SysOrg();
        org.setId(1L);
        org.setOrgName("计算机科学与工程学院");
        return org;
    }

    private BizItem item(String schema) {
        BizItem item = new BizItem();
        item.setId(1L);
        item.setItemName("国家助学金申请");
        item.setFormSchema(schema);
        return item;
    }

    @Test
    void prefillsSixProfileFieldsFromUserArchive() {
        when(userMapper.selectById(2L)).thenReturn(user());
        when(itemMapper.selectById(1L)).thenReturn(item(SCHEMA));
        when(orgMapper.selectById(1L)).thenReturn(org());

        @SuppressWarnings("unchecked")
        Map<String, Object> form = service.buildForm(2L, 1L);

        assertEquals(6, form.get("prefilledCount"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> fields = (List<Map<String, Object>>) form.get("fields");
        assertEquals(9, fields.size());
        Map<String, Object> name = fields.get(0);
        assertEquals("李文锐", name.get("prefillValue"));
        assertEquals(true, name.get("readonly"));
        Map<String, Object> college = fields.get(3);
        assertEquals("计算机科学与工程学院", college.get("prefillValue"));
        Map<String, Object> difficulty = fields.get(5);
        assertEquals("特别困难", difficulty.get("prefillValue"));
        @SuppressWarnings("unchecked")
        List<String> options = (List<String>) fields.get(8).get("options");
        assertEquals(List.of("病假", "事假"), options);
    }

    @Test
    void rejectsItemWithoutSchema() {
        when(userMapper.selectById(2L)).thenReturn(user());
        when(itemMapper.selectById(1L)).thenReturn(item(null));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.buildForm(2L, 1L));

        assertEquals(ErrorCode.PARAM_ERROR.getCode(), error.getCode());
    }

    @Test
    void rejectsBrokenSchemaJson() {
        when(userMapper.selectById(2L)).thenReturn(user());
        when(itemMapper.selectById(1L)).thenReturn(item("{not-json"));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.buildForm(2L, 1L));

        assertEquals(ErrorCode.SYSTEM_ERROR.getCode(), error.getCode());
        assertTrue(error.getMessage().contains("表单配置"));
    }
}

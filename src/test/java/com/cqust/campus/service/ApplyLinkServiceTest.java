package com.cqust.campus.service;

import com.cqust.campus.domain.entity.BizItem;
import com.cqust.campus.mapper.BizItemMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * 申请跳转单测：事项名命中、关键词命中与不命中。
 */
@ExtendWith(MockitoExtension.class)
class ApplyLinkServiceTest {

    @Mock
    private BizItemMapper itemMapper;

    private ApplyLinkService service;

    @BeforeEach
    void setUp() {
        service = new ApplyLinkService(itemMapper);
    }

    private BizItem item() {
        BizItem item = new BizItem();
        item.setId(1L);
        item.setItemCode("NATIONAL_GRANT");
        item.setItemName("国家助学金申请");
        item.setMatchKeywords("助学金,困难资助");
        return item;
    }

    @Test
    void matchesByItemName() {
        when(itemMapper.selectList(any())).thenReturn(List.of(item()));
        Map<String, Object> link = service.match("我想申请国家助学金");
        assertEquals(1L, link.get("itemId"));
        assertEquals("/materials?itemId=1", link.get("path"));
    }

    @Test
    void matchesByKeyword() {
        when(itemMapper.selectList(any())).thenReturn(List.of(item()));
        Map<String, Object> link = service.match("困难资助怎么办理？");
        assertEquals(1L, link.get("itemId"));
    }

    @Test
    void returnsNullWhenNoMatch() {
        when(itemMapper.selectList(any())).thenReturn(List.of(item()));
        assertNull(service.match("今天天气怎么样"));
        assertNull(service.match(""));
    }
}

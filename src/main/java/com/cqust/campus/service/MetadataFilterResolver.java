package com.cqust.campus.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.cqust.campus.ai.retrieval.RetrievalFilter;
import com.cqust.campus.domain.entity.KbChunk;
import com.cqust.campus.domain.entity.KbDocument;
import com.cqust.campus.mapper.KbChunkMapper;
import com.cqust.campus.mapper.KbDocumentMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 元数据预过滤（P1-08）与生效状态闸门（P1-09）：把 学年/层次/学院/适用对象 解析为
 * 允许检索的 document_id 集合，只有 status=1 的文档参与检索。
 * 适用对象同时匹配文档级与条款级，取并集；空集合表示无文档可检索。
 */
@Service
public class MetadataFilterResolver {

    private final KbDocumentMapper documentMapper;
    private final KbChunkMapper chunkMapper;

    public MetadataFilterResolver(KbDocumentMapper documentMapper, KbChunkMapper chunkMapper) {
        this.documentMapper = documentMapper;
        this.chunkMapper = chunkMapper;
    }

    public List<Long> resolveDocumentIds(RetrievalFilter filter) {
        List<Long> active = documentMapper.selectList(new QueryWrapper<KbDocument>()
                        .select("id").eq("status", 1))
                .stream().map(KbDocument::getId).toList();
        if (active.isEmpty()) {
            return List.of();
        }
        if (filter == null || filter.isEmpty()) {
            return active;
        }
        Set<Long> allowed = new HashSet<>(active);
        if (filter.hasStructural()) {
            QueryWrapper<KbDocument> query = new QueryWrapper<KbDocument>().select("id").eq("status", 1);
            if (hasText(filter.academicYear())) {
                query.eq("academic_year", filter.academicYear().trim());
            }
            if (hasText(filter.educationLevel())) {
                query.eq("education_level", filter.educationLevel().trim());
            }
            if (hasText(filter.college())) {
                query.eq("college", filter.college().trim());
            }
            List<Long> structural = documentMapper.selectList(query).stream().map(KbDocument::getId).toList();
            allowed.retainAll(structural);
            if (allowed.isEmpty()) {
                return List.of();
            }
        }
        if (hasText(filter.applicableObject())) {
            String keyword = filter.applicableObject().trim();
            Set<Long> matches = new HashSet<>();
            documentMapper.selectList(new QueryWrapper<KbDocument>()
                            .select("id")
                            .eq("status", 1)
                            .like("applicable_object", keyword))
                    .forEach(document -> matches.add(document.getId()));
            chunkMapper.selectList(new QueryWrapper<KbChunk>()
                            .select("document_id")
                            .like("applicable_object", keyword)
                            .groupBy("document_id"))
                    .forEach(chunk -> matches.add(chunk.getDocumentId()));
            allowed.retainAll(matches);
            if (allowed.isEmpty()) {
                return List.of();
            }
        }
        return new ArrayList<>(allowed);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}

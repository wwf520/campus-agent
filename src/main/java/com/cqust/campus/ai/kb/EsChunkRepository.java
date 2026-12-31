package com.cqust.campus.ai.kb;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.FieldValue;
import co.elastic.clients.elasticsearch.core.DeleteByQueryResponse;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import co.elastic.clients.elasticsearch.core.search.Hit;
import com.cqust.campus.common.config.EsProperties;
import com.cqust.campus.domain.entity.KbChunk;
import com.cqust.campus.domain.entity.KbDocument;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * ES 条款索引仓库：BM25 关键词检索侧（报告 §2.3.7）。索引失败不影响入库主流程。
 */
@Repository
public class EsChunkRepository {

    private static final Logger log = LoggerFactory.getLogger(EsChunkRepository.class);

    private final ElasticsearchClient client;
    private final EsProperties properties;
    private final AtomicBoolean indexReady = new AtomicBoolean(false);

    public EsChunkRepository(ElasticsearchClient client, EsProperties properties) {
        this.client = client;
        this.properties = properties;
    }

    public int indexChunks(KbDocument document, List<KbChunk> chunks) {
        try {
            ensureIndex();
        } catch (Exception e) {
            log.warn("ES 索引不可用（请确认 ES 与 IK 插件已启动）: {}", e.getMessage());
            return 0;
        }
        int success = 0;
        for (KbChunk chunk : chunks) {
            try {
                client.index(i -> i.index(properties.getChunkIndex())
                        .id(String.valueOf(chunk.getId()))
                        .document(toDocument(document, chunk)));
                success++;
            } catch (Exception e) {
                log.warn("ES 索引写入失败 chunkId={}: {}", chunk.getId(), e.getMessage());
            }
        }
        try {
            client.indices().refresh(r -> r.index(properties.getChunkIndex()));
        } catch (Exception e) {
            log.warn("ES refresh 失败: {}", e.getMessage());
        }
        return success;
    }

    public List<Map<String, Object>> search(String query, int topK) {
        return search(query, topK, null);
    }

    /** documentIds 为 null 时不限；空集合直接返回空。 */
    public List<Map<String, Object>> search(String query, int topK, List<Long> documentIds) {
        if (documentIds != null && documentIds.isEmpty()) {
            return List.of();
        }
        try {
            ensureIndex();
            SearchResponse<Map> response = client.search(s -> s
                    .index(properties.getChunkIndex())
                    .query(q -> {
                        if (documentIds == null) {
                            return q.multiMatch(m -> m
                                    .query(query)
                                    .fields("title^2", "content", "clause_no^3", "applicable_object"));
                        }
                        List<FieldValue> values = documentIds.stream().map(FieldValue::of).toList();
                        return q.bool(b -> b
                                .must(m -> m.multiMatch(mm -> mm
                                        .query(query)
                                        .fields("title^2", "content", "clause_no^3", "applicable_object")))
                                .filter(f -> f.terms(t -> t.field("document_id")
                                        .terms(tv -> tv.value(values)))));
                    })
                    .size(topK), Map.class);
            List<Map<String, Object>> results = new ArrayList<>();
            for (Hit<Map> hit : response.hits().hits()) {
                Map<String, Object> row = new LinkedHashMap<>();
                if (hit.source() != null) {
                    row.putAll(hit.source());
                }
                row.put("_score", hit.score());
                results.add(row);
            }
            return results;
        } catch (Exception e) {
            throw new IllegalStateException("ES 检索失败：" + e.getMessage(), e);
        }
    }

    /** 按文档删除条款索引（失效隔离），失败仅告警（检索侧还有 status 兜底过滤）。 */
    public long deleteByDocumentId(long documentId) {
        try {
            ensureIndex();
            DeleteByQueryResponse response = client.deleteByQuery(d -> d
                    .index(properties.getChunkIndex())
                    .query(q -> q.term(t -> t.field("document_id").value(documentId)))
                    .refresh(true));
            return response.deleted();
        } catch (Exception e) {
            log.warn("ES 条款删除失败 documentId={}: {}", documentId, e.getMessage());
            return 0;
        }
    }

    private void ensureIndex() throws Exception {
        if (indexReady.get()) {
            return;
        }
        boolean exists = client.indices().exists(e -> e.index(properties.getChunkIndex())).value();
        if (!exists) {
            client.indices().create(c -> c
                    .index(properties.getChunkIndex())
                    .settings(s -> s.numberOfShards("1").numberOfReplicas("0"))
                    .mappings(m -> m
                            .properties("chunk_id", p -> p.long_(v -> v))
                            .properties("document_id", p -> p.long_(v -> v))
                            .properties("chapter", p -> p.text(t -> t.analyzer("ik_max_word")))
                            .properties("clause_no", p -> p.keyword(k -> k))
                            .properties("title", p -> p.text(t -> t.analyzer("ik_max_word")))
                            .properties("content", p -> p.text(t -> t.analyzer("ik_max_word")))
                            .properties("applicable_object", p -> p.text(t -> t.analyzer("ik_max_word")))
                            .properties("effective_date", p -> p.date(d -> d.format("yyyy-MM-dd")))));
            log.info("已创建 ES 索引 {}", properties.getChunkIndex());
        }
        indexReady.set(true);
    }

    private Map<String, Object> toDocument(KbDocument document, KbChunk chunk) {
        Map<String, Object> doc = new HashMap<>();
        doc.put("chunk_id", chunk.getId());
        doc.put("document_id", document.getId());
        doc.put("chapter", chunk.getChapter());
        doc.put("clause_no", chunk.getClauseNo());
        doc.put("title", chunk.getTitle());
        doc.put("content", chunk.getContent());
        doc.put("applicable_object", chunk.getApplicableObject());
        if (chunk.getEffectiveDate() != null) {
            doc.put("effective_date", chunk.getEffectiveDate().toString());
        }
        return doc;
    }
}

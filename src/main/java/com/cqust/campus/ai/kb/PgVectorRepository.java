package com.cqust.campus.ai.kb;

import org.postgresql.util.PGobject;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * pgvector 向量仓库：kb_chunk_vector 的写入/删除/相似检索。
 * 使用自定义 SQL 以保留 chunk_id/document_id/embed_model 结构与元数据过滤能力（P1-07）。
 */
@Repository
public class PgVectorRepository {

    private final JdbcTemplate pgJdbcTemplate;

    public PgVectorRepository(@Qualifier("pgJdbcTemplate") JdbcTemplate pgJdbcTemplate) {
        this.pgJdbcTemplate = pgJdbcTemplate;
    }

    public int upsert(long chunkId, long documentId, String content, float[] embedding, String embedModel) {
        String sql = """
                insert into kb_chunk_vector (chunk_id, document_id, content, embedding, embed_model, updated_at)
                values (?, ?, ?, ?, ?, now())
                on conflict (chunk_id) do update
                set document_id = excluded.document_id,
                    content = excluded.content,
                    embedding = excluded.embedding,
                    embed_model = excluded.embed_model,
                    updated_at = now()
                """;
        return pgJdbcTemplate.update(sql, chunkId, documentId, content, toPgVector(embedding), embedModel);
    }

    public List<VectorHit> search(float[] queryVector, int topK) {
        return search(queryVector, topK, null);
    }

    /** 余弦相似 TopK：1 - (embedding <=> 查询向量)，走 HNSW 索引；documentIds 为 null 时不限。 */
    public List<VectorHit> search(float[] queryVector, int topK, List<Long> documentIds) {
        if (documentIds != null && documentIds.isEmpty()) {
            return List.of();
        }
        StringBuilder sql = new StringBuilder(
                "select chunk_id, document_id, content, 1 - (embedding <=> ?::vector) as score from kb_chunk_vector");
        List<Object> params = new ArrayList<>();
        PGobject vector = toPgVector(queryVector);
        params.add(vector);
        if (documentIds != null) {
            sql.append(" where document_id in (")
                    .append(String.join(",", Collections.nCopies(documentIds.size(), "?")))
                    .append(')');
            params.addAll(documentIds);
        }
        sql.append(" order by embedding <=> ?::vector limit ?");
        params.add(vector);
        params.add(Math.max(topK, 1));
        return pgJdbcTemplate.query(sql.toString(), (rs, rowNum) -> new VectorHit(
                rs.getLong("chunk_id"),
                rs.getLong("document_id"),
                rs.getString("content"),
                rs.getDouble("score")), params.toArray());
    }

    public int deleteByDocumentId(long documentId) {
        return pgJdbcTemplate.update("delete from kb_chunk_vector where document_id = ?", documentId);
    }

    public int countByDocumentId(long documentId) {
        Integer count = pgJdbcTemplate.queryForObject(
                "select count(*) from kb_chunk_vector where document_id = ?", Integer.class, documentId);
        return count == null ? 0 : count;
    }

    private PGobject toPgVector(float[] values) {
        try {
            PGobject object = new PGobject();
            object.setType("vector");
            object.setValue(toLiteral(values));
            return object;
        } catch (Exception e) {
            throw new IllegalStateException("向量字面量构造失败", e);
        }
    }

    static String toLiteral(float[] values) {
        StringBuilder builder = new StringBuilder(values.length * 10).append('[');
        for (int i = 0; i < values.length; i++) {
            if (i > 0) {
                builder.append(',');
            }
            builder.append(Float.toString(values[i]));
        }
        return builder.append(']').toString();
    }
}

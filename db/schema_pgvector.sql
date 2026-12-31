-- =====================================================================
-- 智办校园 · 高校学生事务智能办理平台
-- PostgreSQL 15+ / pgvector 向量库建表脚本
--
-- 与 MySQL kb_chunk 表对应：
--   kb_chunk_vector.chunk_id = kb_chunk.id（跨库逻辑外键，应用层维护）
-- 职责：
--   1) 存储条款向量（语义召回）
--   2) 存储分词后的 tsvector（关键词/类BM25召回）
-- 前置：CREATE EXTENSION vector（向量）；可选 zhparser / pg_jieba（中文分词）
-- =====================================================================

CREATE EXTENSION IF NOT EXISTS vector;

-- 中文分词扩展二选一（需在服务器预先安装），未安装时由应用层分词后写入 tsv
-- CREATE EXTENSION IF NOT EXISTS zhparser;

-- 维度变更说明：如更换 embedding 模型（768/1024 维不同），无数据时可直接
-- DROP TABLE kb_chunk_vector 后重跑本脚本；已有数据需按新维度重建并全量重新向量化。

CREATE TABLE IF NOT EXISTS kb_chunk_vector (
    chunk_id     BIGINT        PRIMARY KEY,               -- 对应 MySQL kb_chunk.id
    document_id  BIGINT        NOT NULL,                  -- 对应 MySQL kb_document.id
    content      TEXT          NOT NULL,                  -- 条款原文（检索与重排时使用）
    tsv          TSVECTOR,                                -- 中文分词后的关键词索引（BM25侧召回）
    embedding    VECTOR(1024)  NOT NULL,                  -- 维度须与所选模型一致（text-embedding-v4 默认 1024；tongyi-embedding-vision-flash 为 768）
    embed_model  VARCHAR(64)   NOT NULL DEFAULT 'text-embedding-v4', -- 向量化模型标识，便于模型升级后重建
    updated_at   TIMESTAMPTZ   NOT NULL DEFAULT now(),    -- 最近更新（增量同步标记）
    CONSTRAINT ck_kbv_chunk_id CHECK (chunk_id > 0)       -- 基础合法性；跨库一致性由应用层保证
);

COMMENT ON TABLE  kb_chunk_vector            IS '政策条款向量表（与 MySQL kb_chunk 一一对应）';
COMMENT ON COLUMN kb_chunk_vector.chunk_id   IS '条款分块ID（MySQL kb_chunk.id）';
COMMENT ON COLUMN kb_chunk_vector.document_id IS '政策文件ID（MySQL kb_document.id）';
COMMENT ON COLUMN kb_chunk_vector.tsv        IS '分词后的关键词向量，用于向量+BM25混合检索';
COMMENT ON COLUMN kb_chunk_vector.embedding  IS '条款语义向量，维度与所选 embedding 模型一致（当前 1024）';

-- 向量近似最近邻索引（余弦距离）
CREATE INDEX IF NOT EXISTS idx_kbv_embedding
    ON kb_chunk_vector USING hnsw (embedding vector_cosine_ops)
    WITH (m = 16, ef_construction = 64);

-- 关键词检索索引
CREATE INDEX IF NOT EXISTS idx_kbv_tsv
    ON kb_chunk_vector USING gin (tsv);

-- 按文件批量更新/失效
CREATE INDEX IF NOT EXISTS idx_kbv_document
    ON kb_chunk_vector (document_id);

-- ---------------------------------------------------------------------
-- 混合检索示例（应用层可改为 LangChain4j EmbeddingStore + 自定义 SQL）
-- 向量 Top20 与关键词 Top20 经 RRF 融合后取 TopN，再交给重排模型
-- ---------------------------------------------------------------------
-- WITH vec AS (
--     SELECT chunk_id,
--            ROW_NUMBER() OVER (ORDER BY embedding <=> :query_vec) AS rk
--     FROM   kb_chunk_vector
--     ORDER  BY embedding <=> :query_vec
--     LIMIT  20
-- ),
-- kw AS (
--     SELECT chunk_id,
--            ROW_NUMBER() OVER (
--                ORDER BY ts_rank_cd(tsv, plainto_tsquery('zh', :query_text)) DESC) AS rk
--     FROM   kb_chunk_vector
--     WHERE  tsv @@ plainto_tsquery('zh', :query_text)
--     LIMIT  20
-- )
-- SELECT COALESCE(v.chunk_id, k.chunk_id) AS chunk_id,
--        COALESCE(1.0 / (60 + v.rk), 0) + COALESCE(1.0 / (60 + k.rk), 0) AS rrf_score
-- FROM   vec v
-- FULL JOIN kw k ON v.chunk_id = k.chunk_id
-- ORDER  BY rrf_score DESC
-- LIMIT  10;

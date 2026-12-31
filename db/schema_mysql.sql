-- =====================================================================
-- 智办校园 · 高校学生事务智能办理平台
-- MySQL 8.0 主业务库建表脚本（共 25 张表）
--
-- 数据库分工：
--   MySQL           业务元数据、流程配置、办件流转、日志与评测
--   PostgreSQL      政策条款向量与关键词检索（见 schema_pgvector.sql）
--   Redis           会话上下文、令牌、缓存、限流、并发锁（无表结构）
--
-- 执行顺序：本脚本 -> schema_pgvector.sql
-- =====================================================================

CREATE DATABASE IF NOT EXISTS campus_agent
  DEFAULT CHARACTER SET utf8mb4
  DEFAULT COLLATE utf8mb4_0900_ai_ci;

USE campus_agent;

SET NAMES utf8mb4;

-- =====================================================================
-- 一、基础与权限（4 张）
-- =====================================================================

-- 1. 组织表（学院 / 职能部门）
CREATE TABLE sys_org (
  id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '组织ID',
  parent_id   BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '上级组织ID，0为顶级',
  org_name    VARCHAR(100)    NOT NULL COMMENT '组织名称',
  org_type    TINYINT UNSIGNED NOT NULL COMMENT '类型：1学院 2职能部门',
  sort_no     INT             NOT NULL DEFAULT 0 COMMENT '排序号',
  status      TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '状态：1启用 0停用',
  created_at  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_org_name (org_name),
  KEY idx_parent (parent_id)
) ENGINE = InnoDB COMMENT = '组织表（学院/职能部门）';

-- 2. 角色表
CREATE TABLE sys_role (
  id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '角色ID',
  role_code   VARCHAR(32)     NOT NULL COMMENT '角色编码：STUDENT/STAFF/ADMIN',
  role_name   VARCHAR(50)     NOT NULL COMMENT '角色名称',
  remark      VARCHAR(255)    NULL COMMENT '备注',
  status      TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '状态：1启用 0停用',
  created_at  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_role_code (role_code)
) ENGINE = InnoDB COMMENT = '角色表';

-- 3. 用户表（学生 / 教师 / 管理员）
--    学籍相关字段即意图识别与流程匹配的“槽位”来源
CREATE TABLE sys_user (
  id                BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '用户ID',
  student_no        VARCHAR(32)     NULL COMMENT '学号（学生账号，唯一）',
  work_no           VARCHAR(32)     NULL COMMENT '工号（教职工账号，唯一）',
  password_hash     VARCHAR(100)    NOT NULL COMMENT '密码哈希（BCrypt）',
  real_name         VARCHAR(50)     NOT NULL COMMENT '真实姓名',
  gender            TINYINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '性别：0未知 1男 2女',
  phone             VARCHAR(20)     NULL COMMENT '手机号',
  email             VARCHAR(100)    NULL COMMENT '邮箱',
  org_id            BIGINT UNSIGNED NULL COMMENT '所属学院ID（学生）/部门ID（教职工），关联 sys_org.id',
  counselor_id      BIGINT UNSIGNED NULL COMMENT '辅导员（STAFF 用户ID，学生办件审批归属）',
  major             VARCHAR(100)    NULL COMMENT '专业',
  grade             VARCHAR(20)     NULL COMMENT '年级，如 2023',
  class_name        VARCHAR(50)     NULL COMMENT '班级',
  enrollment_year   SMALLINT UNSIGNED NULL COMMENT '入学年份',
  student_status    VARCHAR(20)     NULL COMMENT '学籍状态：在读/休学/复学/保留学籍/退学/毕业（流程匹配槽位）',
  difficulty_level  TINYINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '家庭经济困难等级：0未认定 1一般困难 2困难 3特别困难（流程匹配槽位）',
  avatar_url        VARCHAR(500)    NULL COMMENT '头像地址',
  status            TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '账号状态：1正常 0禁用',
  last_login_at     DATETIME        NULL COMMENT '最近登录时间',
  created_at        DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at        DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_student_no (student_no),
  UNIQUE KEY uk_work_no (work_no),
  KEY idx_org (org_id),
  CONSTRAINT fk_user_org FOREIGN KEY (org_id) REFERENCES sys_org (id)
) ENGINE = InnoDB COMMENT = '用户表（学生/教师/管理员）';

-- 4. 用户角色关联表
CREATE TABLE sys_user_role (
  id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  user_id     BIGINT UNSIGNED NOT NULL COMMENT '用户ID',
  role_id     BIGINT UNSIGNED NOT NULL COMMENT '角色ID',
  created_at  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_user_role (user_id, role_id),
  CONSTRAINT fk_ur_user FOREIGN KEY (user_id) REFERENCES sys_user (id) ON DELETE CASCADE,
  CONSTRAINT fk_ur_role FOREIGN KEY (role_id) REFERENCES sys_role (id) ON DELETE CASCADE
) ENGINE = InnoDB COMMENT = '用户角色关联表';

-- =====================================================================
-- 二、政策知识库（3 张）
-- =====================================================================

-- 5. 政策文件表
CREATE TABLE kb_document (
  id             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '文件ID',
  title          VARCHAR(200)    NOT NULL COMMENT '文件标题',
  doc_no         VARCHAR(100)    NULL COMMENT '发文字号',
  category       VARCHAR(50)     NULL COMMENT '政策分类：奖学金/助学金/助学贷款/请假/学籍/毕业',
  academic_year     VARCHAR(16)  NULL COMMENT '适用学年，如 2025-2026（P1-08 元数据过滤）',
  education_level   VARCHAR(32)  NULL COMMENT '培养层次：专科/本科/研究生',
  college           VARCHAR(64)  NULL COMMENT '适用学院（NULL=全校）',
  applicable_object VARCHAR(128) NULL COMMENT '文档级适用对象',
  source_org_id  BIGINT UNSIGNED NULL COMMENT '发布部门，关联 sys_org.id',
  file_type      VARCHAR(10)     NULL COMMENT '源文件类型：PDF/DOCX/HTML',
  file_url       VARCHAR(500)    NULL COMMENT '原始文件存储地址',
  effective_date DATE            NULL COMMENT '生效日期',
  expire_date    DATE            NULL COMMENT '失效日期',
  version        VARCHAR(20)     NOT NULL DEFAULT 'V1.0' COMMENT '版本号（政策调整时递增，支持增量更新）',
  status         TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '状态：1生效 0已失效',
  chunk_count    INT UNSIGNED    NOT NULL DEFAULT 0 COMMENT '条款分块数',
  published_at   DATETIME        NULL COMMENT '发布日期',
  created_by     BIGINT UNSIGNED NULL COMMENT '录入人，关联 sys_user.id',
  created_at     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  KEY idx_category_status (category, status),
  KEY idx_effective (effective_date),
  KEY idx_meta_filter (academic_year, education_level, college)
) ENGINE = InnoDB COMMENT = '政策文件表';

-- 6. 政策条款分块表
--    “文件—章节—条款”三级切分的最小检索/引用单元；
--    id 与 PG 库 kb_chunk_vector.chunk_id 一一对应
CREATE TABLE kb_chunk (
  id                 BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '条款分块ID（与 PG kb_chunk_vector.chunk_id 一一对应）',
  document_id        BIGINT UNSIGNED NOT NULL COMMENT '所属文件ID',
  chapter            VARCHAR(100)    NULL COMMENT '所属章节，如“第三章 资助标准”',
  clause_no          VARCHAR(50)     NULL COMMENT '条款号，如“第十二条”',
  title              VARCHAR(200)    NULL COMMENT '条款标题',
  content            TEXT            NOT NULL COMMENT '条款正文（检索与引用展示的最小单元）',
  applicable_object  VARCHAR(200)    NULL COMMENT '适用对象描述',
  effective_date     DATE            NULL COMMENT '生效日期（冗余自文件，便于按时间过滤）',
  status             TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '状态：1有效 0失效（失效标记）',
  token_count        INT UNSIGNED    NOT NULL DEFAULT 0 COMMENT '分块token数',
  created_at         DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at         DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  KEY idx_doc (document_id, status),
  CONSTRAINT fk_chunk_doc FOREIGN KEY (document_id) REFERENCES kb_document (id) ON DELETE CASCADE
) ENGINE = InnoDB COMMENT = '政策条款分块表（文件-章节-条款）';

-- 7. 常见问题表（咨询页辅助入口）
CREATE TABLE kb_faq (
  id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT 'FAQ ID',
  question    VARCHAR(500)    NOT NULL COMMENT '问题',
  answer      TEXT            NOT NULL COMMENT '答案',
  category    VARCHAR(50)     NULL COMMENT '分类',
  hit_count   INT UNSIGNED    NOT NULL DEFAULT 0 COMMENT '点击/命中次数',
  status      TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '状态：1启用 0停用',
  created_by  BIGINT UNSIGNED NULL COMMENT '创建人，关联 sys_user.id',
  created_at  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  KEY idx_category (category)
) ENGINE = InnoDB COMMENT = '常见问题表';

-- =====================================================================
-- 三、会话与问答（4 张）
-- =====================================================================

-- 8. 咨询会话表
CREATE TABLE chat_session (
  id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '会话ID',
  session_no      VARCHAR(40)     NOT NULL COMMENT '会话编号（UUID）',
  user_id         BIGINT UNSIGNED NOT NULL COMMENT '用户ID',
  title           VARCHAR(100)    NOT NULL DEFAULT '新会话' COMMENT '会话标题（取首条问题前20字）',
  message_count   INT UNSIGNED    NOT NULL DEFAULT 0 COMMENT '消息数',
  status          TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '状态：1进行中 0已结束',
  last_active_at  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '最后活跃时间',
  created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_session_no (session_no),
  KEY idx_user_time (user_id, last_active_at),
  CONSTRAINT fk_cs_user FOREIGN KEY (user_id) REFERENCES sys_user (id)
) ENGINE = InnoDB COMMENT = '咨询会话表';

-- 9. 会话消息表（含引用条款与槽位抽取结果）
CREATE TABLE chat_message (
  id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '消息ID',
  session_id      BIGINT UNSIGNED NOT NULL COMMENT '会话ID',
  role            VARCHAR(16)     NOT NULL COMMENT '角色：user/assistant/system',
  content         TEXT            NOT NULL COMMENT '消息内容',
  intent          VARCHAR(32)     NULL COMMENT '识别意图：POLICY_QA/PROCESS_APPLY/MATERIAL_PREP/PROGRESS_QUERY/OTHER',
  slots_json      JSON            NULL COMMENT '抽取槽位：{"grade":"2023","difficultyLevel":2,...}',
  references_json JSON            NULL COMMENT '引用依据：[{"chunkId":1,"docTitle":"...","clauseNo":"第十二条"}]',
  retrieval_info  JSON            NULL COMMENT '检索明细：召回数/重排分数/工具调用参数',
  tokens_in       INT UNSIGNED    NULL COMMENT '输入token数',
  tokens_out      INT UNSIGNED    NULL COMMENT '输出token数',
  latency_ms      INT UNSIGNED    NULL COMMENT '响应耗时（毫秒）',
  created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  KEY idx_session_time (session_id, created_at),
  KEY idx_intent (intent),
  CONSTRAINT fk_cm_session FOREIGN KEY (session_id) REFERENCES chat_session (id) ON DELETE CASCADE
) ENGINE = InnoDB COMMENT = '会话消息表';

-- 10. 问答检索日志表（管理端日志统计与效果分析）
CREATE TABLE qa_retrieval_log (
  id                  BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '日志ID',
  session_id          BIGINT UNSIGNED NULL COMMENT '会话ID（冗余，便于统计）',
  message_id          BIGINT UNSIGNED NULL COMMENT '消息ID',
  user_id             BIGINT UNSIGNED NULL COMMENT '用户ID（冗余，便于统计）',
  question            VARCHAR(1000)   NOT NULL COMMENT '用户原始问题',
  rewritten_question  VARCHAR(1000)   NULL COMMENT '指代消解/改写后的问题',
  intent              VARCHAR(32)     NULL COMMENT '识别意图',
  top_chunks          JSON            NULL COMMENT 'TopN召回结果：[{"chunkId":..,"vecRank":..,"kwRank":..,"rerankScore":..}]',
  top_score           DECIMAL(5,4)    NULL COMMENT '最高相关性得分（0-1）',
  answer_status       TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '回答状态：1正常 2低置信 3未命中',
  latency_ms          INT UNSIGNED    NULL COMMENT '检索+生成总耗时（毫秒）',
  model               VARCHAR(64)     NULL COMMENT '生成所用模型',
  created_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  KEY idx_status_time (answer_status, created_at),
  KEY idx_msg (message_id),
  CONSTRAINT fk_qrl_msg FOREIGN KEY (message_id) REFERENCES chat_message (id) ON DELETE SET NULL
) ENGINE = InnoDB COMMENT = '问答检索日志表';

-- 11. 回答满意度反馈表（对应“满意度反馈”页面）
CREATE TABLE qa_feedback (
  id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '反馈ID',
  message_id  BIGINT UNSIGNED NOT NULL COMMENT '被评价的消息ID',
  session_id  BIGINT UNSIGNED NOT NULL COMMENT '会话ID（冗余）',
  user_id     BIGINT UNSIGNED NOT NULL COMMENT '用户ID（冗余）',
  rating      TINYINT UNSIGNED NOT NULL COMMENT '满意度：1满意 0不满意',
  tags        VARCHAR(200)    NULL COMMENT '不满意原因标签，逗号分隔：答非所问/依据错误/内容不完整',
  comment     VARCHAR(500)    NULL COMMENT '文字反馈',
  created_at  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  KEY idx_msg (message_id),
  KEY idx_time (created_at),
  CONSTRAINT fk_fb_msg FOREIGN KEY (message_id) REFERENCES chat_message (id) ON DELETE CASCADE
) ENGINE = InnoDB COMMENT = '回答满意度反馈表';

-- =====================================================================
-- 四、事项与流程配置（6 张）
-- =====================================================================

-- 12. 事项分类表
CREATE TABLE biz_category (
  id             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '分类ID',
  category_name  VARCHAR(50)     NOT NULL COMMENT '分类名称：奖助学金/助学贷款/请假销假/学籍异动/毕业服务',
  icon           VARCHAR(100)    NULL COMMENT '分类图标',
  sort_no        INT             NOT NULL DEFAULT 0 COMMENT '排序号',
  status         TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '状态：1启用 0停用',
  created_at     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_category_name (category_name)
) ENGINE = InnoDB COMMENT = '办事事项分类表';

-- 13. 办事事项表（流程库主表：事项—适用对象—承办部门—办理时限）
CREATE TABLE biz_item (
  id                BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '事项ID',
  category_id       BIGINT UNSIGNED NOT NULL COMMENT '分类ID',
  item_code         VARCHAR(50)     NOT NULL COMMENT '事项编码，如 SCHOLARSHIP_NATIONAL',
  item_name         VARCHAR(100)    NOT NULL COMMENT '事项名称',
  summary           VARCHAR(500)    NULL COMMENT '一句话说明',
  applicable_desc   VARCHAR(500)    NULL COMMENT '适用对象说明（展示用）',
  handler_org_id    BIGINT UNSIGNED NULL COMMENT '主办部门，关联 sys_org.id',
  time_limit        VARCHAR(50)     NULL COMMENT '办理时限描述，如“5个工作日”',
  expected_days     INT UNSIGNED    NULL COMMENT '预计办结天数（计算预计办结日期与临期提醒）',
  online_available  TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '是否可在线办理：1是 0仅线下',
  offline_channel   VARCHAR(300)    NULL COMMENT '线下渠道说明',
  detail            MEDIUMTEXT      NULL COMMENT '事项详情（办理说明，富文本）',
  form_schema       JSON            NULL COMMENT '动态表单字段配置（P3-05）',
  template_file_path VARCHAR(500)   NULL COMMENT 'Word 模板对象存储路径',
  template_fields   JSON            NULL COMMENT '模板提取字段映射：[{key,label,type,loc}]',
  match_keywords    VARCHAR(500)    NULL COMMENT '意图-事项匹配关键词，逗号分隔（规则初筛）',
  academic_year     VARCHAR(16)     NOT NULL DEFAULT '2025-2026' COMMENT '适用学年（P4-02 版本管理）',
  version           INT             NOT NULL DEFAULT 1 COMMENT '配置版本号（P4-02）',
  status            TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '状态：1启用 0停用',
  sort_no           INT             NOT NULL DEFAULT 0 COMMENT '排序号',
  created_by        BIGINT UNSIGNED NULL COMMENT '创建人，关联 sys_user.id',
  created_at        DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at        DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_item_code (item_code),
  KEY idx_category (category_id, status),
  CONSTRAINT fk_item_category FOREIGN KEY (category_id) REFERENCES biz_category (id)
) ENGINE = InnoDB COMMENT = '办事事项表（流程库主表）';

-- 14. 事项办理步骤表
CREATE TABLE biz_item_step (
  id               BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '步骤ID',
  item_id          BIGINT UNSIGNED NOT NULL COMMENT '事项ID',
  step_no          INT UNSIGNED    NOT NULL COMMENT '步骤序号（从1开始）',
  step_name        VARCHAR(100)    NOT NULL COMMENT '步骤名称',
  handler_org_id   BIGINT UNSIGNED NULL COMMENT '承办部门，关联 sys_org.id',
  handle_mode      TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '办理方式：1线上 2线下',
  description      VARCHAR(500)    NULL COMMENT '步骤说明',
  duration         VARCHAR(50)     NULL COMMENT '该步骤预计时长',
  created_at       DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_item_step (item_id, step_no),
  CONSTRAINT fk_step_item FOREIGN KEY (item_id) REFERENCES biz_item (id) ON DELETE CASCADE
) ENGINE = InnoDB COMMENT = '事项办理步骤表';

-- 15. 事项材料要求表（对应“材料清单”页面）
CREATE TABLE biz_item_material (
  id             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '材料要求ID',
  item_id        BIGINT UNSIGNED NOT NULL COMMENT '事项ID',
  material_name  VARCHAR(100)    NOT NULL COMMENT '材料名称',
  copies         INT UNSIGNED    NOT NULL DEFAULT 1 COMMENT '份数',
  obtain_way     VARCHAR(200)    NULL COMMENT '获取方式：自行开具/系统下载/学院办理',
  template_url   VARCHAR(500)    NULL COMMENT '模板下载地址',
  need_seal      TINYINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '是否需盖章：1是 0否',
  required       TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '是否必需：1必需 0视情况',
  sort_no        INT             NOT NULL DEFAULT 0 COMMENT '排序号',
  created_at     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  KEY idx_item (item_id),
  CONSTRAINT fk_mat_item FOREIGN KEY (item_id) REFERENCES biz_item (id) ON DELETE CASCADE
) ENGINE = InnoDB COMMENT = '事项材料要求表';

-- 16. 事项适用条件表（流程匹配规则：年级/学院/困难等级等）
CREATE TABLE biz_condition (
  id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '条件ID',
  item_id         BIGINT UNSIGNED NOT NULL COMMENT '事项ID',
  condition_type  VARCHAR(32)     NOT NULL COMMENT '条件类型（槽位名）：grade/college/difficultyLevel/studentStatus/leaveType 等',
  operator        VARCHAR(16)     NOT NULL DEFAULT 'eq' COMMENT '运算符：eq/neq/in/gte/lte/exists',
  value_json      JSON            NOT NULL COMMENT '取值：{"values":["2023","2024"]} 或 {"value":2}',
  description     VARCHAR(200)    NULL COMMENT '条件说明（展示用）',
  created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  KEY idx_item (item_id),
  CONSTRAINT fk_cond_item FOREIGN KEY (item_id) REFERENCES biz_item (id) ON DELETE CASCADE
) ENGINE = InnoDB COMMENT = '事项适用条件表（流程匹配规则）';

-- 17. 意图字典表
CREATE TABLE biz_intent (
  id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '意图ID',
  intent_code   VARCHAR(32)     NOT NULL COMMENT '意图编码：POLICY_QA/PROCESS_APPLY/MATERIAL_PREP/PROGRESS_QUERY/OTHER',
  intent_name   VARCHAR(50)     NOT NULL COMMENT '意图名称',
  keywords      VARCHAR(500)    NULL COMMENT '初筛关键词，逗号分隔',
  handler_type  VARCHAR(32)     NOT NULL DEFAULT 'ROUTE_QA' COMMENT '路由去向：ROUTE_QA政策问答/ROUTE_PROCESS流程办理/ROUTE_TOOL工具调用/FALLBACK兜底',
  status        TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '状态：1启用 0停用',
  created_at    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_intent_code (intent_code)
) ENGINE = InnoDB COMMENT = '意图字典表';

-- =====================================================================
-- 五、办理与附件（5 张）
-- =====================================================================

-- 18. 附件表（材料文件/模板/知识库源文件统一存储）
CREATE TABLE sys_attachment (
  id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '附件ID',
  biz_type      VARCHAR(32)     NOT NULL COMMENT '业务类型：application_material/template/kb_file/avatar',
  biz_id        BIGINT UNSIGNED NULL COMMENT '关联业务ID（可先上传后关联）',
  file_name     VARCHAR(200)    NOT NULL COMMENT '文件名',
  storage_path  VARCHAR(500)    NOT NULL COMMENT '存储路径/对象存储Key',
  file_size     BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '文件大小（字节）',
  mime_type     VARCHAR(100)    NULL COMMENT 'MIME类型',
  uploader_id   BIGINT UNSIGNED NULL COMMENT '上传人，关联 sys_user.id',
  created_at    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  KEY idx_biz (biz_type, biz_id)
) ENGINE = InnoDB COMMENT = '附件表';

-- 19. 办件申请表（对应“我的办件”“表单预填”“办理进度”页面）
CREATE TABLE biz_application (
  id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '办件ID',
  app_no          VARCHAR(32)     NOT NULL COMMENT '申请编号，如 AP20251208000001',
  user_id         BIGINT UNSIGNED NOT NULL COMMENT '申请人ID',
  item_id         BIGINT UNSIGNED NOT NULL COMMENT '事项ID',
  status          TINYINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '状态：0草稿 1已提交 2审核中 3已通过 4已驳回 5已办结 6已取消',
  current_step_no INT UNSIGNED    NOT NULL DEFAULT 0 COMMENT '当前审批节点序号',
  form_data       JSON            NULL COMMENT '表单数据（AI预填+用户修改）',
  deadline_date   DATE            NULL COMMENT '预计办结日期（提交时按 expected_days 计算）',
  submitted_at    DATETIME        NULL COMMENT '提交时间',
  finished_at     DATETIME        NULL COMMENT '办结时间',
  reject_reason   VARCHAR(500)    NULL COMMENT '驳回原因（摘要）',
  created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_app_no (app_no),
  KEY idx_user_status (user_id, status),
  KEY idx_item (item_id),
  KEY idx_submitted (submitted_at),
  CONSTRAINT fk_app_user FOREIGN KEY (user_id) REFERENCES sys_user (id),
  CONSTRAINT fk_app_item FOREIGN KEY (item_id) REFERENCES biz_item (id)
) ENGINE = InnoDB COMMENT = '办件申请表';

-- 20. 办件材料提交表
CREATE TABLE biz_application_material (
  id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  application_id  BIGINT UNSIGNED NOT NULL COMMENT '办件ID',
  material_id     BIGINT UNSIGNED NOT NULL COMMENT '对应材料要求ID（biz_item_material.id）',
  attachment_id   BIGINT UNSIGNED NULL COMMENT '已上传文件ID（sys_attachment.id）',
  status          TINYINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '状态：0待上传 1待校验 2校验通过 3校验不通过',
  verify_remark   VARCHAR(300)    NULL COMMENT '校验意见',
  uploaded_at     DATETIME        NULL COMMENT '上传时间',
  created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_app_material (application_id, material_id),
  CONSTRAINT fk_am_app FOREIGN KEY (application_id) REFERENCES biz_application (id) ON DELETE CASCADE,
  CONSTRAINT fk_am_material FOREIGN KEY (material_id) REFERENCES biz_item_material (id),
  CONSTRAINT fk_am_att FOREIGN KEY (attachment_id) REFERENCES sys_attachment (id)
) ENGINE = InnoDB COMMENT = '办件材料提交表';

-- 21. 审批流转记录表
CREATE TABLE biz_approval_record (
  id               BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '记录ID',
  application_id   BIGINT UNSIGNED NOT NULL COMMENT '办件ID',
  step_no          INT UNSIGNED    NOT NULL COMMENT '审批节点序号',
  step_name        VARCHAR(100)    NULL COMMENT '节点名称（冗余，便于展示）',
  handler_user_id  BIGINT UNSIGNED NULL COMMENT '处理人ID',
  action           TINYINT UNSIGNED NOT NULL COMMENT '动作：1同意 2驳回 3转交 4撤回 5重提',
  remark           VARCHAR(500)    NULL COMMENT '审批意见',
  handled_at       DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '处理时间',
  created_at       DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  KEY idx_app (application_id, step_no),
  CONSTRAINT fk_ar_app FOREIGN KEY (application_id) REFERENCES biz_application (id) ON DELETE CASCADE
) ENGINE = InnoDB COMMENT = '审批流转记录表';

-- 22. 办理节点提醒表
CREATE TABLE biz_reminder (
  id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '提醒ID',
  application_id  BIGINT UNSIGNED NOT NULL COMMENT '办件ID',
  user_id         BIGINT UNSIGNED NOT NULL COMMENT '接收用户ID',
  reminder_type   VARCHAR(32)     NOT NULL COMMENT '类型：NODE_REACHED节点到达/MATERIAL_MISSING材料补交/DEADLINE_SOON时限临近',
  content         VARCHAR(500)    NOT NULL COMMENT '提醒内容',
  remind_at       DATETIME        NOT NULL COMMENT '计划提醒时间',
  status          TINYINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '状态：0待发送 1已发送 2已读',
  sent_at         DATETIME        NULL COMMENT '发送时间',
  created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  KEY idx_user_status (user_id, status),
  KEY idx_remind (remind_at),
  CONSTRAINT fk_remind_app FOREIGN KEY (application_id) REFERENCES biz_application (id) ON DELETE CASCADE
) ENGINE = InnoDB COMMENT = '办理节点提醒表';

-- =====================================================================
-- 六、评测与优化（3 张）
-- =====================================================================

-- 23. 未命中问题聚合表（对应管理端“未命中问题分析”）
--     由 qa_retrieval_log 中 answer_status=3 的问题按 question_hash 聚合
CREATE TABLE unmatched_question (
  id             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '记录ID',
  question       VARCHAR(500)    NOT NULL COMMENT '问题文本（归一化后）',
  question_hash  CHAR(64)        NOT NULL COMMENT '问题归一化后SHA-256，用于聚合去重',
  reason         TINYINT UNSIGNED NOT NULL COMMENT '原因：1无召回 2低置信 3无匹配流程',
  occur_count    INT UNSIGNED    NOT NULL DEFAULT 1 COMMENT '累计出现次数',
  first_seen_at  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '首次出现时间',
  last_seen_at   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '最近出现时间',
  status         TINYINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '处理状态：0待处理 1已处理 2已忽略',
  handle_note    VARCHAR(500)    NULL COMMENT '处理说明（如已补录知识库）',
  handled_by     BIGINT UNSIGNED NULL COMMENT '处理人，关联 sys_user.id',
  updated_at     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_question_hash (question_hash),
  KEY idx_status_time (status, last_seen_at)
) ENGINE = InnoDB COMMENT = '未命中问题聚合表';

-- 24. 评测用例表（问题—标准答案—依据条款）
CREATE TABLE eval_case (
  id                BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '用例ID',
  question          VARCHAR(500)    NOT NULL COMMENT '测试问题',
  expected_answer   TEXT            NOT NULL COMMENT '标准答案',
  expected_chunks   JSON            NULL COMMENT '依据条款：[{"docTitle":"...","clauseNo":"第十二条","chunkId":123}]',
  expected_intent   VARCHAR(32)     NULL COMMENT '预期意图',
  category          VARCHAR(50)     NULL COMMENT '用例分类',
  status            TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '状态：1启用 0停用',
  created_by        BIGINT UNSIGNED NULL COMMENT '创建人，关联 sys_user.id',
  created_at        DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at        DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  KEY idx_category (category)
) ENGINE = InnoDB COMMENT = '评测用例表';

-- 25. 评测结果表（纯大模型 / 仅检索 / 混合智能体 三方案对比）
CREATE TABLE eval_result (
  id                BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '结果ID',
  case_id           BIGINT UNSIGNED NOT NULL COMMENT '用例ID',
  scheme            VARCHAR(32)     NOT NULL COMMENT '对比方案：LLM_ONLY/RETRIEVAL_ONLY/HYBRID_AGENT',
  batch_no          VARCHAR(32)     NULL COMMENT '评测批次号',
  retrieval_hit     TINYINT UNSIGNED NULL COMMENT '检索命中：1命中 0未命中（无检索方案为NULL）',
  answer_correct    TINYINT UNSIGNED NULL COMMENT '回答正确：1是 0否',
  citation_correct  TINYINT UNSIGNED NULL COMMENT '引用正确：1是 0否',
  intent_correct    TINYINT UNSIGNED NULL COMMENT '意图识别正确：1是 0否',
  latency_ms        INT UNSIGNED    NULL COMMENT '响应耗时（毫秒）',
  created_at        DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  KEY idx_batch (batch_no, scheme),
  KEY idx_case (case_id),
  CONSTRAINT fk_er_case FOREIGN KEY (case_id) REFERENCES eval_case (id) ON DELETE CASCADE
) ENGINE = InnoDB COMMENT = '评测结果表';

-- =====================================================================
-- 初始化基础数据（可选）
-- =====================================================================
INSERT INTO sys_role (role_code, role_name, remark) VALUES
  ('STUDENT', '学生',     '用户端：咨询、办理、查询'),
  ('STAFF',   '业务教师', '办件审批、我的学生（困难等级配置）、知识库查阅'),
  ('ADMIN',   '系统管理员', '全部权限（系统管理，受保护）');

INSERT INTO biz_category (category_name, sort_no) VALUES
  ('奖助学金', 10),
  ('助学贷款', 20),
  ('请假销假', 30),
  ('学籍异动', 40),
  ('毕业服务', 50);

INSERT INTO biz_intent (intent_code, intent_name, keywords, handler_type) VALUES
  ('POLICY_QA',      '政策咨询', '是什么,能不能,政策,规定,标准', 'ROUTE_QA'),
  ('PROCESS_APPLY',  '流程办理', '申请,办理,怎么办,想办',       'ROUTE_PROCESS'),
  ('MATERIAL_PREP',  '材料准备', '材料,表格,盖章,清单',         'ROUTE_PROCESS'),
  ('PROGRESS_QUERY', '进度查询', '进度,到哪,审核,审批',         'ROUTE_TOOL'),
  ('OTHER',          '其他',     NULL,                          'FALLBACK');

-- =====================================================================
-- 智办校园 · RBAC 菜单与审计增量脚本
-- 在 schema_mysql.sql（25 张业务表）之后执行，总计 28 张表
-- 对应报告 §2.3.1（角色菜单控制）与 §2.3.2（审计日志）
-- =====================================================================

USE ca;

-- 26. 菜单表（前端动态路由数据源）
CREATE TABLE IF NOT EXISTS sys_menu (
  id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '菜单ID',
  parent_id   BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '上级菜单ID，0为顶级',
  menu_name   VARCHAR(50)     NOT NULL COMMENT '菜单名称',
  route_path  VARCHAR(200)    NOT NULL COMMENT '前端路由路径',
  component   VARCHAR(200)    NULL COMMENT '前端组件路径',
  icon        VARCHAR(50)     NULL COMMENT '图标标识',
  menu_type   CHAR(1)         NOT NULL DEFAULT 'C' COMMENT '类型：M目录 C菜单',
  perm_code   VARCHAR(100)    NULL COMMENT '权限标识',
  sort_no     INT             NOT NULL DEFAULT 0 COMMENT '排序号',
  visible     TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '是否可见：1是 0否',
  status      TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '状态：1启用 0停用',
  created_at  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id)
) ENGINE = InnoDB COMMENT = '菜单表';

-- 27. 角色菜单关联表
CREATE TABLE IF NOT EXISTS sys_role_menu (
  id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  role_id     BIGINT UNSIGNED NOT NULL COMMENT '角色ID',
  menu_id     BIGINT UNSIGNED NOT NULL COMMENT '菜单ID',
  created_at  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_role_menu (role_id, menu_id),
  CONSTRAINT fk_rm_role FOREIGN KEY (role_id) REFERENCES sys_role (id) ON DELETE CASCADE,
  CONSTRAINT fk_rm_menu FOREIGN KEY (menu_id) REFERENCES sys_menu (id) ON DELETE CASCADE
) ENGINE = InnoDB COMMENT = '角色菜单关联表';

-- 28. 操作审计日志表
CREATE TABLE IF NOT EXISTS sys_audit_log (
  id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '日志ID',
  user_id     BIGINT UNSIGNED NULL COMMENT '操作用户ID',
  username    VARCHAR(64)     NULL COMMENT '用户名（冗余）',
  module      VARCHAR(50)     NOT NULL COMMENT '业务模块',
  action      VARCHAR(100)    NOT NULL COMMENT '操作动作',
  method      VARCHAR(10)     NULL COMMENT 'HTTP方法',
  uri         VARCHAR(200)    NULL COMMENT '请求路径',
  params      VARCHAR(2000)   NULL COMMENT '参数摘要（截断）',
  ip          VARCHAR(64)     NULL COMMENT '客户端IP',
  status      TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '结果：1成功 0失败',
  error_msg   VARCHAR(500)    NULL COMMENT '异常信息（截断）',
  cost_ms     INT UNSIGNED    NULL COMMENT '耗时（毫秒）',
  created_at  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  KEY idx_time (created_at),
  KEY idx_user (user_id)
) ENGINE = InnoDB COMMENT = '操作审计日志表';

-- 菜单种子数据（固定 ID，便于角色映射）
INSERT IGNORE INTO sys_menu (id, parent_id, menu_name, route_path, component, icon, menu_type, perm_code, sort_no, visible, status) VALUES
  (1, 0, '智能咨询',   '/chat',            'views/chat/index',          'sparkles', 'C', 'chat:view',        10, 1, 1),
  (2, 0, '办事大厅',   '/hall',            'views/hall/index',          'grid',     'C', 'hall:view',        20, 1, 1),
  (3, 0, '我的办件',   '/applications',    'views/applications/index',  'list',     'C', 'application:view', 30, 1, 1),
  (4, 0, '政策知识库', '/knowledge',       'views/knowledge/index',     'book',     'C', 'knowledge:view',   40, 1, 1),
  (5, 0, '历史会话',   '/history',         'views/history/index',       'history',  'C', 'history:view',     50, 1, 1),
  (6, 0, '帮助与反馈', '/feedback',        'views/feedback/index',      'thumb',    'C', 'feedback:view',    60, 1, 1),
  (7, 0, '数据驾驶舱', '/dashboard',       'views/dashboard/index',     'chart',    'C', 'dashboard:view',   10, 1, 1),
  (8, 0, '知识库管理', '/kb-admin',        'views/kb-admin/index',      'db',       'C', 'kb:manage',        20, 1, 1),
  (9, 0, '流程配置',   '/process-config',  'views/process-config/index','flow',     'C', 'process:manage',   30, 1, 1),
  (10, 0, '未命中分析','/unmatched',       'views/unmatched/index',     'alert',    'C', 'unmatched:manage', 40, 1, 1),
  (11, 0, '日志与评测','/logs',            'views/logs/index',          'sliders',  'C', 'eval:view',        50, 1, 1),
  (12, 0, '用户与权限','/system/users',    'views/system/users/index',  'users',    'C', 'system:user',      60, 1, 1);

-- 角色菜单映射：ADMIN 全部；STUDENT 用户端 6 项
INSERT IGNORE INTO sys_role_menu (role_id, menu_id)
SELECT r.id, m.id FROM sys_role r CROSS JOIN sys_menu m WHERE r.role_code = 'ADMIN';

INSERT IGNORE INTO sys_role_menu (role_id, menu_id)
SELECT r.id, m.id FROM sys_role r JOIN sys_menu m ON m.id IN (1, 2, 3, 4, 5, 6)
WHERE r.role_code = 'STUDENT';

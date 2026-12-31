-- =============================================================
-- 管理端「Agent 配置」：模型/API Key/Prompt/检索策略的可视化配置
-- 1) sys_agent_config：数据库覆盖项（未配置项回退环境变量与内置默认值，保存后即时生效）
--    其中 *.api-key 以 AES-256-GCM 密文（enc:v1:...）存储，JWT_SECRET 变更后需重新填写 Key
-- 2) 菜单与权限：Agent 配置 /agent-config，权限标识 agent:config，默认仅 ADMIN 角色可见
-- 执行后如管理员已登录且页面未出现菜单，请重新登录或在服务器执行 redis-cli INCR login:rbac:version
-- =============================================================

USE ca;

CREATE TABLE IF NOT EXISTS sys_agent_config (
  id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  config_key      VARCHAR(100)    NOT NULL COMMENT '配置键：ai.provider / ai.<provider>.api-key / embedding.* / rerank.* / guard.* / retrieval.* / prompt.<key>',
  config_value    MEDIUMTEXT      NULL COMMENT '配置值（API Key 为 enc:v1: 密文，Prompt 为提示词正文，其余为文本值）',
  config_group    VARCHAR(32)     NOT NULL COMMENT '分组：model / guard / retrieval / prompt',
  description     VARCHAR(200)    NULL COMMENT '配置说明',
  updated_by      BIGINT UNSIGNED NULL COMMENT '最后修改人ID',
  updated_by_name VARCHAR(64)     NULL COMMENT '最后修改人姓名',
  updated_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '最后修改时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_agent_config_key (config_key)
) ENGINE = InnoDB COMMENT = 'Agent 运行配置（覆盖环境变量与默认提示词，保存后即时生效）';

INSERT INTO sys_menu (parent_id, menu_name, route_path, component, icon, menu_type, perm_code, sort_no, visible, status)
SELECT 0, 'Agent 配置', '/agent-config', 'views/agent-config/index', 'bot', 'C', 'agent:config', 25, 1, 1
FROM (SELECT 1) t
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE route_path = '/agent-config' OR perm_code = 'agent:config');

INSERT INTO sys_role_menu (role_id, menu_id)
SELECT r.id, m.id
FROM sys_role r
JOIN sys_menu m ON m.perm_code = 'agent:config'
WHERE r.role_code = 'ADMIN'
  AND NOT EXISTS (SELECT 1 FROM sys_role_menu rm WHERE rm.role_id = r.id AND rm.menu_id = m.id);

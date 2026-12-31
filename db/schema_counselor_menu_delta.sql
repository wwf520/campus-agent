-- =============================================================
-- C7 “我的学生”菜单与权限种子：STAFF 与 ADMIN 可见
-- =============================================================

USE ca;

INSERT INTO sys_menu (parent_id, menu_name, route_path, component, icon, menu_type, perm_code, sort_no, visible, status)
SELECT 0, '我的学生', '/counselor/students', 'views/counselor/students/index', 'users', 'C', 'counselor:student', 35, 1, 1
FROM (SELECT 1) t
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE route_path = '/counselor/students');

INSERT INTO sys_role_menu (role_id, menu_id)
SELECT r.id, m.id
FROM sys_role r
JOIN sys_menu m ON m.route_path = '/counselor/students'
WHERE r.role_code IN ('ADMIN', 'STAFF')
  AND NOT EXISTS (SELECT 1 FROM sys_role_menu rm WHERE rm.role_id = r.id AND rm.menu_id = m.id);

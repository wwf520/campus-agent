-- =============================================================
-- P3-01 演示步骤数据：为国家助学金申请与学生请假办理配置办理步骤
-- 可重复执行（按事项清理旧步骤后重建）
-- =============================================================

DELETE FROM biz_item_step WHERE item_id IN (
  SELECT id FROM biz_item WHERE item_code IN ('NATIONAL_GRANT', 'LEAVE_APPLY')
);

INSERT INTO biz_item_step (item_id, step_no, step_name, handle_mode, description, duration)
SELECT id, 1, '学生提交申请', 1, '在智办校园平台填写申请表、上传材料并提交', '1个工作日' FROM biz_item WHERE item_code = 'NATIONAL_GRANT'
UNION ALL SELECT id, 2, '学院初审', 1, '辅导员与学院审核家庭经济困难认定结果与材料完整性', '3个工作日' FROM biz_item WHERE item_code = 'NATIONAL_GRANT'
UNION ALL SELECT id, 3, '学校复审', 1, '学生资助中心复核名单与档次', '5个工作日' FROM biz_item WHERE item_code = 'NATIONAL_GRANT'
UNION ALL SELECT id, 4, '结果公示', 1, '校内公示拟资助名单（不少于 3 个工作日）', '3个工作日' FROM biz_item WHERE item_code = 'NATIONAL_GRANT'
UNION ALL SELECT id, 5, '资助发放', 2, '按学期发放至学生银行卡', '按学期' FROM biz_item WHERE item_code = 'NATIONAL_GRANT'
UNION ALL SELECT id, 1, '提交请假申请', 1, '填写请假类型与起止时间，提交请假条', '即时' FROM biz_item WHERE item_code = 'LEAVE_APPLY'
UNION ALL SELECT id, 2, '辅导员审批', 1, '辅导员核验事由与家长知情情况', '1个工作日' FROM biz_item WHERE item_code = 'LEAVE_APPLY'
UNION ALL SELECT id, 3, '学院备案', 1, '学院登记销假与考勤备案', '1个工作日' FROM biz_item WHERE item_code = 'LEAVE_APPLY';

-- =============================================================
-- P2-07 工具演示数据：2 个事项（国家助学金申请、学生请假办理）
-- 含材料要求与适用条件；可重复执行（按 item_code 清理后重建）
-- =============================================================

DELETE FROM biz_item WHERE item_code IN ('NATIONAL_GRANT', 'LEAVE_APPLY');
DELETE FROM biz_item_material WHERE item_id NOT IN (SELECT id FROM biz_item);
DELETE FROM biz_condition WHERE item_id NOT IN (SELECT id FROM biz_item);

INSERT INTO biz_item (category_id, item_code, item_name, summary, applicable_desc, time_limit, expected_days,
                      online_available, match_keywords, status, sort_no)
VALUES (1, 'NATIONAL_GRANT', '国家助学金申请',
        '面向家庭经济困难全日制本专科学生的国家助学金申请，每学年评审一次。',
        '具有我校正式学籍的全日制本专科在校学生，且已完成本学年家庭经济困难认定。',
        '15个工作日', 15, 1, '助学金,国家助学金,资助申请,困难生资助,贫困补助,贫困生补助,困难补助,经济困难补助,助学补助,贫困生,贫困生资助,贫困补助申请', 1, 10),
       (3, 'LEAVE_APPLY', '学生请假办理',
        '因病、因事请假 3 天以内的线上办理，超过 3 天需学院审批。',
        '全日制在校学生，请假类型与起止时间需明确。',
        '3个工作日', 3, 1, '请假,病假,事假,销假', 1, 20);

INSERT INTO biz_item_material (item_id, material_name, copies, obtain_way, need_seal, required, sort_no)
SELECT id, '国家助学金申请表', 2, '系统下载', 1, 1, 10 FROM biz_item WHERE item_code = 'NATIONAL_GRANT'
UNION ALL SELECT id, '家庭经济困难认定表', 1, '学院办理', 1, 1, 20 FROM biz_item WHERE item_code = 'NATIONAL_GRANT'
UNION ALL SELECT id, '身份证复印件', 1, '自行准备', 0, 1, 30 FROM biz_item WHERE item_code = 'NATIONAL_GRANT'
UNION ALL SELECT id, '请假条', 1, '系统下载', 0, 1, 10 FROM biz_item WHERE item_code = 'LEAVE_APPLY'
UNION ALL SELECT id, '家长知情书', 1, '自行准备', 0, 0, 20 FROM biz_item WHERE item_code = 'LEAVE_APPLY';

INSERT INTO biz_condition (item_id, condition_type, operator, value_json, description)
SELECT id, 'grade', 'in', '{"values":["2021级","2022级","2023级","2024级"]}', '面向 2021-2024 级全日制在校生' FROM biz_item WHERE item_code = 'NATIONAL_GRANT'
UNION ALL SELECT id, 'difficultyLevel', 'exists', '{}', '需完成本学年家庭经济困难认定（特别困难/困难/一般困难）' FROM biz_item WHERE item_code = 'NATIONAL_GRANT'
UNION ALL SELECT id, 'leaveType', 'exists', '{}', '需明确请假类型（病假/事假等）' FROM biz_item WHERE item_code = 'LEAVE_APPLY'
UNION ALL SELECT id, 'timeRange', 'exists', '{}', '需明确起止时间' FROM biz_item WHERE item_code = 'LEAVE_APPLY';

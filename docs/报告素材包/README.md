# 报告素材包清单（P6-05）

> 供报告“系统实现/测试”章节直接引用；文件均在本仓库内，随代码版本同步。

## 1. 架构与数据

| 素材 | 位置 |
| --- | --- |
| 数据库 DDL（28 张表 + 增量） | `db/schema_mysql.sql`、`db/schema_rbac_delta.sql`、`db/schema_pgvector.sql`、`db/schema_p1_08_metadata_delta.sql`、`db/schema_p4_02_config_delta.sql` |
| 数据库设计说明 | `db/数据库设计说明.md` |
| 部署编排 | `docker-compose.yml`、`Dockerfile`、`frontend/nginx.conf`、`docs/deploy/运维手册.md` |

## 2. 评测与指标（P1-11 / P5）

| 素材 | 位置 |
| --- | --- |
| 检索基线四方案（含批次与逐题明细） | `docs/eval/P1-11_retrieval_baseline_*.json`；最新批次 P1-11-20261210105639（75 用例） |
| 四组对照生成评测 | `docs/eval/P5-02_answer_comparison_P5-02-20261210104621.json` |
| 指标汇总（检索/生成/流程/压测） | `docs/eval/P5-03_metrics_summary.md` |
| 压测原始数据与 JMeter 计划 | `docs/eval/P5-04_loadtest_report.json`、`docs/loadtest/campus_agent.jmx` |
| 意图/槽位/工具评测 | `docs/eval/intent_cases_p2_05.json`、`slot_cases_p2_06.json` 及报告 |

## 3. 功能联调证据（E2E 脚本，可复跑）

| 模块 | 脚本 |
| --- | --- |
| 认证冒烟 | `AuthSmokeTest`（JUnit） |
| 知识库检索/生命周期 | `docs/eval/p103_e2e.mjs`（多格式解析）等 |
| 智能咨询（意图/槽位/工具/拒答/引用/反馈） | P2 联调记录 + `p404_e2e.mjs`（日志与评价） |
| 办件全链路 | `p309_e2e.mjs`（进度/提醒）、`p402_e2e.mjs`（流程配置联动） |
| 管理端 | `p401_e2e.mjs`（驾驶舱）、`p403_e2e.mjs`（未命中）、`p405_407_e2e.mjs`（权限/浏览/历史）、`p6_storage_e2e.mjs`（对象存储） |

## 4. 交付样例

| 素材 | 位置 |
| --- | --- |
| 表单/清单导出 Word/PDF 样例 | `docs/exports/` |
| 政策解析样例（TXT/HTML/Word） | `docs/samples/` |
| 演示数据与脱敏说明 | `docs/演示数据与脱敏说明.md` |
| 答辩演示脚本 | `docs/答辩演示脚本.md` |

## 5. 页面截图（docs/报告素材包/screenshots/）

| 文件 | 页面 |
| --- | --- |
| 01-驾驶舱.png | 数据驾驶舱（四指标+趋势+分布） |
| 02-流程配置-完整度.png | 流程配置（完整度 8/8） |
| 03-未命中分析.png | 未命中问题分析（频次/原因/处理动作） |
| 04-日志详情弹窗.png | 问答日志详情（Top 召回/引用/回答/评价） |
| 05-用户与权限-角色菜单.png | 角色菜单分配（树形勾选） |
| 06-政策知识库浏览.png | 政策条款浏览（引用锚点） |
| 07-历史会话.png | 历史会话与继续对话 |
| 08-帮助与反馈.png | FAQ 快捷提问与人工渠道 |
| 09-我的办件.png | 办件列表与撤回/重提 |
| 10-办理进度.png | 节点进度+动态时间线+提醒 |
| 11-材料清单.png | 个性化清单与进度环 |
| 12-表单填报.png | 学籍预填动态表单 |
| 13-登录页.png | 登录入口 |
| 14-智能咨询.png | 多轮对话与引用 |
| 15-知识库管理.png | 文档审核与检索测试台 |

> 截图于 2026-12-10 通过内置浏览器逐页生成；控制台除 Vite HMR WebSocket（dev server 停止时）外无错误。

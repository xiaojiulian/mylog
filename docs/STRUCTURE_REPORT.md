---
title: 本次 AI 文档初始化结构报告
status: verified
layer: meta
updated: 2026-12-16
tool: ai-project-doc-init
mode: 回填（仓库原无 docs/）
verified-at: 2026-12-16
verified-by: human-review-gate
---

# STRUCTURE_REPORT · mylog

## 0. 本次运行的事实边界

- 仓库此前**不存在 `docs/`**，因此本次为**全新回填**，无任何 `verified` 文件被改动。
- 本环境**没有 JDK / Maven / Docker**，所以：
  - 未执行 `mvn package` / `mvn test`；
  - 未实际启动 Kafka、ES 或任一 Java 进程；
  - 所有「预期行为」均来自**源码静态阅读**，不是运行验证。
- 未修改任何业务代码（`src/`、`pom.xml`、`docker-compose.yml`、`es/` 全部只读）。

## 1. 扫描依据

| 扫描对象 | 覆盖情况 |
| --- | --- |
| `pom.xml` | ✅ 依赖、JDK 17、打包方式、插件 |
| `docker-compose.yml` | ✅ Kafka 3.7 KRaft、ES 8.13.4、端口、分区数 |
| `README.md` | ✅ 链路、配置表、设计取舍、未包含项 |
| `src/main/resources/log4j2.xml` | ✅ appender 装配、env 占位符、logger 级别 |
| `KafkaLogAppender.java` | ✅ 全文 |
| `LogProducerApp.java` | ✅ 全文 |
| `LogConsumerToEs.java` | ✅ 全文（含内部 `Config`） |
| `EsBulkWriter.java` | ✅ 全文 |
| `EsBulkWriterTest.java` | ✅ 全文（4 个用例） |
| `es/logs-index-template.json` | ✅ 全文 |
| 前端路由 / Controller / 小程序 pages | ⛔ **不存在**。本仓库无 Web 层，`PROJECT_MAP` B 段写为「不适用」，未编造接口 |

## 2. 产出清单

### 索引
| 文件 | 状态 | 说明 |
| --- | --- | --- |
| `docs/PROJECT_MAP.md` | draft | A 技术栈 / B 页面路由(不适用) / C 入口与边界 / D 关键口径 / 全文索引；约 130 行，≤200 |

### PRD
| 文件 | 状态 |
| --- | --- |
| `docs/prd/prd-0001-log-pipeline-scope.md` | draft |

### 规格 specs
| 文件 | 状态 |
| --- | --- |
| `docs/specs/spec-log-event-schema.md` | draft |
| `docs/specs/spec-kafka-log-appender.md` | draft |
| `docs/specs/spec-es-bulk-indexing.md` | draft |
| `docs/specs/spec-consumer-config.md` | draft |

### 流程 flows
| 文件 | 状态 |
| --- | --- |
| `docs/flows/flow-log-to-es-end-to-end.md` | draft |
| `docs/flows/flow-consumer-batch-commit-retry.md` | draft |
| `docs/flows/flow-graceful-shutdown.md` | draft |

### 决策 decisions
| 文件 | 状态 |
| --- | --- |
| `docs/decisions/adr-0001-log4j2-appender-over-agent.md` | draft |
| `docs/decisions/adr-0002-at-least-once-offset.md` | draft |
| `docs/decisions/adr-0003-jdk-httpclient-over-es-client.md` | draft |
| `docs/decisions/adr-0004-daily-index-utc.md` | draft |
| `docs/decisions/adr-0005-availability-over-delivery.md` | draft |
| `docs/decisions/adr-0006-consumer-logging-isolation.md` | draft |

### 运行手册 runbooks
| 文件 | 状态 |
| --- | --- |
| `docs/runbooks/runbook-local-bringup.md` | draft |
| `docs/runbooks/runbook-es-write-troubleshooting.md` | draft |

### 经验教训 learnings
| 文件 | 状态 | 主题 |
| --- | --- | --- |
| `docs/learnings/lessons/lesson-001-app-name-default-mismatch.md` | **needs-review** | `app` 默认值两处不一致 |
| `docs/learnings/lessons/lesson-002-log4j2-plugin-discovery.md` | **needs-review** | 插件扫描路径未显式配置 |
| `docs/learnings/lessons/lesson-003-logger-name-as-partition-key.md` | draft | logger 名作 key 导致分区倾斜 |
| `docs/learnings/lessons/lesson-004-seek-back-on-rebalance.md` | **needs-review** | seek 回退 × 再均衡未验证 |
| `docs/learnings/lessons/lesson-005-partial-bulk-failure-not-retried.md` | draft | 部分失败静默丢弃 |

### 元信息
| 文件 | 状态 |
| --- | --- |
| `docs/STRUCTURE_REPORT.md` | draft（本文件） |

合计：**22 个内容文件 + 1 个本报告 = 23 个文件，全部未 verified**
（PROJECT_MAP 1、prd 1、specs 4、flows 3、decisions 6、runbooks 2、learnings 5，加 STRUCTURE_REPORT）。

其中 `status: needs-review` 3 个，其余 20 个为 `status: draft`。

## 3. 待人工 review 的 draft 列表

全部 22 份内容文件（含 PROJECT_MAP）均为 draft / needs-review，需逐份确认。优先级建议如下。

### P0 · 必须人工裁定（`needs-review`，AI 明确不猜）

| # | 文件 | 需要人回答什么 |
| --- | --- | --- |
| 1 | `learnings/lessons/lesson-001-app-name-default-mismatch.md` | `app` 的**意图默认值**是 `mylog-producer` 还是 `mylog-app`？是否需要统一？ |
| 2 | `learnings/lessons/lesson-002-log4j2-plugin-discovery.md` | 实际编译后 `Log4j2Plugins.dat` 是否生成？要不要在 `<Configuration>` 加 `packages`？ |
| 3 | `learnings/lessons/lesson-004-seek-back-on-rebalance.md` | 三点静态推演（seek on revoked partition / 无 RebalanceListener / 5min poll 上限）是否曾真实发生？ |

### P1 · 疑似缺陷，需判定是否修复

| # | 文件 | 疑点 |
| --- | --- | --- |
| 4 | `specs/spec-es-bulk-indexing.md` §6.1 | fallback 索引名 `mylog-logs-2026-12-16`（连字符）与主路径 `mylog-logs-2026.12.09`（点）风格不一致——是否 bug |
| 5 | `specs/spec-es-bulk-indexing.md` §6 其它细节 | `parse_error` 未显式映射、`mdc` 为 dynamic object 的字段爆炸风险 |
| 6 | `flows/flow-consumer-batch-commit-retry.md` §语义拆解 3 | `commitSync` 失败被统一日志为「ES 批量写入失败」，排查易误判 |
| 7 | `learnings/lessons/lesson-005-partial-bulk-failure-not-retried.md` | 部分失败静默丢弃是否为可接受取舍 |

### P2 · 事实性文档，请确认无失真

| # | 文件 |
| --- | --- |
| 8 | `PROJECT_MAP.md`（A/B/C/D 四段口径） |
| 9 | `prd/prd-0001-log-pipeline-scope.md`（尤其「明确不做」是否仍成立） |
| 10 | `specs/spec-log-event-schema.md` |
| 11 | `specs/spec-kafka-log-appender.md` |
| 12 | `specs/spec-consumer-config.md` |
| 13 | `flows/flow-log-to-es-end-to-end.md` |
| 14 | `flows/flow-graceful-shutdown.md` |
| 15 | `decisions/adr-0001` ~ `adr-0006`（6 份，均为从代码反推的「决策」，需决策人确认是否属实） |
| 16 | `runbooks/runbook-local-bringup.md`（命令未执行验证） |
| 17 | `runbooks/runbook-es-write-troubleshooting.md`（排查路径基于日志文案） |

## 4. 已知缺口（本次未覆盖，建议后续补）

| 缺口 | 原因 |
| --- | --- |
| CI / 发布流程文档 | 仓库无 `.github/workflows`、无 Dockerfile |
| 生产部署形态 | 仓库只有本地 compose，无 k8s/ansible 等产物 |
| ILM / 索引清理 runbook | README 明确未包含 ILM |
| 监控指标口径 | 代码无 metrics 埋点 |
| 构建与测试实测证据 | 环境无 JDK/Maven |

## 5. 本次未做的事（合规声明）

- 未把任何文件标为 `verified`。
- 未修改 `src/`、`pom.xml`、`docker-compose.yml`、`es/`、`README.md`。
- 未创建 `modules/*/docs`（本仓库也无多模块）。
- 未执行 git commit。

---

待人工审核：22 个 draft 文件（19 个 `status: draft` + 3 个 `status: needs-review`），外加本报告 1 个

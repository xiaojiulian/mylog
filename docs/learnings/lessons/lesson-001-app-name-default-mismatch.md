---
title: Lesson-001 app 字段默认值在两处不一致
status: needs-review
layer: learning
severity: low
sources:
  - src/main/resources/log4j2.xml
  - src/main/java/com/example/mylog/appender/KafkaLogAppender.java
updated: 2026-12-16
---

# Lesson-001 · `app` 字段默认值在两处不一致

## 现象

同一个「默认 app 名」在两个地方不同：

| 位置 | 默认值 |
| --- | --- |
| `src/main/resources/log4j2.xml` 第 17 行 `${env:APP_NAME:-mylog-producer}` | `mylog-producer` |
| `KafkaLogAppender.createAppender` 第 83 行 `firstNonBlank(app, System.getenv("APP_NAME"), "mylog-app")` | `mylog-app` |

## 影响

- 只要走 `log4j2.xml`（正常路径），得到的是 `mylog-producer`，与 README 文档一致。
- 只有在**其他应用的 log4j2 配置**里声明 `<KafkaLogAppender/>` 但**不写 `app` 属性**时，才落到代码兜底的 `mylog-app`。
- 后果：ES 中 `app` 字段出现两个「默认值」，按 app 聚合时分裂，**难以察觉**（两者看起来都像真实应用名）。

## 建议

显式统一为一个值（倾向 `unknown-app` 之类的中性兜底，避免伪装成真实应用名），并在 README 中说明。
另外 `app` 属性事实上是必填的业务语义，建议缺少时打 WARN 而不是静默兜底。

## 为什么标 needs-review

无法从代码判断哪个值是团队**意图**中的默认值；需要负责人裁定，不适合 AI 自行修改。

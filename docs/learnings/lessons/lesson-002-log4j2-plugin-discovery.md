---
title: Lesson-002 log4j2 自定义插件需要能被扫描到
status: needs-review
layer: learning
severity: high
sources:
  - src/main/java/com/example/mylog/appender/KafkaLogAppender.java
  - src/main/resources/log4j2.xml
updated: 2026-12-16
---

# Lesson-002 · log4j2 自定义插件需要能被扫描到

## 事实

`KafkaLogAppender` 用 `@Plugin(name="KafkaLogAppender", category=Node.CATEGORY, elementType=Appender.ELEMENT_TYPE)` 声明插件。

`src/main/resources/log4j2.xml` 直接写：

```xml
<KafkaLogAppender name="Kafka" bootstrapServers="..." .../>
```

但 `<Configuration>` 上**没有** `packages` 属性。

## 为什么会踩

log4j2 发现自定义插件的途径：
1. `<Configuration packages="com.example.mylog.appender">` 显式声明包；
2. `Log4j2Plugins.dat`（由 `log4j-plugin-processor` 注解处理器在编译期生成于 jar 内）；
3. `log4j2.plugin.lookup` / 系统属性指定。

本项目用 `maven-compiler-plugin` 默认配置，`log4j-core` 作为普通依赖会带上其注解处理器，
**有可能**在 `target/classes` 下生成 `META-INF/.../Log4j2Plugins.dat`。但这依赖注解处理器被正确激活。

## 风险

若插件未被发现，log4j2 会报 `Configuration ... element KafkaLogAppender is not valid` 或
`Unable to invoke factory method`，并**忽略该 appender**——表现为：控制台有日志，Kafka 里没有。
这是**静默降级**，极易误判为 Kafka 连不上。

## 自检命令

```bash
# 1. 看插件描述符是否生成
find target -name 'Log4j2Plugins.dat'

# 2. 开 log4j2 内部日志
java -Dlog4j2.debug=true -cp "target/classes:target/lib/*" \
     com.example.mylog.producer.LogProducerApp 2>&1 | grep -i KafkaLogAppender
```

## 建议

在 `<Configuration>` 上加 `packages="com.example.mylog.appender"` 作为兜底，成本极低。

## 为什么标 needs-review

本次初始化环境**无 JDK/Maven**，无法编译验证 `Log4j2Plugins.dat` 是否真的生成。
不确定是「已生效」还是「靠运气」，故不判定为 bug，只登记风险。

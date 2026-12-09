package com.example.mylog.producer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.ThreadContext;

/**
 * 采样端示例:业务代码完全不用感知 Kafka,调用 log4j2 打印日志后由
 * {@code KafkaLogAppender} 异步投递到 Kafka。
 *
 * <p>运行参数(系统属性):{@code -Dcount=20} 控制条数。</p>
 */
public final class LogProducerApp {

    private static final Logger log = LogManager.getLogger(LogProducerApp.class);

    private LogProducerApp() {
    }

    public static void main(String[] args) throws InterruptedException {
        int count = Integer.getInteger("count", 20);
        log.info("采样端启动，准备发送 {} 条业务日志", count);

        for (int i = 1; i <= count; i++) {
            ThreadContext.put("traceId", String.format("trace-%06d", i));
            try {
                log.info("订单创建成功 orderId={} amount={}", 10_000 + i, 99.90 * i);
                if (i % 5 == 0) {
                    log.warn("库存不足，已降级为预售 orderId={}", 10_000 + i);
                }
                if (i % 7 == 0) {
                    simulateDownstreamError(i);
                }
            } finally {
                ThreadContext.clearAll();
            }
            Thread.sleep(200);
        }

        log.info("采样端发送完成，共 {} 条", count);
        // 触发 appender stop(),flush 未发送的批次后关闭生产者
        LogManager.shutdown();
    }

    private static void simulateDownstreamError(int i) {
        try {
            throw new IllegalStateException("模拟下游超时 orderId=" + (10_000 + i));
        } catch (IllegalStateException e) {
            // 带异常的日志同样会被收集,并带上 stack_trace 字段
            log.error("调用下游支付服务失败", e);
        }
    }
}

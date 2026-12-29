# 通知异步链路设计：本地消息表 + MQ 异步消费 + 延时重试

> 日期：2026-08-28｜状态：已实施，相关编排层与 outbox/MQ 机制随后随服务拆分迁入 `OpenBlog-message`（见 `docs/superpowers/specs/2026-08-29-notification-service-split-design.md`）。
> 本文记录异步通知链路本身的设计决策；当前服务归属以拆分后的 message 服务为准。

---

## 0. 背景与边界

验证码邮件走「同步 Dubbo 直发」，可靠性已闭环（retries=0 + 幂等键 + `email_records.idempotency_key` 唯一索引），且统一通知抽象层已落地（Channel 策略 + 模板方法 + Registry + 门面），当前只实现 EMAIL 通道。

**双路径，而非全量迁异步：**

| 场景 | 通道 | 理由 |
|------|------|------|
| 注册/登录验证码 | 保持同步 Dubbo 直发 | 强反馈，用户盯页面等；已幂等可靠 |
| 站内信、周报、异常告警、欢迎邮件、营销 | MQ 异步 | 可容忍秒级延迟，量大、失败可重试、不阻塞主流程 |

两条路径共用同一套 Channel 策略与幂等键，只是投递触发方式不同。核心诉求：**不丢失、不重复、可靠送达**。

---

## 1. 核心机制

### 1.1 本地消息表（Transactional Outbox）

直接发 MQ 时「业务提交」与「消息入队」是两个独立动作，中间崩溃会丢消息。outbox 把待发通知作为 DB 记录，与业务动作在**同一本地事务**内提交。

`notification_outbox` 表（与 `email_records` 职责不同：那是发送结果记录，这是待投递任务）关键字段：

- `message_id`（UNIQUE）：全局幂等键（UUID），MQ 消息与消费去重共用
- `channel` / `recipient` / `subject` / `template_code` / `params_json`
- `status`：`PENDING → PUBLISHED → SENT`，失败走 `FAILED`（重试中）/ `DEAD`（死信）
- `retry_count` / `next_retry_at` / `last_error` / `sent_at`

**Relay**（`@Scheduled`，每 1~5s）扫 `PENDING` 且已过提交窗口的记录 → 发布 RocketMQ → 置 `PUBLISHED`。Relay 是至少一次发布，重复由消费端幂等兜住。

### 1.2 MQ 选型：RocketMQ

与 Dubbo/Nacos 同生态、原生延时消息（18 个等级）正是重试基石、部署轻量。消费端自己保证幂等（复用 `messageId` → `EmailSendRequest.idempotencyKey` → `email_records` 唯一索引，同一条消息重投多少次只发一封）。

### 1.3 消费与投递

Consumer 反序列化 `NotificationMessage` → `ChannelRegistry.resolve(channel).send(...)`（复用通知抽象层）→ 成功 ack 并更新 outbox=`SENT`；失败走重试。

### 1.4 延时重试

失败后按退避等级重投，重试消息携带同一 `messageId`（幂等仍生效，**重试不会重复发信**）：

| 重试次数 | 延时等级 | 说明 |
|---------|----------|------|
| 第 1 次 | 1s / 5s | 瞬时失败快速重试 |
| 2~3 次 | 30s / 1m | 中间退避 |
| 4~6 次 | 5m / 10m / 20m | 等短时不可用恢复 |
| ≥7 次 | 30m 起步 | 长退避 |
| > MAX（默认 8） | 死信 | 置 outbox=`DEAD`，告警人工介入 |

兜底：Relay 也可定期扫 `FAILED` 且 `next_retry_at <= now` 的记录主动补发。

### 1.5 可靠性矩阵

| 承诺 | 机制 | 落点 |
|------|------|------|
| 不丢失（提交后必投） | outbox 同事务 + Relay 至少一次 + MQ 持久化 | `submitAsync` 事务、Relay |
| 不丢失（消费后必送达） | 消费成功才 ack；失败进重试 | Consumer |
| 不重复 | `message_id` 唯一 + email 幂等键唯一索引 | `uk_message_id`、`email_records` |
| 可靠送达 | 延时退避重试 + 死信告警 | 延时消息 |
| 最终一致 | 状态机驱动，outbox 落库可对账 | 状态机 |

---

## 2. 与通知抽象层的衔接

- `NotificationService.submit()` 同步路径不动；新增 `submitAsync()` 写 outbox，两者共用校验
- `NotificationChannel` / `AbstractNotificationChannel` / `NotificationTemplateService` / `ChannelRegistry` 原样复用
- `NotificationMessage` 增加 `messageId` 字段
- EMAIL 通道复用既有幂等发信，异步只是把触发方式换成 MQ；短信/飞书通道为扩展位

---

## 3. 配置

```yaml
rocketmq:
  name-server: 10.21.76.221:9876
  producer:
    group: openblog-notification-producer

openblog:
  notification:
    outbox:
      enabled: true
      relay-cron: "*/5 * * * * *"
      publish-window-ms: 1000
      max-retry: 8
      topic: openblog_notification
```

---

## 附：同步 Dubbo 直发 vs MQ 异步

| 维度 | 同步 Dubbo（验证码用） | MQ 异步（其余通知用） |
|------|------------------------|------------------------|
| 反馈时效 | 秒级强反馈 | 秒~分钟级，可容忍 |
| 阻塞 | 业务线程阻塞等外部发信 | 不阻塞 |
| 失败补偿 | 删键报错，人工重试 | 自动退避重试 + 死信告警 |
| 幂等 | ✅ 已闭环 | ✅ 复用同一 messageId / 幂等键 |

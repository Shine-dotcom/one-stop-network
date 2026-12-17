# 综测计算框架

分数口径：当前审核通过记录按五项分别求和，再乘 20% / 55% / 9% / 8% / 8%，BigDecimal 最终保留四位小数。支持负数处罚。分项是否已为加权分必须由业务确认，不能重复加权。

## 4.1 触发与调度（异步队列）

所有计算经 `evaluation_calculation_task` 任务表 + RabbitMQ 队列（`evaluation-calculation-tasks`，DirectExchange `evaluation-calculation`，消息体 taskId）+ `calculationExecutor` 线程池（核心4/最大8）异步执行，申报高峰不阻塞页面。状态：QUEUED(待排队)/RUNNING(执行中)/SUCCESS(成功)/FAILED(失败)/BLOCKED(完整性校验阻断)，`GET /api/evaluation/calculation/tasks` 可查。

- 通道关闭（PERIOD_CLOSED 事件，手动关闭与到点自动关闭同一路径）：立即入队 FULL 全量计算，`scheduledAt=now+close-buffer-minutes`（默认 0 分钟，即关闭即算）。入队前完整性校验（`pendingCount` 统计 PENDING/IN_REVIEW/RETURNED 残留）：`evaluation.calculation.pending-policy=continue`（默认）照常计算（未审核不计分）；改为 `block` 时若仍有残留则任务置 BLOCKED 并发管理员通知催办。
- 每日凌晨 `nightly-cron`（默认 02:00，上海时区）扫描前一自然日审计变更学生，按 scope 分组入队 INCREMENTAL_PREVIEW：只更新本人分数，名次保持旧值，等统一计算刷新。
- STUDENT_CHANGED（复议/审核变更）→ RECONSIDERATION 局部重算。PERIOD_ARCHIVED 跳过。
- 管理员手动：`POST /recalculate` 异步入队（学年/班级/学生三粒度，FULL 或 INCREMENTAL_PREVIEW），必须 `confirmed=true` 二次确认，先调 `GET /recalculate/preview` 看影响人数与风险；记录操作人、原因、范围审计。

## 执行语义

`CalculationService.recalculate` 单次执行（重试由队列管理）：FULL 全量重排名次；INCREMENTAL_PREVIEW 只更新目标学生分数、名次保持旧值；RECONSIDERATION 更新目标学生并重排名次（竞赛排名天然只影响被跨越区间）、总分变化时写 `evaluation_score_revision` 对照（before/after 各分项、最近复核人）。

毕业冻结学生：快照条目保留并标 `participating=false`，五项与总分清零、classRank=0、不进排名 ZSet，名单可查“已冻结/不参评”；恢复后下次 FULL/手动重算自动纳入。SQL 的 head 指向当前完整代次，snapshot 保存独立结果；每次重建新代次，REQUIRES_NEW 事务内写全部分数、名次、完成日志并切换指针，失败回滚保留前一代。周期悲观锁与归档互斥。

锁与幂等：班级维度 Redis UUID token 锁（TTL 续期、Lua compare-delete、失锁中止、提交前复检）。锁被占用抛 `LockBusyException`：任务回 QUEUED 短延迟重排，不计失败次数；任务表非手动入队按 scope+type+students 去重。重建而非累加，Set 只做代次处理记录，Redis 丢失/重试不会重复计分。

失败处理：执行异常按指数退避重投（`retry-base-delay-ms`×2^(attempt-1)，默认30s 起），超过 `max-attempts=3` 置 FAILED + 管理员通知（SQL 待处理队列，`GET /notifications`），`POST /tasks/{id}/retry` 手动重试；已成功学生条目不回滚。RabbitMQ 不可达时任务保持未投递，`dispatch-scan-ms` 扫描器（默认20s）兜底重投，同时恢复 RUNNING 超30分钟的宕机残留任务。

缓存按代次隔离：Hash 保存学生、学年、五项、总分及 participating 标注；ZSet 学号为 member 仅含参评学生，读取校验分数并计算同分竞赛名次；完整标志最后写入，缺失/损坏/精度歧义回 SQL 重建。`spring.rabbitmq.listener.simple.missing-queues-fatal=false` 保证本地无 RabbitMQ 时应用正常启动。

配置：`evaluation.calculation.zone/nightly-cron(0 0 2 * * *)/close-buffer-minutes(0)/pending-policy(continue)/max-attempts(3)/retry-base-delay-ms(30000)/dispatch-scan-ms(20000)/lock-seconds(60)/archive-days(30)/queue`。

已知边界：任务队列为内存投递+SQL状态恢复，非持久 outbox（宕机窗口内已提交未投递由扫描器补偿）；退避无抖动；超大班一次内存批次未分页；通知无外部推送；跨 Redis/SQL 无 fencing 协议（数据库事务/行锁/乐观版本保证不发布部分结果）。

package com.example.one_stop_network.evaluation.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "evaluation_period", uniqueConstraints = @UniqueConstraint(name="uk_evaluation_period_scope", columnNames={"academic_year", "class_name"}))
public class EvaluationPeriod {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name="academic_year", nullable=false, length=32)
    private String academicYear;
    @Column(name="class_name", nullable=false, length=128)
    private String className;

    /** 学期口径：全学年 / 第一学期 / 第二学期。旧数据为空时按“全学年”展示。 */
    @Column(length=16)
    private String term;

    /** 预约开放时间；为空表示只能手动开启。 */
    private Instant openAt;
    /** 截止时间；关闭提醒与自动关闭均以此为准。 */
    private Instant closeAt;

    /** 兼容旧数据和旧查询：等价于 status == OPEN。 */
    private boolean enabled;
    private boolean archived;

    @Enumerated(EnumType.STRING)
    @Column(length=16)
    private PeriodStatus status;

    /** 实际开放时刻（手动提前开启时早于 openAt）。 */
    private Instant openedAt;
    /** 实际关闭时刻。 */
    private Instant closedAt;

    /** 截止前多少小时发送临期提醒；为空表示不提醒。 */
    private Integer reminderHours;
    /** 提醒已发送时间，用于幂等，避免重复推送。 */
    private Instant reminderSentAt;

    /**
     * 旧数据没有 status 字段。读取时按旧语义推导一次，服务层随后会在首次写入时落库。
     */
    @PostLoad
    void restoreLegacyStatus() {
        if (status != null) return;
        if (archived) {
            status = PeriodStatus.CLOSED;
            return;
        }
        if (enabled) {
            status = PeriodStatus.OPEN;
            return;
        }
        Instant now = Instant.now();
        boolean upcoming = openAt != null && now.isBefore(openAt) && (closeAt == null || now.isBefore(closeAt));
        status = upcoming ? PeriodStatus.NOT_OPENED : PeriodStatus.CLOSED;
    }

    /** 按截止时间判断当前是否仍可写；状态为 OPEN 但已过截止时间时也会被拦截。 */
    public boolean isAcceptingWrites(Instant now) {
        return !archived
                && status == PeriodStatus.OPEN
                && closeAt != null
                && now.isBefore(closeAt)
                && (openAt == null || !now.isBefore(openedAt != null ? openedAt : openAt));
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getAcademicYear() { return academicYear; }
    public void setAcademicYear(String academicYear) { this.academicYear = academicYear; }
    public String getClassName() { return className; }
    public void setClassName(String className) { this.className = className; }
    public String getTerm() { return term == null || term.isBlank() ? "全学年" : term; }
    public void setTerm(String term) { this.term = term; }
    public Instant getOpenAt() { return openAt; }
    public void setOpenAt(Instant openAt) { this.openAt = openAt; }
    public Instant getCloseAt() { return closeAt; }
    public void setCloseAt(Instant closeAt) { this.closeAt = closeAt; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public boolean isArchived() { return archived; }
    public void setArchived(boolean archived) { this.archived = archived; }
    public PeriodStatus getStatus() { return status; }
    public void setStatus(PeriodStatus status) {
        this.status = status;
        this.enabled = status == PeriodStatus.OPEN;
    }
    public Instant getOpenedAt() { return openedAt; }
    public void setOpenedAt(Instant openedAt) { this.openedAt = openedAt; }
    public Instant getClosedAt() { return closedAt; }
    public void setClosedAt(Instant closedAt) { this.closedAt = closedAt; }
    public Integer getReminderHours() { return reminderHours; }
    public void setReminderHours(Integer reminderHours) { this.reminderHours = reminderHours; }
    public Instant getReminderSentAt() { return reminderSentAt; }
    public void setReminderSentAt(Instant reminderSentAt) { this.reminderSentAt = reminderSentAt; }
}

package com.example.one_stop_network.workflow.service;

import com.example.one_stop_network.workflow.domain.WorkflowInstance;
import com.example.one_stop_network.workflow.domain.WorkflowStepRecord;
import com.example.one_stop_network.workflow.enums.WorkflowStatus;
import com.example.one_stop_network.workflow.enums.WorkflowStep;
import com.example.one_stop_network.workflow.repository.WorkflowInstanceRepository;
import com.example.one_stop_network.workflow.repository.WorkflowStepRecordRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * 工作流引擎（骨架，不填具体内容）。
 *
 * 步骤流转：
 * STEP_1_GPA_CALCULATION -> STEP_2_NOTIFY_AUDIT_OPEN
 *   -> STEP_3_MANUAL_DATA_CORRECTION（人工）
 *   -> STEP_4_MANUAL_DATA_UPLOAD（人工）-> 结束
 */
@Service
public class WorkflowEngine {

    private final WorkflowInstanceRepository instanceRepository;
    private final WorkflowStepRecordRepository stepRecordRepository;

    public WorkflowEngine(WorkflowInstanceRepository instanceRepository,
                          WorkflowStepRecordRepository stepRecordRepository) {
        this.instanceRepository = instanceRepository;
        this.stepRecordRepository = stepRecordRepository;
    }

    /** 创建新的工作流实例，从第 1 步开始。 */
    @Transactional
    public WorkflowInstance start(Long initiatorUserId) {
        WorkflowInstance instance = new WorkflowInstance();
        instance.setInitiatorUserId(initiatorUserId);
        instance.setCurrentStep(WorkflowStep.STEP_1_GPA_CALCULATION);
        instance.setStatus(WorkflowStatus.RUNNING);
        instance.setCreatedAt(Instant.now());
        instance.setUpdatedAt(Instant.now());
        return instanceRepository.save(instance);
    }

    /**
     * 推进到下一步。
     * TODO: 自动步骤（1、2）的具体执行逻辑待填。
     */
    @Transactional
    public WorkflowInstance advance(Long instanceId, Long operatorUserId) {
        WorkflowInstance instance = instanceRepository.findById(instanceId)
                .orElseThrow(() -> new IllegalArgumentException("工作流实例不存在: " + instanceId));

        WorkflowStep current = instance.getCurrentStep();
        recordStep(instanceId, current, operatorUserId, WorkflowStatus.COMPLETED);

        WorkflowStep next = current.next();
        if (next == null) {
            instance.setStatus(WorkflowStatus.COMPLETED);
        } else {
            instance.setCurrentStep(next);
            instance.setStatus(next == WorkflowStep.STEP_3_MANUAL_DATA_CORRECTION
                    || next == WorkflowStep.STEP_4_MANUAL_DATA_UPLOAD
                    ? WorkflowStatus.WAITING_MANUAL
                    : WorkflowStatus.RUNNING);
        }
        instance.setUpdatedAt(Instant.now());
        return instanceRepository.save(instance);
    }

    // ---------------- 各步骤骨架（不填具体内容） ----------------

    /** 步骤 1：计算平均绩点。TODO: 数据来源、绩点算法待填。 */
    public void calculateGpa(Long instanceId) {
        // TODO 待填
    }

    /** 步骤 2：提醒辅导员打开审核通道。TODO: 提醒渠道、内容模板待填。 */
    public void notifyCounselor(Long instanceId) {
        // TODO 待填
    }

    /** 步骤 3：审核提交结束后辅导员手动更改数据。TODO: 判定条件、可改数据范围待填。 */
    public void manualCorrection(Long instanceId, Long operatorUserId) {
        // TODO 待填
    }

    /** 步骤 4：辅导员手动上传更新工作流数据。TODO: 上传格式、校验规则待填。 */
    public void manualUpload(Long instanceId, Long operatorUserId) {
        // TODO 待填
    }

    /** 查询工作流实例。 */
    @Transactional(readOnly = true)
    public WorkflowInstance get(Long instanceId) {
        return instanceRepository.findById(instanceId)
                .orElseThrow(() -> new IllegalArgumentException("工作流实例不存在: " + instanceId));
    }

    /** 查询实例的全部步骤记录。 */
    public List<WorkflowStepRecord> getStepRecords(Long instanceId) {
        return stepRecordRepository.findByInstanceIdOrderByStartedAtAsc(instanceId);
    }

    private void recordStep(Long instanceId, WorkflowStep step, Long operatorUserId, WorkflowStatus status) {
        WorkflowStepRecord record = new WorkflowStepRecord();
        record.setInstanceId(instanceId);
        record.setStep(step);
        record.setStatus(status);
        record.setOperatorUserId(operatorUserId);
        record.setStartedAt(Instant.now());
        record.setFinishedAt(Instant.now());
        stepRecordRepository.save(record);
    }
}

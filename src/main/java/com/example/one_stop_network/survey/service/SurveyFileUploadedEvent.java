package com.example.one_stop_network.survey.service;

import com.example.one_stop_network.evaluation.material.WatermarkClient;

/**
 * 文件上传题附件上传完成事件：只携带内存中的原始字节、水印内容快照与任务令牌，
 * 由 {@link SurveyFileWatermarkListener} 在事务提交后异步处理。
 */
public record SurveyFileUploadedEvent(Long fileId, String token, byte[] original,
                                      WatermarkClient.Content content, WatermarkClient.Style style) {
}

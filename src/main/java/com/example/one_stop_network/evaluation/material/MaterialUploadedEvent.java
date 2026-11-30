package com.example.one_stop_network.evaluation.material;

/**
 * 材料上传完成事件：只携带内存中的原始字节、水印快照与任务令牌，
 * 由 {@link MaterialWatermarkListener} 在事务提交后异步处理。
 */
public record MaterialUploadedEvent(Long materialId, String token, byte[] original,
                                    WatermarkClient.Content content, WatermarkClient.Style style) {
}

package com.example.one_stop_network.evaluation.material;

/** 水印服务调用失败：区分“服务不可用”与“材料不合规”，供异步任务写入失败原因。 */
public class WatermarkException extends RuntimeException {
    private final int status;

    public WatermarkException(int status, String message) {
        super(message);
        this.status = status;
    }

    public int getStatus() {
        return status;
    }
}

package com.example.one_stop_network.evaluation.material;

/** 材料水印处理状态：上传后异步入队，只有 READY 才允许预览/下载。 */
public enum MaterialStatus {
    PROCESSING,
    READY,
    FAILED
}

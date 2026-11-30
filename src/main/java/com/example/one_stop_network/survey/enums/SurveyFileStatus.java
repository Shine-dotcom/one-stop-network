package com.example.one_stop_network.survey.enums;

/**
 * 文件上传题的证明材料状态。
 * 图片与 PDF 沿用综测材料的水印规则：上传后先入 PROCESSING，水印生成成功才可提交答卷；
 * 其它允许的文档类型（如 docx）无法叠加水印，入库即为 READY，仅按原文件留存。
 */
public enum SurveyFileStatus {
    PROCESSING,
    READY,
    FAILED
}

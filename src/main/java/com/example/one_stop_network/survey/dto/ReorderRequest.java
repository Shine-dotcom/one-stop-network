package com.example.one_stop_network.survey.dto;

import java.util.List;

/**
 * 拖拽排序 / 批量上移下移后的题目 ID 顺序（必须覆盖该问卷的全部题目）。
 * 服务端按数组下标重写 sortOrder，序号 1..n。
 */
public record ReorderRequest(List<Long> questionIds) {
}

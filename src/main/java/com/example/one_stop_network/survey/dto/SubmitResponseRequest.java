package com.example.one_stop_network.survey.dto;

import java.util.List;

/**
 * 提交答卷请求。
 * - studentNo：绑定学号的问卷必填，服务端校验一人一份；
 * - answers：与题目一一对应；发布前必填项校验通过后才能发布，提交时同样校验必填。
 */
public record SubmitResponseRequest(
        String studentNo,
        List<AnswerItem> answers) {

    public record AnswerItem(
            Long questionId,
            Integer optionIndex,
            List<Integer> optionIndexes,
            String textContent,
            Integer scoreValue,
            List<Long> fileIds) {
    }
}

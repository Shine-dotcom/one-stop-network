package com.example.one_stop_network.survey.dto;

/** 管理员撤回答卷：原因选填，未填时使用默认说明。 */
public record WithdrawResponseRequest(String reason) {
}

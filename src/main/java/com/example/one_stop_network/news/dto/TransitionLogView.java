package com.example.one_stop_network.news.dto;

import com.example.one_stop_network.news.entity.NewsTransitionLog;
import com.example.one_stop_network.news.enums.NewsStatus;
import com.example.one_stop_network.news.enums.TransitionAction;

import java.time.Instant;

/**
 * 流转审计视图：操作人、时间、结果、意见、版本号、修改前后快照。
 */
public record TransitionLogView(
        Long id,
        Long newsId,
        Integer version,
        TransitionAction action,
        String actionLabel,
        NewsStatus fromStatus,
        String fromStatusLabel,
        NewsStatus toStatus,
        String toStatusLabel,
        Long actorId,
        String actorName,
        String actorRole,
        String comment,
        String beforeTitle,
        String beforeContent,
        String afterTitle,
        String afterContent,
        Instant createdAt
) {
    public static TransitionLogView from(NewsTransitionLog l) {
        return new TransitionLogView(
                l.getId(),
                l.getNewsId(),
                l.getVersion(),
                l.getAction(),
                l.getAction().getLabel(),
                l.getFromStatus(),
                l.getFromStatus() == null ? null : l.getFromStatus().getLabel(),
                l.getToStatus(),
                l.getToStatus() == null ? null : l.getToStatus().getLabel(),
                l.getActorId(),
                l.getActorName(),
                l.getActorRole(),
                l.getComment(),
                l.getBeforeTitle(),
                l.getBeforeContent(),
                l.getAfterTitle(),
                l.getAfterContent(),
                l.getCreatedAt()
        );
    }
}

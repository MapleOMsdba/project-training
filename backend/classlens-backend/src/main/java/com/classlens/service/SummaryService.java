package com.classlens.service;

import com.classlens.common.TimeUtil;
import com.classlens.config.AppProperties;
import com.classlens.dto.Dtos;
import com.classlens.model.SessionRow;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Standalone/demo summary generator. Real Qwen vision calls are intentionally
 * disabled unless an operator integrates and validates the external service;
 * this mock never touches attendance and is only available in demo mode.
 */
@Service
public class SummaryService {

    private final SessionService sessionService;
    private final ObservationService observationService;
    private final AppProperties properties;
    private final Clock clock;

    public SummaryService(
            SessionService sessionService,
            ObservationService observationService,
            AppProperties properties,
            Clock clock
    ) {
        this.sessionService = sessionService;
        this.observationService = observationService;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public Dtos.SummaryResponse generateMock(long sessionId) {
        SessionRow session = sessionService.requireExists(sessionId);
        ObservationService.SummaryRecord existing = observationService.findSummary(sessionId);

        if (!"demo".equalsIgnoreCase(properties.getMode())) {
            return new Dtos.SummaryResponse(
                    sessionId,
                    existing == null ? null : existing.summary(),
                    existing == null ? null : existing.model(),
                    existing == null || existing.generatedAt() == null
                            ? null : TimeUtil.iso(existing.generatedAt(), session.zoneId())
            );
        }

        List<Dtos.Sample> samples = observationService.listSamples(session);
        if (samples.isEmpty()) {
            return new Dtos.SummaryResponse(
                    sessionId,
                    existing == null ? null : existing.summary(),
                    existing == null ? null : existing.model(),
                    existing == null || existing.generatedAt() == null
                            ? null : TimeUtil.iso(existing.generatedAt(), session.zoneId())
            );
        }

        int totalHeads = 0;
        int totalAssessable = 0;
        for (Dtos.Sample sample : samples) {
            totalHeads += sample.headsUp();
            totalAssessable += sample.assessable();
        }
        String rate = observationService.formatRate(totalHeads, totalAssessable);
        String activity = rate == null
                ? "当前没有可判定姿态的有效人次"
                : "整体抬头率为" + rate;
        String summary = "本课次共记录" + samples.size() + "个有效样本，" + activity + "。"
                + "以上为演示模式下的统计概述，不代表真实模型对课堂活动的理解。";
        Instant generatedAt = clock.instant();
        observationService.saveSummary(sessionId, summary, "mock", generatedAt);
        return new Dtos.SummaryResponse(
                sessionId,
                summary,
                "mock",
                TimeUtil.iso(generatedAt, session.zoneId())
        );
    }
}

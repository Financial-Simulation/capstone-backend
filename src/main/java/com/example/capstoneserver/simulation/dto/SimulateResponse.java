package com.example.capstoneserver.simulation.dto;

import com.example.capstoneserver.global.response.Warning;
import java.math.BigDecimal;
import java.util.List;

/** POST /api/simulate 응답. 금액은 원, 확률은 %. 구현 명세서 7.2. */
public record SimulateResponse(
        long seed,
        int paths,
        String modelVersion,
        String startMonth,
        String headline,
        Goal goal,
        Deterministic deterministic,
        List<Checkpoint> checkpoints,
        List<Band> bands,
        Risks risks,
        Causes causes,
        Tax tax,
        List<EventMarker> eventMarkers,
        List<Warning> warnings,
        Basis basis,
        RateScenarios rateScenarios
) {

    /**
     * 계산에 쓴 금리 (v1.8, 연 %). rateMonth: 한국은행 값의 기준 달, source: ECOS(자동 갱신으로 받은 값)·FILE(params.json, 키가 없거나 아직 못 받음).
     * generalRate는 입력에서 일반 적금 금리를 비웠을 때 쓰는 값.
     */
    public record Basis(String rateMonth, BigDecimal depositRate, BigDecimal baseRate, BigDecimal generalRate,
                        BigDecimal liquidRate, BigDecimal overdraftRate, String source) {}

    /**
     * 금리가 오른 미래 vs 내린 미래 (v1.8). 같은 2,000개 미래를 목표 시점까지 평균 예금 금리로 줄 세워
     * 낮은 3분의 1(low)과 높은 3분의 1(high)의 목표 달성 확률을 본다. 금리 경로가 꺼져 있으면 null.
     */
    public record RateScenarios(Scenario low, Scenario high, BigDecimal differencePp) {}

    public record Scenario(int paths, BigDecimal averageRate, BigDecimal probability) {}

    public record Goal(
            long targetAmount,
            String targetDate,
            int goalMonths,
            int hits,
            BigDecimal probability,
            BigDecimal probabilityError,
            Integer medianReachMonths,
            String medianReachDate,
            Integer reach70Months,
            String reach70Date
    ) {}

    public record Deterministic(long atGoal, long at120) {}

    public record Checkpoint(int afterMonths, long p5, long p10, long p50, long p90) {}

    public record Band(String month, long p5, long p10, long p50, long p90) {}

    public record Risks(Debt debt, PolicySaving policySaving) {}

    public record Debt(int count, BigDecimal probability, Integer medianFirstMonths, String medianFirstDate, long worstCaseAtGoal) {}

    /** 비대상이면 eligible=false이고 나머지는 null */
    public record PolicySaving(boolean eligible, Integer earlyTerminationCount, BigDecimal earlyTerminationProbability, Long expectedSubsidy) {}

    public record Causes(
            CauseCounts counts,
            BigDecimal unemployment,
            BigDecimal prolongedUnemployment,
            BigDecimal emergencyExpense,
            BigDecimal chronicDeficit
    ) {}

    public record CauseCounts(int unemployment, int prolongedUnemployment, int emergencyExpense, int chronicDeficit) {}

    public record EventMarker(String name, String month) {}

    /**
     * 세금 (목표 시점까지 2,000개 미래의 평균, 원).
     * refund는 청약·연금저축·월세가 없을 때와 비교해 돌려받는 세금, netBenefit = refundTotal − interestTax − clawback − pensionTax.
     * 해지 확률은 그 상품이 없으면 null.
     */
    public record Tax(long refundTotal, long refundPerYear, long interestTax, long clawback, long pensionTax, long netBenefit,
                      BigDecimal housingBreakProbability, BigDecimal pensionBreakProbability, Allocation allocation) {}
}

package com.example.capstoneserver.market;

import com.example.capstoneserver.simulation.ParamsRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * 금리 자동 갱신: 한국은행 ECOS에서 통장·일반 적금·마이너스·대출 기본 금리를 받아
 * 엔진 값(ParamsRepository)과 비운 칸 기본값(RateDefaults)에 덮어쓴다. params.json 파일은 건드리지 않는다.
 * - ECOS 키(app.market.ecos-api-key)가 없으면 아무것도 하지 않는다 → params.json·코드 기본값 그대로 (테스트·CI도 이 상태)
 * - 서버가 켜지고 3초 뒤 한 번, 그 뒤 매일 app.market.refresh-cron에 받는다
 * - 항목 하나가 실패하면 그 항목만 마지막 값을 그대로 둔다. 받은 값은 메모리에만 두므로 서버를 다시 켜면 처음 받을 때까지 params.json 값이다
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MarketRateService {

    private final RateSource source;
    private final ParamsRepository paramsRepository;

    private MarketRates current = MarketRates.empty();
    /** 마지막 갱신에서 받은 항목 수 (this로 잠금) */
    private int lastReceived;

    /** '지금 갱신' 버튼 (v1.8 데모): 누구나 부를 수 있어 1분에 한 번만 실제로 받는다 (this로 잠금) */
    static final Duration MANUAL_INTERVAL = Duration.ofMinutes(1);
    private Instant lastManual;
    private Clock clock = Clock.systemUTC();

    /** POST /api/market/refresh 응답. enabled: ECOS 키가 있는지, refreshed: 이번에 실제로 받았는지, asOf: 지금 쓰는 값의 기준 달 */
    public record RefreshResult(boolean enabled, boolean refreshed, String asOf, String message) {}

    @Scheduled(initialDelay = 3, timeUnit = TimeUnit.SECONDS)
    public void refreshOnStartup() {
        if (!source.enabled()) {
            log.info("금리 자동 갱신 꺼짐: ECOS 키가 없어 params.json·코드 기본값을 씀");
            return;
        }
        refresh();
    }

    @Scheduled(cron = "${app.market.refresh-cron:0 0 7 * * *}", zone = "Asia/Seoul")
    public void refreshDaily() {
        refresh();
    }

    /** 받아서 덮어쓴다. 키가 없으면 아무것도 하지 않는다 */
    public synchronized MarketRates refresh() {
        if (!source.enabled()) return current;

        MarketRates next = current;
        int received = 0;
        for (EcosSeries series : EcosSeries.values()) {
            try {
                Optional<MarketRates.Rate> rate = source.latest(series);
                if (rate.isPresent()) {
                    next = next.with(series, rate.get());
                    received++;
                } else {
                    log.warn("금리 갱신: {} 최근 6개월 값이 없어 마지막 값을 씀", series.getLabel());
                }
            } catch (RuntimeException e) {
                log.warn("금리 갱신 실패: {} ({}). 마지막 값을 씀", series.getLabel(), e.getMessage());
            }
        }
        if (next.base() != null) {   // v1.8 금리 경로: 기준금리가 마지막으로 움직인 방향 (못 받으면 지난번 값 · params.json 값)
            try {
                Optional<Integer> move = source.lastMove(EcosSeries.BASE_RATE);
                if (move.isPresent()) next = next.withBaseDirection(move.get());
            } catch (RuntimeException e) {
                log.warn("금리 갱신 실패: 기준금리 움직임 방향 ({}). 마지막 값을 씀", e.getMessage());
            }
        }
        apply(next);
        lastReceived = received;
        log.info("금리 갱신: {}/{}개 받음. 통장 {}·적금 {}·마이너스 {}·주담대 {}·신용 {}·전세 {}·기준금리 {}·예금 {}",
                received, EcosSeries.values().length, show(next.liquid()), show(next.generalSaving()),
                show(next.overdraft()), show(next.mortgage()), show(next.credit()), show(next.jeonse()),
                show(next.base()), show(next.deposit()));
        return next;
    }

    /**
     * '지금 갱신': 한국은행에서 바로 다시 받는다. 키가 없거나 1분 안에 이미 눌렀으면 받지 않고 지금 상태만 알려 준다.
     * 받은 뒤 들어온 계산 요청부터 새 금리가 쓰인다 (이미 보여 준 결과는 다시 계산해야 바뀐다).
     */
    public synchronized RefreshResult refreshNow() {
        if (!source.enabled()) {
            return new RefreshResult(false, false, asOf(current), "자동 갱신이 꺼져 있어요 (한국은행 ECOS 키가 없음). 기본값으로 계산해요");
        }
        Instant now = clock.instant();
        if (lastManual != null && Duration.between(lastManual, now).compareTo(MANUAL_INTERVAL) < 0) {
            return new RefreshResult(true, false, asOf(current), "방금 갱신했어요. 1분 뒤에 다시 눌러 주세요");
        }
        lastManual = now;
        String before = asOf(current);
        MarketRates after = refresh();
        String month = asOf(after);
        if (lastReceived == 0) {
            return new RefreshResult(true, false, month, "한국은행에서 값을 받지 못했어요. 지난번 값으로 계산해요");
        }
        String label = month == null ? "" : month.substring(0, 4) + "년 " + Integer.parseInt(month.substring(5)) + "월";
        String message = month != null && month.equals(before)
                ? "이미 한국은행 최신 값(" + label + ")이에요"
                : "한국은행 " + label + " 금리로 바꿨어요";
        return new RefreshResult(true, true, month, message);
    }

    /** 테스트에서 시계를 바꾼다 */
    synchronized void setClock(Clock clock) {
        this.clock = clock;
    }

    /** 받은 값 가운데 가장 최근 기준 달 */
    private static String asOf(MarketRates m) {
        return MarketRates.latestMonth(m.liquid(), m.generalSaving(), m.overdraft(), m.mortgage(), m.credit(), m.jeonse(),
                m.base(), m.deposit());
    }

    /** 지금 쓰는 값 */
    public synchronized MarketRates current() {
        return current;
    }

    private void apply(MarketRates rates) {
        current = rates;
        paramsRepository.applyMarketRates(rates);
        RateDefaults.apply(rates);
    }

    private static String show(MarketRates.Rate r) {
        return r == null ? "-" : r.value().toPlainString() + "%(" + r.month() + ")";
    }
}

package com.example.capstoneserver.simulation.engine;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.capstoneserver.input.dto.RepaymentType;
import com.example.capstoneserver.input.dto.SimulationInput.EmploymentType;
import com.example.capstoneserver.loan.LoanCalculator;
import com.example.capstoneserver.simulation.ParamsRepository;
import com.example.capstoneserver.simulation.engine.EngineResult.Flag;
import com.example.capstoneserver.simulation.engine.EngineResult.TaxItem;
import com.example.capstoneserver.simulation.engine.NoiseSource.PathNoise;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 구현 명세서 8.1, 8.2: 파이썬 기준 구현의 난수를 그대로 넣어 결과가 같은지 본다.
 * 통과 기준: saved·det·match·세금 상대오차 1e-9 이하, 플래그·첫 해지 시점 완전 일치.
 * golden.json (v1.8): 21개 프로필 = v1.6 12개 + 세금 모듈 4개 + 현실 반영 5개 (회사 규모, 월세 계약, 금리 경로, 연도별 국민연금 요율).
 *   계산에 쓴 엔진 값(params)이 파일 안에 있다 (회사 규모·월세·물가 연동 계수는 모든 분기를 검사하려고 넣은 대조용 값).
 *   달마다 예금 금리 경로(rate)도 비교한다.
 * golden_v17.json: v1.8 기능을 모두 끄면 v1.7 결과가 그대로 나오는지.
 * 정답 파일은 기준 저장소 engine/의 같은 이름 파일을 복사한 것.
 */
class EngineGoldenTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final double TOLERANCE = 1e-9;
    private static final Map<String, Flag> FLAG_KEYS = Map.ofEntries(
            Map.entry("unemp", Flag.UNEMP), Map.entry("overdraft", Flag.OVERDRAFT),
            Map.entry("brk1_sp", Flag.BRK1_SP), Map.entry("brk1_gen", Flag.BRK1_GEN),
            Map.entry("brkG", Flag.BRK_G), Map.entry("mature1", Flag.MATURE1),
            Map.entry("limit", Flag.LIMIT), Map.entry("rejoin", Flag.REJOIN),
            Map.entry("c1_sp", Flag.C1_SP), Map.entry("c1_unemp", Flag.C1_UNEMP),
            Map.entry("c1_shock", Flag.C1_SHOCK), Map.entry("c1_deficit", Flag.C1_DEFICIT),
            Map.entry("brkH", Flag.BRK_H), Map.entry("brkPen", Flag.BRK_PEN));
    private static final Map<String, TaxItem> TAX_KEYS = Map.of(
            "refund", TaxItem.REFUND, "interest_tax", TaxItem.INTEREST_TAX,
            "clawback", TaxItem.CLAWBACK, "pension_tax", TaxItem.PENSION_TAX);

    private static JsonNode golden;
    private static JsonNode goldenV17;
    private static EngineParams params;
    private final SimulationEngine engine = new SimulationEngine(new LoanCalculator());

    @BeforeAll
    static void load() throws IOException {
        try (InputStream in = new ClassPathResource("golden/golden.json").getInputStream()) {
            golden = MAPPER.readTree(in);
        }
        try (InputStream in = new ClassPathResource("golden/golden_v17.json").getInputStream()) {
            goldenV17 = MAPPER.readTree(in);
        }
        params = new ParamsRepository(MAPPER).getEngineParams();
    }

    @Test
    void 파이썬_기준_구현과_21개_프로필이_모두_일치한다() {
        EngineParams base = params.withStats(MAPPER.treeToValue(golden.get("params"), EngineParams.Stats.class));
        assertThat(base.stats().ratesOn() && base.stats().firmOn() && base.stats().netOn() && base.stats().rentOn()).isTrue();
        compare(golden, base, 21);
    }

    @Test
    void 현실_반영을_모두_끄면_v17_정답과_같다() {
        EngineParams.Stats s = params.stats();
        EngineParams off = params.withStats(new EngineParams.Stats(s.inflation(), s.wage(), s.unemp(), s.ui(), s.spend(), s.shock(),
                s.overdraft(), s.liquid()));
        compare(goldenV17, off, 16);
    }

    private void compare(JsonNode golden, EngineParams params, int cases) {
        int n = golden.get("N").asInt();
        int t = golden.get("T").asInt();
        NoiseSource noise = fileNoise(golden.get("noise"));
        double worst = 0;

        assertThat(golden.get("cases").size()).isEqualTo(cases);
        for (JsonNode c : golden.get("cases")) {
            String name = c.get("name").asString();
            EngineProfile pr = profile(c.get("pr"));
            JsonNode opt = c.get("opt");
            double buffer = opt.has("bufferFirst") ? opt.get("bufferFirst").asDouble() : 0;
            EngineParams p = opt.has("rejoin") && !opt.get("rejoin").asBoolean() ? params.withoutRejoin() : params;

            EngineResult r = engine.simulate(pr, p, noise, n, t, buffer, true);
            EngineResult d = engine.simulate(pr, p, NoiseSource.zero(), 1, t, buffer, true);

            for (int path = 0; path < n; path++) {
                for (int m = 0; m <= t; m++) {
                    worst = Math.max(worst, relErr(r.at(path, m), c.get("saved").get(path).get(m).asDouble(), name));
                }
                worst = Math.max(worst, relErr(r.matchPaid()[path], c.get("match").get(path).asDouble(), name));
                for (Map.Entry<String, TaxItem> item : TAX_KEYS.entrySet()) {
                    worst = Math.max(worst, relErr(r.tax()[item.getValue().ordinal()][path],
                            c.get("tax").get(item.getKey()).get(path).asDouble(), name + " " + item.getKey()));
                }
                assertThat(r.firstBrk()[path]).as("%s 경로 %d 첫 해지", name, path).isEqualTo(c.get("firstBrk").get(path).asInt());
                for (Map.Entry<String, Flag> flag : FLAG_KEYS.entrySet()) {
                    assertThat((int) r.flags()[flag.getValue().ordinal()][path])
                            .as("%s 경로 %d 플래그 %s", name, path, flag.getKey())
                            .isEqualTo(c.get("flags").get(flag.getKey()).get(path).asInt());
                }
            }
            for (int m = 0; m <= t; m++) {
                worst = Math.max(worst, relErr(d.at(0, m), c.get("det").get(m).asDouble(), name));
            }
            JsonNode rate = c.get("rate");
            if (rate != null && !rate.isNull()) {
                for (int path = 0; path < n; path++) {
                    for (int m = 0; m < t; m++) {
                        assertThat(Math.abs(r.rateAt(path, m) - rate.get(path).get(m).asDouble()))
                                .as("%s 경로 %d 달 %d 금리", name, path, m).isLessThanOrEqualTo(1e-12);
                    }
                }
            }
        }
        System.out.println("엔진 정답 대조 최대 상대오차: " + worst);
    }

    @Test
    void sfc32_난수가_명세서_확인값과_같다() {
        NoiseSource noise = NoiseSource.sfc32(20261007, 2000);
        PathNoise p0 = noise.noise(0, 120);
        PathNoise p1000 = noise.noise(1000, 120);

        assertThat(p0.z1()[0]).isEqualTo(-0.57882532845290124);
        assertThat(p0.z1()[1]).isEqualTo(1.1554114528094823);
        assertThat(p0.z1()[2]).isEqualTo(0.37425810223580386);
        assertThat(p1000.z1()[0]).isEqualTo(0.57882532845290124);
        assertThat(p1000.z1()[1]).isEqualTo(-1.1554114528094823);
        assertThat(p0.z2()[0]).isEqualTo(0.44112529436245818);
        assertThat(p0.uOnset()[0]).isEqualTo(0.56416278285905719);
        assertThat(p0.uOnset()[1]).isEqualTo(0.048801576253026724);
        assertThat(p0.uAmt()[119]).isEqualTo(0.43579852511174977);
        assertThat(p1000.uOnset()[0]).isEqualTo(0.51368772634305060);
        assertThat(noise.noise(0, 36).z2()[0]).isEqualTo(-0.59076490877080257);
        // v1.8 금리 난수 (engine.js randomNoise와 같은 값)
        assertThat(p0.z3()[0]).isEqualTo(0.23143408754096378);
        assertThat(p0.z3()[1]).isEqualTo(-1.2761487179372069);
        assertThat(p1000.z3()[0]).isEqualTo(-0.23143408754096378);
        assertThat(p0.uRate()[0]).isEqualTo(0.22051175497472286);
        assertThat(p0.uRate()[119]).isEqualTo(0.867929813452065);
        assertThat(p0.uRsz()[0]).isEqualTo(0.8164138020947576);
    }

    private static double relErr(double actual, double expected, String name) {
        double err = Math.abs(actual - expected) / Math.max(1, Math.abs(expected));
        assertThat(err).as("%s: %s vs %s", name, actual, expected).isLessThanOrEqualTo(TOLERANCE);
        return err;
    }

    private static NoiseSource fileNoise(JsonNode noise) {
        return (p, t) -> new PathNoise(row(noise, "z1", p), row(noise, "z2", p), row(noise, "u_onset", p),
                row(noise, "u_dur", p), row(noise, "u_invol", p), row(noise, "u_shock", p), row(noise, "u_amt", p),
                rowOr(noise, "z3", p, t, 0), rowOr(noise, "u_rate", p, t, 0.5), rowOr(noise, "u_rsz", p, t, 1));
    }

    /** v1.7 정답 파일에는 금리 난수가 없다 (금리 경로를 끄고 비교하므로 값은 쓰이지 않음) */
    private static double[] rowOr(JsonNode noise, String key, int p, int t, double fill) {
        if (noise.has(key)) return row(noise, key, p);
        double[] out = new double[t];
        java.util.Arrays.fill(out, fill);
        return out;
    }

    private static double[] row(JsonNode noise, String key, int p) {
        JsonNode values = noise.get(key).get(p);
        double[] out = new double[values.size()];
        for (int i = 0; i < out.length; i++) out[i] = values.get(i).asDouble();
        return out;
    }

    private static EngineProfile profile(JsonNode pr) {
        List<EngineLoan> loans = new ArrayList<>();
        if (pr.has("loans")) {
            for (JsonNode l : pr.get("loans")) {
                loans.add(new EngineLoan(l.get("balance").asDouble(), l.get("rate").asDouble(), l.get("months").asInt(),
                        method(l.has("method") ? l.get("method").asString() : "annuity")));
            }
        }
        List<EngineEvent> events = new ArrayList<>();
        if (pr.has("events")) {
            for (JsonNode e : pr.get("events")) {
                int t = e.get("t").asInt();
                events.add(switch (e.get("kind").asString()) {
                    case "lump" -> EngineEvent.lump(t, e.get("amount").asDouble());
                    case "spend" -> EngineEvent.spend(t, e.get("delta").asDouble());
                    case "income" -> EngineEvent.income(t, e.get("pct").asDouble(), e.get("gap").asInt());
                    case "move" -> EngineEvent.move(t, e.get("deposit").asDouble(), e.get("delta").asDouble(), e.get("cost").asDouble());
                    default -> throw new IllegalStateException();
                });
            }
        }
        return new EngineProfile(
                pr.get("age").asDouble(),
                pr.get("exp_years").asDouble(),
                pr.get("employment").asString().equals("계약") ? EmploymentType.CONTRACT : EmploymentType.REGULAR,
                pr.get("net_income").asDouble(),
                pr.get("fixed").asDouble(),
                pr.get("variable").asDouble(),
                pr.get("cash0").asDouble(),
                pr.has("invest0") ? pr.get("invest0").asDouble() : 0,
                pr.get("save").asDouble(),
                pr.has("invest_monthly") ? pr.get("invest_monthly").asDouble() : 0,
                pr.has("general_rate") ? pr.get("general_rate").asDouble() : null,
                pr.has("thr") ? pr.get("thr").asDouble() : 50,
                loans,
                events,
                pr.has("gross_y") ? pr.get("gross_y").asDouble() : null,
                pr.has("rent") ? pr.get("rent").asDouble() : 0,
                !pr.has("homeless") || pr.get("homeless").asBoolean(),
                pr.has("start_month") ? pr.get("start_month").asInt() : 1,
                pr.has("policy_m") ? pr.get("policy_m").asDouble() : null,
                pr.has("housing_m") ? pr.get("housing_m").asDouble() : 0,
                pr.has("pension_m") ? pr.get("pension_m").asDouble() : 0,
                pr.has("firm_size") ? pr.get("firm_size").asString() : null,
                pr.has("start_year") ? pr.get("start_year").asInt() : null,
                pr.has("rent_left_m") ? pr.get("rent_left_m").asInt() : null);
    }

    private static RepaymentType method(String method) {
        return switch (method) {
            case "annuity" -> RepaymentType.EQUAL_PAYMENT;
            case "equal_principal" -> RepaymentType.EQUAL_PRINCIPAL;
            case "bullet" -> RepaymentType.BULLET;
            case "interest_only" -> RepaymentType.INTEREST_ONLY;
            default -> throw new IllegalStateException(method);
        };
    }
}

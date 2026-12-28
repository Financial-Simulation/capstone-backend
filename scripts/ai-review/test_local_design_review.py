import unittest

from design_context import Section
from local_design_review import check_finding, code_evidence, parse_findings


SERVICE = "src/main/java/example/SimulationService.java"
CLAIM = "Story DTO의 @Valid 누락 때문에 필수 입력값을 검사하지 않습니다."
DETAILS = "서비스에서 checkRequired 호출이 확인되지 않았습니다."


class CrossCheckTest(unittest.TestCase):
    def test_current_call_contradicts_missing_validation_claim(self):
        finding = {"claim": CLAIM, "details": DETAILS}
        code = [Section(SERVICE, "", 53, 53, "        inputValidationService.checkRequired(input);")]
        verdict, quote, location = check_finding(finding, code, [], lambda _: self.fail("unneeded model call"))
        self.assertEqual((verdict, quote, location), (
            "CONTRADICTED", "inputValidationService.checkRequired(input);", (SERVICE, 53),
        ))

    def test_old_design_and_another_method_do_not_clear_a_valid_finding(self):
        finding = {"claim": CLAIM, "details": DETAILS, "path": SERVICE, "line": 5}
        current = "\n".join([
            "class SimulationService {",
            "    public void simulate(SimulationInput input) {",
            "        inputValidationService.checkRequired(input);",
            "    }",
            "    public Story story(SimulationInput input) {",
            "        return analyzer.story(input);",
            "    }",
            "}",
        ])
        code = code_evidence(lambda *args: current, "head", {SERVICE}, finding)
        records = [Section("docs/architecture/review-context.md", "", 25, 25, DETAILS)]
        self.assertNotIn("checkRequired", code[0].text)
        self.assertEqual(check_finding(finding, code, records, lambda _: "L 99"), ("UNCERTAIN", "", None))

    def test_tie_breaker_in_same_sort_contradicts_missing_tie_breaker(self):
        finding = {"claim": "comparingDouble 정렬에 동점 기준이 없습니다.", "details": ""}
        text = ".sorted(Comparator.<Integer>comparingDouble(p -> value(p)).thenComparingInt(p -> p))"
        code = [Section("src/main/java/example/StoryAnalyzer.java", "", 40, 40, text)]
        self.assertEqual(check_finding(finding, code, [], lambda _: "U")[0], "CONTRADICTED")

    def test_model_can_surface_real_code_without_deciding_the_finding(self):
        finding = {"claim": "NoiseSource에 상태가 공유됩니다.", "details": ""}
        code = [Section(SERVICE, "", 41, 41, "NoiseSource noise = NoiseSource.sfc32(seed, n);")]
        self.assertEqual(check_finding(finding, code, [], lambda _: "L 1"),
                         ("UNCERTAIN", code[0].text, (SERVICE, 41)))

    def test_parse_existing_review_format(self):
        review = f"### 지적 사항\n**[높음] `{SERVICE}:53`** {CLAIM}\n- 이유: {DETAILS}"
        self.assertEqual(parse_findings(review), [{"path": SERVICE, "line": 53,
                                                  "claim": CLAIM, "details": f"- 이유: {DETAILS}"}])
        self.assertEqual(parse_findings("### 지적 사항\n특별한 문제를 찾지 못했습니다."), [])


if __name__ == "__main__":
    unittest.main()

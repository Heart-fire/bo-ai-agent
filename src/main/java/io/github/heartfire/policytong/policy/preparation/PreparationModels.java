package io.github.heartfire.policytong.policy.preparation;

import io.github.heartfire.policytong.policy.retrieval.PolicyEvidenceService.Evidence;

import java.time.LocalDate;
import java.util.List;

/** 清单输入和快照；不接收模型生成的写库指令。 */
public final class PreparationModels {
    private PreparationModels() { }

    public record Request(String matter, String region, String asOf, String applicant) {
        public Request {
            matter = required(matter, "办理事项", 200);
            region = required(region, "办理地区", 100);
            applicant = required(applicant, "申请人情况", 2000);
            try { LocalDate.parse(asOf); }
            catch (RuntimeException e) { throw new IllegalArgumentException("办理日期格式应为yyyy-MM-dd"); }
        }
        public String query() {
            return "事项：" + matter + "；地区：" + region + "；办理日期：" + asOf + "；申请人：" + applicant;
        }
    }
    public record Item(String name, String requirement, String condition, String evidenceId, String quote) { }
    public record Proposal(String title, List<Item> items, List<String> questions, List<String> warnings) { }
    public record Snapshot(Request request, Proposal proposal, List<Evidence> evidence) { }
    public record Generate(Request input, String model) { }
    public record Confirm(String operationKey, String payloadHash, boolean acknowledgeUncertainty) { }
    public record Progress(int revision, int itemIndex, boolean prepared) { }

    public static String required(String value, String label, int maximum) {
        if (value == null || value.isBlank() || value.length() > maximum)
            throw new IllegalArgumentException(label + "不能为空且不能超过" + maximum + "字符");
        return value.strip();
    }
}

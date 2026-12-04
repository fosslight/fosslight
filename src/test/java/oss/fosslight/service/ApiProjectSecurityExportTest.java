package oss.fosslight.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import oss.fosslight.api.dto.SecurityExportItemDto;
import oss.fosslight.domain.OssComponents;
import oss.fosslight.domain.Project;
import oss.fosslight.service.impl.ApiProjectServiceImpl;
import oss.fosslight.service.impl.ProjectServiceImpl;

class ApiProjectSecurityExportTest {
    private final ApiProjectServiceImpl apiService = new ApiProjectServiceImpl();
    private final ProjectService projectService = mock(ProjectServiceImpl.class);
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(apiService, "projectService", projectService);
        when(projectService.filterMaxScoreWithoutVersion(anyList())).thenCallRealMethod();
    }

    @ParameterizedTest
    @ValueSource(strings = {"all", "needToResolve", "fullDiscovered"})
    void exportsOneMaximumScoreRowPerVersionlessOssInEachTab(String tabName) {
        OssComponents lower = item("xstream", "", "7.5", "CVE-2016-3674");
        OssComponents maximum = item("xstream", "", "9.9", "CVE-2017-7957");
        OssComponents versioned = item("xstream", "1.0", "8.0", "CVE-1");
        OssComponents anotherCve = item("xstream", "1.0", "9.0", "CVE-2");
        OssComponents anotherOss = item("other", "", "7.0", "CVE-3");
        List<OssComponents> items = Arrays.asList(lower, maximum, versioned, anotherCve, anotherOss);
        stubSecurityData(items, items);

        JsonNode result = objectMapper.valueToTree(apiService.getPrjSecurityExportJson("6043", tabName));

        assertThat(result.get("securityStatus").asText()).isEqualTo("VULNERABLE");
        for (String key : Arrays.asList("needToResolve", "fullDiscovered")) {
            if (!"all".equals(tabName) && !key.equals(tabName)) {
                assertThat(result.has(key)).isFalse();
                continue;
            }
            JsonNode rows = result.get(key);
            assertThat(rows.size()).isEqualTo(4);
            assertThat(rows.get(0).get("ossName").asText()).isEqualTo("xstream");
            assertThat(rows.get(0).get("score").asText()).isEqualTo("9.9");
            assertThat(rows.get(0).get("vulnerabilityId").asText()).isEmpty();
            assertThat(rows.get(0).get("vulnerabilityLink").asText())
                    .isEqualTo(maximum.getVulnerabilityLink());
            assertThat(rows.get(0).get("gridId").asText()).isEqualTo(maximum.getGridId());
            assertThat(rows.get(1)).isEqualTo(objectMapper.valueToTree(SecurityExportItemDto.from(versioned)));
            assertThat(rows.get(2)).isEqualTo(objectMapper.valueToTree(SecurityExportItemDto.from(anotherCve)));
            assertThat(rows.get(3).get("ossName").asText()).isEqualTo("other");
        }
        assertThat(items).containsExactly(lower, maximum, versioned, anotherCve, anotherOss);
        assertThat(maximum.getCveId()).isEqualTo("CVE-2017-7957");
    }

    @ParameterizedTest
    @NullAndEmptySource
    void clearsOnlyVersionlessDetailFieldsWithoutMutatingSource(String version) {
        OssComponents source = item("xstream", version, "9.9", "CVE-1");
        source.setPublDate("2026-01-01");
        source.setModiDate("2026-02-01");
        source.setVulnSummary("summary");
        source.setOfficialPatchLink("official-patch");
        source.setSecurityPatchLink("internal-patch");
        source.setCpeName("cpe");
        source.setVerStartEndRange("range");
        source.setSecurityComments("comment");
        JsonNode original = objectMapper.valueToTree(source);

        JsonNode result = objectMapper.valueToTree(SecurityExportItemDto.from(source));

        for (String field : Arrays.asList("ossVersion", "vulnerabilityId", "publDate",
                "vulnerabilityResolution", "officialPatchLink", "securityPatchLink", "cpeName",
                "verStartEndRange")) {
            assertThat(result.get(field).asText()).as(field).isEmpty();
        }
        assertThat(result.get("score").asText()).isEqualTo("9.9");
        assertThat(result.get("modiDate").asText()).isEqualTo("2026-02-01");
        assertThat(result.get("vulnSummary").asText()).isEqualTo("summary");
        assertThat(result.get("securityComments").asText()).isEqualTo("comment");
        JsonNode sourceAfterConversion = objectMapper.valueToTree(source);
        assertThat(sourceAfterConversion).isEqualTo(original);

        source.setOssVersion("1.0");
        SecurityExportItemDto versioned = SecurityExportItemDto.from(source);
        assertThat(versioned.getVulnerabilityId()).isEqualTo("CVE-1");
        assertThat(versioned.getPublDate()).isEqualTo("2026-01-01");
        assertThat(versioned.getVulnerabilityResolution()).isEqualTo("Unresolved");
        assertThat(versioned.getOfficialPatchLink()).isEqualTo("official-patch");
        assertThat(versioned.getSecurityPatchLink()).isEqualTo("internal-patch");
        assertThat(versioned.getCpeName()).isEqualTo("cpe");
        assertThat(versioned.getVerStartEndRange()).isEqualTo("range");
    }

    @Test
    void calculatesStatusFromOriginalRowsRatherThanSelectedMaximum() {
        OssComponents unresolved = item("xstream", "", "7.5", "CVE-1");
        OssComponents fixedMaximum = item("xstream", "", "9.9", "CVE-2");
        fixedMaximum.setVulnerabilityResolution("Fixed");
        List<OssComponents> items = Arrays.asList(unresolved, fixedMaximum);
        stubSecurityData(items, items);

        assertThat(apiService.getPrjSecurityExportJson("6043", "all").get("securityStatus"))
                .isEqualTo("VULNERABLE");

        unresolved.setVulnerabilityResolution("Fixed");
        assertThat(apiService.getPrjSecurityExportJson("6043", "all").get("securityStatus"))
                .isEqualTo("MODERATED");
        assertThat(fixedMaximum.getVulnerabilityResolution()).isEqualTo("Fixed");
    }

    @Test
    void preservesEmptyListsAndLowScoreOnlyStatus() {
        stubSecurityData(Collections.emptyList(), Collections.emptyList());
        Map<String, Object> empty = apiService.getPrjSecurityExportJson("6043", "all");
        assertThat(empty.get("securityStatus")).isEqualTo("SAFE");
        assertThat(empty.get("needToResolve")).isEqualTo(Collections.emptyList());
        assertThat(empty.get("fullDiscovered")).isEqualTo(Collections.emptyList());

        stubSecurityData(Collections.emptyList(),
                Collections.singletonList(item("xstream", "", "3.0", "CVE-1")));
        assertThat(apiService.getPrjSecurityExportJson("6043", "all").get("securityStatus"))
                .isEqualTo("MODERATED");
    }

    @Test
    void handlesNullVersionsAndNonNumericScoresUsingUiFilter() {
        List<OssComponents> items = Arrays.asList(
                item("xstream", null, "?", "CVE-1"),
                item("xstream", "", "7.5", "CVE-2"),
                item("other", "", "?", "CVE-3"),
                item("other", "", "", "CVE-4"));
        stubSecurityData(Collections.emptyList(), items);

        JsonNode result = objectMapper.valueToTree(apiService.getPrjSecurityExportJson("6043", "fullDiscovered"));
        JsonNode rows = result.get("fullDiscovered");
        assertThat(rows.size()).isEqualTo(2);
        assertThat(rows.get(0).get("score").asText()).isEqualTo("7.5");
        assertThat(rows.get(1).get("score").asText()).isEqualTo("?");
    }

    private void stubSecurityData(List<OssComponents> needToResolve, List<OssComponents> fullDiscovered) {
        when(projectService.getSecurityGridList(any(Project.class)))
                .thenReturn(Map.of("totalList", needToResolve, "fullDiscoveredList", fullDiscovered));
    }

    private OssComponents item(String name, String version, String score, String cveId) {
        OssComponents item = new OssComponents();
        item.setOssName(name);
        item.setOssVersion(version);
        item.setCvssScore(score);
        item.setCveId(cveId);
        item.setGridId("jqg_sec_6043_" + cveId);
        item.setVulnerabilityResolution("Unresolved");
        item.setVulnerabilityLink("https://example.test/vulnerability/vulnpopup?ossName="
                + name + "&ossVersion=" + (version == null ? "" : version));
        return item;
    }
}

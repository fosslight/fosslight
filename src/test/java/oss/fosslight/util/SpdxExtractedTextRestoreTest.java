/*
 * Copyright (c) 2026 LG Electronics Inc.
 * SPDX-License-Identifier: AGPL-3.0-only
 */
package oss.fosslight.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

class SpdxExtractedTextRestoreTest {

	@TempDir
	Path tempDir;

	private static final String LICENSE_ID = "LicenseRef-LongTextLicense";
	private static final String FULL_TEXT = "very long original license text ... ".repeat(1200);

	@Test
	void restoresTruncatedExtractedTextInJson() throws Exception {
		String truncated = FULL_TEXT.substring(0, 32762);
		Path out = tempDir.resolve("doc.json");
		Files.write(out, ("{\"extractedTexts\":[{\"licenseId\":\"" + LICENSE_ID
				+ "\",\"extractedText\":\"" + truncated.replace("\"", "\\\"")
				+ "\"}]}").getBytes(StandardCharsets.UTF_8));

		SPDXUtil2.putFullExtractedText(LICENSE_ID, FULL_TEXT);
		SPDXUtil2.restoreFullExtractedTexts(out.toString());

		JsonNode node = new ObjectMapper().readTree(out.toFile())
				.get("extractedTexts").get(0);
		assertThat(node.get("extractedText").asText()).isEqualTo(FULL_TEXT);
	}

	@Test
	void restoresTruncatedExtractedTextInYaml() throws Exception {
		String truncated = FULL_TEXT.substring(0, 32762);
		String yaml = "extractedTexts:\n"
				+ "- licenseId: " + LICENSE_ID + "\n"
				+ "  extractedText: " + quotedYaml(truncated) + "\n";
		Path out = tempDir.resolve("doc.yaml");
		Files.write(out, yaml.getBytes(StandardCharsets.UTF_8));

		SPDXUtil2.putFullExtractedText(LICENSE_ID, FULL_TEXT);
		SPDXUtil2.restoreFullExtractedTexts(out.toString());

		java.util.Map<String, Object> root = new org.yaml.snakeyaml.Yaml()
				.load(Files.newInputStream(out));
		Object restored = ((java.util.List<?>) root.get("extractedTexts")).get(0);
		Object text = ((java.util.Map<?, ?>) restored).get("extractedText");
		assertThat(String.valueOf(text)).isEqualTo(FULL_TEXT);
	}

	@Test
	void doesNotTouchOutputWithoutTargetLicense() throws Exception {
		Path out = tempDir.resolve("doc.json");
		byte[] content = "{\"extractedTexts\":[]}".getBytes(StandardCharsets.UTF_8);
		Files.write(out, content);

		SPDXUtil2.putFullExtractedText(LICENSE_ID, FULL_TEXT);
		SPDXUtil2.restoreFullExtractedTexts(out.toString());

		assertThat(Files.readAllBytes(out)).isEqualTo(content);
		SPDXUtil2.clearFullExtractedTexts();
	}

	@Test
	void retainsEntriesAcrossMultipleRestoresForMultiFormatExport() throws Exception {
		Path jsonOut = tempDir.resolve("doc.json");
		Path yamlOut = tempDir.resolve("doc.yaml");
		String truncated = FULL_TEXT.substring(0, 32762);
		Files.write(jsonOut, ("{\"extractedTexts\":[{\"licenseId\":\"" + LICENSE_ID
				+ "\",\"extractedText\":\"" + truncated.replace("\"", "\\\"") + "\"}]}")
				.getBytes(StandardCharsets.UTF_8));
		Files.write(yamlOut, ("extractedTexts:\n- licenseId: " + LICENSE_ID
				+ "\n  extractedText: " + quotedYaml(truncated) + "\n").getBytes(StandardCharsets.UTF_8));

		SPDXUtil2.putFullExtractedText(LICENSE_ID, FULL_TEXT);
		// 하나의 요청에서 rdf/tag/json/yaml을 연속 생성하는 경우: 첫 복원 후에도 엔트리가 유지되어야 한다
		SPDXUtil2.restoreFullExtractedTexts(jsonOut.toString());
		SPDXUtil2.restoreFullExtractedTexts(yamlOut.toString());
		SPDXUtil2.clearFullExtractedTexts();

		assertThat(new ObjectMapper().readTree(jsonOut.toFile())
				.get("extractedTexts").get(0).get("extractedText").asText()).isEqualTo(FULL_TEXT);
		Object root = new org.yaml.snakeyaml.Yaml().load(Files.newInputStream(yamlOut));
		@SuppressWarnings("unchecked")
		java.util.Map<String, Object> rootMap = (java.util.Map<String, Object>) root;
		@SuppressWarnings("unchecked")
		Object item = ((java.util.List<Object>) rootMap.get("extractedTexts")).get(0);		assertThat(String.valueOf(((java.util.Map<?, ?>) item).get("extractedText"))).isEqualTo(FULL_TEXT);
	}

	@Test
	void isolatesConcurrentExportsPerThread() throws Exception {
		String textA = FULL_TEXT + "-A";
		String textB = FULL_TEXT + "-B";
		Path outA = tempDir.resolve("a.json");
		Path outB = tempDir.resolve("b.json");
		String truncated = FULL_TEXT.substring(0, 32762);
		for (Path out : java.util.List.of(outA, outB)) {
			Files.write(out, ("{\"extractedTexts\":[{\"licenseId\":\"" + LICENSE_ID
					+ "\",\"extractedText\":\"" + truncated.replace("\"", "\\\"") + "\"}]}")
					.getBytes(StandardCharsets.UTF_8));
		}

		// 동일한 라이선스 ID로 서로 다른 원문을 스레드별로 보관 → 서로 오염되지 않아야 한다
		Thread threadA = new Thread(() -> {
			SPDXUtil2.putFullExtractedText(LICENSE_ID, textA);
			SPDXUtil2.restoreFullExtractedTexts(outA.toString());
			SPDXUtil2.clearFullExtractedTexts();
		});
		Thread threadB = new Thread(() -> {
			SPDXUtil2.putFullExtractedText(LICENSE_ID, textB);
			SPDXUtil2.restoreFullExtractedTexts(outB.toString());
			SPDXUtil2.clearFullExtractedTexts();
		});
		threadA.start();
		threadB.start();
		threadA.join();
		threadB.join();

		assertThat(new ObjectMapper().readTree(outA.toFile())
				.get("extractedTexts").get(0).get("extractedText").asText()).isEqualTo(textA);
		assertThat(new ObjectMapper().readTree(outB.toFile())
				.get("extractedTexts").get(0).get("extractedText").asText()).isEqualTo(textB);
	}

	@Test
	void ignoresShortTextSinceNoTruncationHappened() throws Exception {
		Path out = tempDir.resolve("doc.json");
		String content = "{\"extractedTexts\":[{\"licenseId\":\"" + LICENSE_ID
				+ "\",\"extractedText\":\"short\"}]}";
		Files.write(out, content.getBytes(StandardCharsets.UTF_8));

		// 짧은 텍스트는 잘림이 없으므로 putFullExtractedText가 호출되지 않은 상황만 확인
		SPDXUtil2.putFullExtractedText(LICENSE_ID, "short");
		SPDXUtil2.restoreFullExtractedTexts(out.toString());

		assertThat(new ObjectMapper().readTree(out.toFile())
				.get("extractedTexts").get(0).get("extractedText").asText())
				.isEqualTo("short");
	}

	@Test
	void restoresCorrectRdfElementWhenAnEarlierLicenseOmitsExtractedText() throws Exception {
		String truncated = FULL_TEXT.substring(0, 32762);
		// 앞 라이선스는 extractedText 없이 licenseId만 있음 → 목록 인덱스로 짝짓으면 밀림
		String rdf = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
				+ "<rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\" "
				+ "xmlns:spdx=\"http://spdx.org/rdf/terms#\">\n"
				+ "  <spdx:ExtractedLicensingInfo>\n"
				+ "    <spdx:licenseId>LicenseRef-Other</spdx:licenseId>\n"
				+ "  </spdx:ExtractedLicensingInfo>\n"
				+ "  <spdx:ExtractedLicensingInfo>\n"
				+ "    <spdx:licenseId>" + LICENSE_ID + "</spdx:licenseId>\n"
				+ "    <spdx:extractedText>" + truncated + "</spdx:extractedText>\n"
				+ "  </spdx:ExtractedLicensingInfo>\n"
				+ "</rdf:RDF>\n";
		Path out = tempDir.resolve("doc.rdf");
		Files.write(out, rdf.getBytes(StandardCharsets.UTF_8));

		SPDXUtil2.putFullExtractedText(LICENSE_ID, FULL_TEXT);
		SPDXUtil2.restoreFullExtractedTexts(out.toString());
		SPDXUtil2.clearFullExtractedTexts();

		String result = new String(Files.readAllBytes(out), StandardCharsets.UTF_8);
		assertThat(result).contains(FULL_TEXT);
		javax.xml.parsers.DocumentBuilderFactory dbf = javax.xml.parsers.DocumentBuilderFactory.newInstance();
		dbf.setNamespaceAware(true);
		org.w3c.dom.Document doc = dbf.newDocumentBuilder().parse(out.toFile());
		org.w3c.dom.NodeList ids = doc.getElementsByTagNameNS("*", "licenseId");
		assertThat(ids.getLength()).isEqualTo(2);
		// LicenseRef-Other 요소는 건드리지 않아야 한다 (여기선 텍스트 자체가 없음으로 확인)
		assertThat(result).contains("<spdx:licenseId>LicenseRef-Other</spdx:licenseId>");
	}

	@Test
	void restoresTruncatedExtractedTextInTag() throws Exception {
		String truncated = FULL_TEXT.substring(0, 32762);
		String tag = "SPDXVersion: SPDX-2.3\n"
				+ "LicenseID: LicenseRef-Other\n"
				+ "ExtractedText: <text>other license</text>\n"
				+ "\n"
				+ "LicenseID: " + LICENSE_ID + "\n"
				+ "ExtractedText: <text>" + truncated + "</text>\n";
		Path out = tempDir.resolve("doc.tag");
		Files.write(out, tag.getBytes(StandardCharsets.UTF_8));

		SPDXUtil2.putFullExtractedText(LICENSE_ID, FULL_TEXT);
		SPDXUtil2.restoreFullExtractedTexts(out.toString());
		SPDXUtil2.clearFullExtractedTexts();

		String result = new String(Files.readAllBytes(out), StandardCharsets.UTF_8);
		assertThat(result).contains(FULL_TEXT);
		// 다른 라이선스의 ExtractedText는 그대로여야 한다
		assertThat(result).contains("<text>other license</text>");
	}

	private String quotedYaml(String s) {
		return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"")
				.replace("\n", "\\n") + "\"";
	}
}

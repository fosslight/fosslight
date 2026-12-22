/*
 * Copyright (c) 2021 LG Electronics Inc.
 * SPDX-License-Identifier: AGPL-3.0-only 
 */

package oss.fosslight.util;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.Permission;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spdx.tools.SpdxConverter;

import oss.fosslight.common.CommonFunction;

public class SPDXUtil2 {
	static final Logger logger = LoggerFactory.getLogger("DEFAULT_LOG");
	public static final String SPREADSHEET_TEMPLATE = "SPDXRdf_2.3.xlsx";
	public static final String SPREADSHEET_CONTENT_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

	/**
	 * Excel 셀 한계(32,767자)로 잘라서 쓴 extractedText를 원문으로 복원하기 위한
	 * 라이선스ID(LicenseRef-...) → 전체 원문 맵.
	 * 요청(ThreadLocal) 단위로 소유되어, 동시 요청 간에 원문이 서로 섞이거나 제거되지 않는다.
	 * Excel 생성 시 채워지고, 변환 후 출력 파일 복원에 사용되며 요청 종료 시 clear해야 한다.
	 */
	private static final ThreadLocal<Map<String, String>> FULL_EXTRACTED_TEXT_MAP =
			ThreadLocal.withInitial(HashMap::new);

	public static void putFullExtractedText(String licenseId, String fullText) {
		if (isEmpty(licenseId) || isEmpty(fullText)) {
			return;
		}
		FULL_EXTRACTED_TEXT_MAP.get().put(licenseId, fullText);
	}

	/**
	 * 보관된 전체 원문을 제거한다. 해당 SPDX 내보내기 요청이 모든 포맷 생성을 마쳤을 때 호출한다.
	 * (스레드풀 재사용 시 다음 요청으로 데이터가 유출되지 않도록 정리)
	 */
	public static void clearFullExtractedTexts() {
		FULL_EXTRACTED_TEXT_MAP.remove();
	}

	/**
	 * 변환된 SPDX 출력 파일(json/yaml/rdf/tag)에서 잘린 extractedText를 원문으로 복원한다.
	 * 하나의 요청에서 여러 포맷을 생성할 수 있으므로 엔트리는 제거하지 않고 유지한다.
	 */
	public static void restoreFullExtractedTexts(String outputFilePath) {
		Map<String, String> fullTextMap = FULL_EXTRACTED_TEXT_MAP.get();
		if (fullTextMap.isEmpty()) {
			return;
		}
		try {
			File outFile = Paths.get(outputFilePath).toFile();
			if (!outFile.exists() || outFile.length() <= 0) {
				return;
			}
			byte[] bytes = java.nio.file.Files.readAllBytes(outFile.toPath());
			String content = new String(bytes, StandardCharsets.UTF_8);
			String patched = content;
			boolean changed = false;

			for (Map.Entry<String, String> entry : fullTextMap.entrySet()) {
				if (!patched.contains(entry.getKey())) {
					continue; // 이 출력 파일에 없는 라이선스 ID
				}
				String restored = replaceExtractedText(patched, entry.getKey(), entry.getValue(), outputFilePath);
				if (restored != null) {
					patched = restored;
					changed = true;
				}
			}

			if (changed) {
				// 부분 쓰기 실패로 유효한 변환 결과가 파손되지 않도록 임시 파일에 쓴 뒤 원자적으로 교체한다
				Path staged = outFile.toPath().resolveSibling(outFile.getName() + ".restore.tmp");
				java.nio.file.Files.write(staged, patched.getBytes(StandardCharsets.UTF_8));
				try {
					java.nio.file.Files.move(staged, outFile.toPath(),
							java.nio.file.StandardCopyOption.REPLACE_EXISTING,
							java.nio.file.StandardCopyOption.ATOMIC_MOVE);
				} catch (java.nio.file.AtomicMoveNotSupportedException e) {
					java.nio.file.Files.move(staged, outFile.toPath(),
							java.nio.file.StandardCopyOption.REPLACE_EXISTING);
				}
				logger.info("SPDX extractedTexts restored in {}", outputFilePath);
			}
		} catch (Exception e) {
			logger.warn("Failed to restore SPDX extractedTexts: " + e.getMessage(), e);
		}
	}

	/**
	 * SPDX 출력 파일에서 licenseId의 extractedText(잘린 값)를 원문으로 교체한다.
	 * 파일 확장자로 포맷을 판별해 단일 분기만 실행한다 (json/yaml/rdf.xml/rdf/tag).
	 */
	private static String replaceExtractedText(String content, String licenseId, String fullText, String fileName) {
		String nameLower = fileName.toLowerCase();
		if (nameLower.endsWith(".json")) {
			return replaceJsonExtractedText(content, licenseId, fullText);
		}
		if (nameLower.endsWith(".yaml") || nameLower.endsWith(".yml")) {
			return replaceYamlExtractedText(content, licenseId, fullText);
		}
		if (nameLower.endsWith(".rdf") || nameLower.endsWith(".rdf.xml") || nameLower.endsWith(".xml")) {
			return replaceRdfExtractedText(content, licenseId, fullText);
		}
		if (nameLower.endsWith(".tag") || nameLower.endsWith(".spdx")) {
			return replaceTagExtractedText(content, licenseId, fullText);
		}
		return null;
	}

	private static String replaceJsonExtractedText(String content, String licenseId, String fullText) {
		try {
			// JSON 전체를 stringify하는 대신, 트리 구조에서 extractedText만 치환 후 stringified 형태로 유지
			// 문자열 수준 처리: "licenseId":"LicenseRef-X" ... "extractedText" : "<잘린 값>"
			com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
			com.fasterxml.jackson.databind.JsonNode root = mapper.readTree(content);
			boolean hit = replaceJsonNode(root, licenseId, fullText);
			if (!hit) {
				return null;
			}
			return mapper.writeValueAsString(root);
		} catch (Exception e) {
			logger.warn("JSON extractedText restore failed: " + e.getMessage());
			return null;
		}
	}

	private static boolean replaceJsonNode(com.fasterxml.jackson.databind.JsonNode node, String licenseId, String fullText) {
		if (node.isObject()) {
			boolean match = false;
			com.fasterxml.jackson.databind.JsonNode idNode = node.get("licenseId");
			if (idNode != null && idNode.isTextual() && licenseId.equals(idNode.asText())) {
				com.fasterxml.jackson.databind.JsonNode textNode = node.get("extractedText");
				if (textNode != null && textNode.isTextual()) {
					match = true;
				}
			}
			if (match) {
				((com.fasterxml.jackson.databind.node.ObjectNode) node).put("extractedText", fullText);
				return true;
			}
			java.util.Iterator<com.fasterxml.jackson.databind.JsonNode> it = node.elements();
			while (it.hasNext()) {
				if (replaceJsonNode(it.next(), licenseId, fullText)) {
					return true;
				}
			}
		} else if (node.isArray()) {
			java.util.Iterator<com.fasterxml.jackson.databind.JsonNode> it = node.elements();
			while (it.hasNext()) {
				if (replaceJsonNode(it.next(), licenseId, fullText)) {
					return true;
				}
			}
		}
		return false;
	}

	/** 복원 대상 YAML 문서 파싱 허용 한계 (기본 3MB는 복원 텍스트를 채운 뒤 초과할 수 있음) */
	private static final int YAML_RESTORE_CODE_POINT_LIMIT = 100 * 1024 * 1024;

	private static String replaceYamlExtractedText(String content, String licenseId, String fullText) {
		try {
			// 복원 후 문서가 커지므로 스캐너의 코드포인트 제한을 상향한다 (입력은 자체 생성 파일)
			org.yaml.snakeyaml.LoaderOptions loaderOptions = new org.yaml.snakeyaml.LoaderOptions();
			loaderOptions.setCodePointLimit(YAML_RESTORE_CODE_POINT_LIMIT);
			org.yaml.snakeyaml.Yaml yaml = new org.yaml.snakeyaml.Yaml(
					new org.yaml.snakeyaml.constructor.Constructor(loaderOptions));
			Object root = yaml.load(content);
			if (root == null) {
				return null;
			}
			boolean[] hit = new boolean[1];
			walkAndReplaceYaml(root, licenseId, fullText, hit);
			if (!hit[0]) {
				return null;
			}
			// 재직렬화 시 키 순서 유지
		    org.yaml.snakeyaml.DumperOptions options = new org.yaml.snakeyaml.DumperOptions();
		    options.setDefaultFlowStyle(org.yaml.snakeyaml.DumperOptions.FlowStyle.BLOCK);
		    return yaml.dump(root);
		} catch (Exception e) {
			logger.warn("YAML extractedText restore failed: " + e.getMessage());
			return null;
		}
	}

	@SuppressWarnings("unchecked")
	private static void walkAndReplaceYaml(Object node, String licenseId, String fullText, boolean[] hit) {
		if (hit[0]) {
			return;
		}
		if (node instanceof Map) {
			Map<String, Object> map = (Map<String, Object>) node;
			Object idVal = map.get("licenseId");
			if (licenseId.equals(String.valueOf(idVal)) && map.containsKey("extractedText")) {
				map.put("extractedText", fullText);
				hit[0] = true;
				return;
			}
			for (Object v : map.values().toArray()) {
				walkAndReplaceYaml(v, licenseId, fullText, hit);
			}
		} else if (node instanceof List) {
			for (Object v : ((List<Object>) node).toArray()) {
				walkAndReplaceYaml(v, licenseId, fullText, hit);
			}
		}
	}

	private static String replaceRdfExtractedText(String content, String licenseId, String fullText) {
		// RDF: <spdx:ExtractedLicensingInfo rdf:about="...#LicenseRef-X"><spdx:licenseId>...</spdx:licenseId>
		//      <spdx:extractedText>...</spdx:extractedText>
		try {
			javax.xml.parsers.DocumentBuilderFactory dbf = javax.xml.parsers.DocumentBuilderFactory.newInstance();
			dbf.setNamespaceAware(true);
			javax.xml.parsers.DocumentBuilder db = dbf.newDocumentBuilder();
			org.w3c.dom.Document doc = db.parse(new org.xml.sax.InputSource(new java.io.StringReader(content)));

			// 인덱스 기반 짝짓기 대신 각 ExtractedLicensingInfo 요소 내부에서
			// licenseId/extractedText 자식을 함께 찾아 교체한다 (extractedText가 생략된
			// 요소가 있으면 목록 인덱스가 밀려 다른 라이선스를 건드릴 수 있음)
			org.w3c.dom.NodeList nodes = doc.getElementsByTagNameNS("*", "ExtractedLicensingInfo");
			for (int i = 0; i < nodes.getLength(); i++) {
				org.w3c.dom.Node element = nodes.item(i);
				if (!(element instanceof org.w3c.dom.Element)) {
					continue;
				}
				org.w3c.dom.NodeList children = element.getChildNodes();
				org.w3c.dom.Node extractedTextNode = null;
				boolean idMatches = false;
				for (int j = 0; j < children.getLength(); j++) {
					org.w3c.dom.Node child = children.item(j);
					if (!(child instanceof org.w3c.dom.Element)) {
						continue;
					}
					if ("licenseId".equals(child.getLocalName()) && licenseId.equals(child.getTextContent())) {
						idMatches = true;
					} else if ("extractedText".equals(child.getLocalName())) {
						extractedTextNode = child;
					}
				}
				if (idMatches && extractedTextNode != null) {
					extractedTextNode.setTextContent(fullText);
					javax.xml.transform.Transformer t = javax.xml.transform.TransformerFactory.newInstance().newTransformer();
					java.io.StringWriter sw = new java.io.StringWriter();
					t.transform(new javax.xml.transform.dom.DOMSource(doc), new javax.xml.transform.stream.StreamResult(sw));
					return sw.toString();
				}
			}
			return null;
		} catch (Exception e) {
			logger.warn("RDF extractedText restore failed: " + e.getMessage());
			return null;
		}
	}

	private static String replaceTagExtractedText(String content, String licenseId, String fullText) {
		// TAG 규격: 라이선스 정의 블록은 "LicenseID: LicenseRef-X" 라인으로 시작하고,
		// 추출 텍스트는 "ExtractedText: <text>...</text>" (SPDX 2.3, Other Licensing Information Detected)
		try {
			java.util.regex.Pattern blockPat = java.util.regex.Pattern.compile(
					"LicenseID:\\s*" + java.util.regex.Pattern.quote(licenseId) + "\\b", java.util.regex.Pattern.CASE_INSENSITIVE);
			java.util.regex.Matcher m = blockPat.matcher(content);
			if (!m.find()) {
				return null;
			}
			// 이 라이선스 정의 블록 내(다음 LicenseID 정의 전)의 ExtractedText 섹션을 찾는다
			int nextBlockIdx = -1;
			java.util.regex.Matcher next = java.util.regex.Pattern
					.compile("LicenseID:\\s*\\S+", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(content);
			if (next.find(m.end())) {
				nextBlockIdx = next.start();
			}
			int extractedTextIdx = content.indexOf("ExtractedText:", m.end());
			if (extractedTextIdx < 0 || (nextBlockIdx >= 0 && extractedTextIdx >= nextBlockIdx)) {
				return null;
			}
			int textStart = content.indexOf("<text>", extractedTextIdx);
			int textEnd = content.indexOf("</text>", textStart);
			if (textStart < 0 || textEnd < 0) {
				return null;
			}
			return content.substring(0, textStart + "<text>".length()) + fullText + content.substring(textEnd);
		} catch (Exception e) {
			logger.warn("TAG extractedText restore failed: " + e.getMessage());
			return null;
		}
	}

	private static boolean isEmpty(String s) {
		return s == null || s.isEmpty();
	}

	public static Workbook openSpreadsheetTemplate() throws IOException {
		return openSpreadsheetTemplate(CommonFunction.emptyCheckProperty("export.template.path", "/template"));
	}

	public static Workbook openSpreadsheetTemplate(String templatePath) throws IOException {
		try (InputStream input = new FileInputStream(new File(templatePath, SPREADSHEET_TEMPLATE))) {
			return new XSSFWorkbook(input);
		}
	}

	public static void convert(String prjId, String inputFilePath, String outputFilePath) throws Exception {
		File inputFile = Paths.get(outputFilePath).toFile();
		inputFile.deleteOnExit();

		logger.debug("SPDX format convert ("+prjId+") :" + inputFilePath + " => " + outputFilePath);
		try {
			SpdxConverter.convert(inputFilePath, outputFilePath);
		} catch (Exception e) {
			logger.warn(e.getMessage(), e);
			throw e;
		}
	}
	
	public static void convert2(String prjId, String inputFilePath, String outputFilePath) throws Exception {
	    File outputFile = Paths.get(outputFilePath).toFile();
	
	    if (outputFile.exists() && !outputFile.delete()) {
	        throw new IOException("Failed to delete existing output file: " + outputFilePath);
	    }
	
	    logger.debug("SPDX format convert ({}): {} => {}", prjId, inputFilePath, outputFilePath);
	
	    String[] args = new String[]{"Convert", inputFilePath, outputFilePath};
	
	    try {
	        org.spdx.tools.Main.main(args);
	    } catch (Exception e) {
	        logger.error("SPDX conversion failed. Input: {}, Output: {}", inputFilePath, outputFilePath, e);
	        throw e;
	    }
	
	    if (outputFile.exists() && outputFile.length() > 0) {
	        logger.info("SPDX Excel conversion successfully generated: {}", outputFilePath);
	    } else {
	        throw new Exception("Error converting SPDX file: Output file was not generated. Input: " + inputFilePath);
	    }
	}

//	@SuppressWarnings("removal")
//	public static void convert2(String prjId, String inputFilePath, String outputFilePath) throws Exception {
//        File outputFile = Paths.get(outputFilePath).toFile();
//        if (outputFile.exists()) {
//            outputFile.delete();
//        }
//
//        logger.debug("SPDX format convert (" + prjId + ") :" + inputFilePath + " => " + outputFilePath);
//
//        SecurityManager originalSecurityManager = System.getSecurityManager();
//        
//        try {
//            System.setSecurityManager(new SecurityManager() {
//                @Override
//                public void checkPermission(Permission perm) {
//                    // Allow all other permissions.
//                }
//                @Override
//                public void checkExit(int status) {
//                    // Throws an intentional SecurityException when tools-java calls System.exit to intercept and block the JVM shutdown, keeping Tomcat running.
//                    throw new SecurityException("Intercepted System.exit(" + status + ") from SPDX Library.");
//                }
//            });
//
//            String[] args = new String[]{"Convert", inputFilePath, outputFilePath};
//            org.spdx.tools.Main.main(args);
//        } catch (SecurityException se) {
//            logger.warn("[SPDX-Bypass] System.exit blocked successfully. Tomcat is safe. Reason: " + se.getMessage());
//        } catch (Exception e) {
//            logger.error("Standard SPDX Error: " + e.getMessage());
//        } finally {
//            System.setSecurityManager(originalSecurityManager);
//        }
//
//        if (outputFile.exists() && outputFile.length() > 0) {
//            logger.info("SPDX Custom Conversion Successfully Generated Excel File: " + outputFilePath);
//        } else {
//            throw new Exception("Error converting SPDX file: Output file was not generated due to formatting issues.");
//        }
//    }
}

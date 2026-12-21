/*
 * Copyright (c) 2021 LG Electronics Inc.
 * SPDX-License-Identifier: AGPL-3.0-only
 */
package oss.fosslight.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import oss.fosslight.api.dto.ListOssDto;
import oss.fosslight.api.dto.ListOssSearchDto;
import oss.fosslight.api.dto.OssDto;
import oss.fosslight.repository.ApiOssMapper;
import oss.fosslight.service.impl.ApiOssServiceImpl;

class ApiOssGroupedSearchTest {

	@Test
	void searchGroupsVersionsUnderCommonAndPagesByCommonId() throws Exception {
		ApiOssServiceImpl service = new ApiOssServiceImpl();
		ApiOssMapper apiOssMapper = mock(ApiOssMapper.class);
		ReflectionTestUtils.setField(service, "apiOssMapper", apiOssMapper);
		ObjectMapper objectMapper = new ObjectMapper();

		OssDto first = oss("101", "51", "sample-oss", "1.0.0");
		first.setHomepageUrl("https://example.org/sample-oss");
		first.setDownloadUrl("https://github.com/example/sample-oss");
		first.setNicknames("sample");
		OssDto second = oss("102", "51", "sample-oss", "2.0.0");
		second.setHomepageUrl("https://example.org/sample-oss");
		second.setDownloadUrl("https://github.com/example/sample-oss");
		second.setNicknames("sample");

		when(apiOssMapper.countOssSearchCommonIds(any())).thenReturn(3);
		when(apiOssMapper.selectOssSearchCommonIds(any())).thenAnswer(invocation -> {
			ListOssDto.Request query = invocation.getArgument(0);
			assertThat(query.getOssName()).isEqualTo("sample-oss");
			assertThat(query.getOssNameExact()).isTrue();
			assertThat(query.getPage()).isEqualTo(2);
			assertThat(query.getCountPerPage()).isEqualTo(1);
			assertThat(query.getOffset()).isEqualTo(1);
			return List.of("51");
		});
		when(apiOssMapper.selectOssList(any())).thenAnswer(invocation -> {
			ListOssDto.Request query = invocation.getArgument(0);
			assertThat(query.getOssCommonIds()).containsExactly("51");
			assertThat(query.getVersionCheck()).isFalse();
			assertThat(query.getCountPerPage()).isEqualTo(0);
			return List.of(first, second);
		});
		when(apiOssMapper.selectOssLicenseList(any())).thenReturn(List.of());
		when(apiOssMapper.selectOssDetectedLicenseList(any())).thenReturn(List.of());
		when(apiOssMapper.selectOssVersionAliasList(any())).thenReturn(List.of(
				alias(101, "1.0"),
				alias(101, "v1.0.0")
		));

		ListOssDto.Request request = ListOssDto.Request.builder()
				.ossName("sample-oss")
				.ossNameExact(true)
				.build();
		request.setPage(2);
		request.setCountPerPage(1);

		ListOssSearchDto.Result result = service.searchV2Oss(request);
		JsonNode body = objectMapper.valueToTree(result);
		JsonNode group = body.get("list").get(0);
		JsonNode version = group.get("versions").get(0);

		assertThat(result.getList()).hasSize(1);
		assertThat(result.getTotalCount()).isEqualTo(3);
		assertThat(group.get("ossCommonId").asText()).isEqualTo("51");
		assertThat(group.get("ossName").asText()).isEqualTo("sample-oss");
		assertThat(group.get("homepage").asText()).isEqualTo("https://example.org/sample-oss");
		assertThat(group.has("homepageUrl")).isFalse();
		assertThat(group.get("downloadLocation").get(0).asText()).isEqualTo("https://github.com/example/sample-oss");
		assertThat(group.has("nicknames")).isFalse();
		assertThat(group.get("nicknameList").get(0).asText()).isEqualTo("sample");
		assertThat(group.get("versions")).hasSize(2);
		assertThat(version.has("ossId")).isFalse();
		assertThat(version.has("cveId")).isFalse();
		assertThat(version.has("cvssScore")).isFalse();
		assertThat(version.has("ossType")).isFalse();
		assertThat(version.has("obligations")).isFalse();
		assertThat(version.has("exclude")).isFalse();
		assertThat(version.get("ossVersionId").asText()).isEqualTo("101");
		assertThat(version.get("ossVersionAlias").get(0).asText()).isEqualTo("1.0");
		assertThat(version.get("ossVersionAlias").get(1).asText()).isEqualTo("v1.0.0");
		assertThat(group.get("versions").get(1).get("ossVersion").asText()).isEqualTo("2.0.0");
		assertThat(group.get("versions").get(1).get("ossVersionAlias")).isEmpty();
	}

	private static HashMap<String, Object> alias(int ossId, String ossVersionAlias) {
		HashMap<String, Object> row = new HashMap<>();
		row.put("ossId", ossId);
		row.put("ossVersionAlias", ossVersionAlias);
		return row;
	}

	private static OssDto oss(String ossId, String ossCommonId, String ossName, String ossVersion) {
		OssDto oss = new OssDto();
		oss.setOssId(ossId);
		oss.setOssCommonId(ossCommonId);
		oss.setOssName(ossName);
		oss.setOssVersion(ossVersion);
		return oss;
	}
}

/*
 * Copyright (c) 2026 LG Electronics Inc.
 * SPDX-License-Identifier: AGPL-3.0-only
 */
package oss.fosslight.common;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import oss.fosslight.domain.OssAnalysis;

class CommonFunctionAnalysisSummaryTest {

	@Test
	void setsDefaultSummaryOnFailedSaveRowsAndKeepsExistingText() {
		OssAnalysis analysis = new OssAnalysis();
		analysis.setGridId("11");
		analysis.setSummaryDescription("[Dataset]");

		OssAnalysis collected = new OssAnalysis();
		collected.setGroupId("11");
		collected.setTitle("취합정보");

		OssAnalysis latest = new OssAnalysis();
		latest.setGroupId("11");
		latest.setTitle("oss 최신 등록 정보");
		latest.setSummaryDescription("hello");

		OssAnalysis alreadyPrefixed = new OssAnalysis();
		alreadyPrefixed.setGroupId("11");
		alreadyPrefixed.setSummaryDescription("[Dataset]\n\nhello");

		List<OssAnalysis> analysisResultList = new ArrayList<>();
		analysisResultList.add(analysis);
		List<OssAnalysis> changeAnalysisResultList = new ArrayList<>();
		changeAnalysisResultList.add(collected);
		changeAnalysisResultList.add(latest);
		changeAnalysisResultList.add(alreadyPrefixed);

		CommonFunction.applyAnalysisSummaryDescription(analysisResultList, changeAnalysisResultList);

		assertEquals("[Dataset]", collected.getSummaryDescription());
		assertEquals("[Dataset]\n\nhello", latest.getSummaryDescription());
		assertEquals("[Dataset]\n\nhello", alreadyPrefixed.getSummaryDescription());
	}
}

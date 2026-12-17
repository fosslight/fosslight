/*
 * Copyright (c) 2026 LG Electronics Inc.
 * SPDX-License-Identifier: AGPL-3.0-only
 */
package oss.fosslight.api.dto;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class OssDtoLicenseDisplayNameTest {

	@Test
	void usesSpdxShortIdentifierWhenPresent() {
		assertThat(OssDto.licenseDisplayName("Apache License 2.0", "Apache-2.0")).isEqualTo("Apache-2.0");
		assertThat(OssDto.licenseDisplayName("Example License", " LicenseRef-Example ")).isEqualTo(" LicenseRef-Example ");
	}

	@Test
	void usesLicenseNameWhenShortIdentifierIsMissing() {
		assertThat(OssDto.licenseDisplayName("Custom License", "")).isEqualTo("Custom License");
		assertThat(OssDto.licenseDisplayName("Custom License", null)).isEqualTo("Custom License");
	}
}

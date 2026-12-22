/*
 * Copyright (c) 2021 LG Electronics Inc.
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package oss.fosslight.api.dto;

import java.util.List;

import lombok.Builder;
import lombok.Getter;

public class ListOssSearchDto {
	@Getter
	@Builder
	public static class Result {
		private List<OssSearchDto> list;
		private int totalCount;
	}
}

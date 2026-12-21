/*
 * Copyright (c) 2021 LG Electronics Inc.
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package oss.fosslight.api.dto;

import java.util.ArrayList;
import java.util.List;

import io.swagger.annotations.ApiModelProperty;
import lombok.Data;

@Data
public class OssSearchDto {
	@ApiModelProperty(value = "OSS Common ID")
	private String ossCommonId;
	private String ossName;
	private List<String> downloadLocation;
	private String homepage;
	private String description;
	private String importantNotes;
	private List<String> nicknameList;
	private List<OssSearchVersionDto> versions = new ArrayList<>();
}

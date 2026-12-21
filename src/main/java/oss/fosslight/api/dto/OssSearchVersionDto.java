/*
 * Copyright (c) 2021 LG Electronics Inc.
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package oss.fosslight.api.dto;

import java.util.List;
import java.util.Map;

import lombok.Data;

@Data
public class OssSearchVersionDto {
	private String ossVersionId;
	private String ossVersion;
	private List<String> ossVersionAlias;
	private Map<String, String> ossTypeMap;
	private String licenseName;
	private String licenseType;
	private List<String> declaredLicense;
	private List<String> detectedLicense;
	private String creator;
	private String created;
	private String modifier;
	private String modified;
	private Map<String, String> obligationTypeMap;
	private String copyright;
	private String attribution;
}

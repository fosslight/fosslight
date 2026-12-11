/*
 * Copyright (c) 2021 LG Electronics Inc.
 * SPDX-License-Identifier: AGPL-3.0-only 
 */

package oss.fosslight.repository;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import oss.fosslight.api.dto.LicenseDetailsDto;
import oss.fosslight.api.dto.LicenseDto;
import oss.fosslight.api.dto.ListLicenseDto;

import java.util.List;

@Mapper
public interface ApiLicenseMapper {
	int selectLicenseMasterTotalCount(ListLicenseDto.Request request);
	
	List<LicenseDto> selectLicenseList(ListLicenseDto.Request request);
	
	LicenseDetailsDto selectLicenseById(String id);
	
	List<String> selectLicenseNicknameList(String name);
	
	List<LicenseDto> getLicenseAutocompleteCandidates();

	List<LicenseDto> selectRecentLicenses(@Param("limit") int limit);
}
